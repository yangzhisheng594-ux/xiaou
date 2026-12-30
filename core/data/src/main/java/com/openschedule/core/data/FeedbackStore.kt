package com.openschedule.core.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID

@Serializable
data class FeedbackEntry(
    val id: String,
    val subject: String = "",
    val category: String,
    val content: String,
    val contact: String = "",
    val createdAt: Long,
    val status: String = "sent",
    val channel: String = "cloud",
)

@Serializable
data class FeedbackDraft(
    val subject: String = "",
    val category: String = "",
    val content: String = "",
    val contact: String = "",
    val includeDiagnostics: Boolean = true,
)

sealed interface FeedbackSubmitResult {
    data class Success(val entry: FeedbackEntry) : FeedbackSubmitResult
    data class Failure(val message: String) : FeedbackSubmitResult
}

/**
 * 应用内反馈：用户在 App 内填写后直接提交到小U团队，不再走系统分享手动转发。
 *
 * 主接口 /api/feedback 部署后走结构化反馈；旧云端尚未带该路由时自动回退到
 * 既有 /api/crash/report 通道（同样入库并推送到团队企微群），保证旧后端也可用。
 * 提交失败时保留草稿，用户重试不丢内容。
 */
class FeedbackStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = securePreferences(appContext, PREFS_NAME)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _history = MutableStateFlow(readHistory())
    val history: StateFlow<List<FeedbackEntry>> = _history.asStateFlow()

    private val _draft = MutableStateFlow(readDraft())
    val draft: StateFlow<FeedbackDraft> = _draft.asStateFlow()

    fun savedDraft(): FeedbackDraft = _draft.value

    fun saveDraft(draft: FeedbackDraft) {
        _draft.value = draft
        runCatching { prefs.edit().putString(KEY_DRAFT, json.encodeToString(draft)).apply() }
    }

    fun clearDraft() {
        _draft.value = FeedbackDraft()
        runCatching { prefs.edit().remove(KEY_DRAFT).apply() }
    }

    fun clearHistory() {
        _history.value = emptyList()
        runCatching { prefs.edit().remove(KEY_HISTORY).apply() }
    }

    suspend fun submit(
        subject: String,
        category: String,
        content: String,
        contact: String,
        includeDiagnostics: Boolean,
    ): FeedbackSubmitResult = withContext(Dispatchers.IO) {
        val cleanContent = content.trim()
        if (cleanContent.length < MIN_CONTENT_LENGTH) {
            return@withContext FeedbackSubmitResult.Failure("再多写几个字吧，方便我们定位问题")
        }
        val id = UUID.randomUUID().toString().replace("-", "").take(12).uppercase()
        val createdAt = System.currentTimeMillis()
        val versionName = appVersionName()
        val versionCode = appVersionCode()
        val platform = "Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val diagnostics = if (includeDiagnostics) collectDiagnostics() else ""

        val primaryBody = JSONObject().apply {
            put("id", id)
            put("source", "xiaou")
            put("subject", subject.take(120))
            put("category", category)
            put("content", cleanContent)
            put("contact", contact.trim().take(80))
            put("appVersion", versionName)
            put("versionCode", versionCode)
            put("platform", platform)
            put("createdAt", createdAt)
            if (diagnostics.isNotBlank()) put("logs", diagnostics)
        }.toString()

        var response = postJson(PRIMARY_URL, primaryBody)
        if (response.code == 404 || response.code == 405 || response.code >= 500) {
            response = postJson(FALLBACK_URL, fallbackBody(id, subject, category, cleanContent, contact.trim(), versionName, platform, createdAt, diagnostics))
        }

        if (!response.ok) {
            val message = errorMessage(response.body) ?: "提交失败，请检查网络后重试"
            return@withContext FeedbackSubmitResult.Failure(message)
        }

        val entry = FeedbackEntry(
            id = id,
            subject = subject.take(120),
            category = category,
            content = cleanContent,
            contact = contact.trim().take(80),
            createdAt = createdAt,
            status = "sent",
            channel = if (response.url == PRIMARY_URL) "cloud" else "cloud-legacy",
        )
        appendHistory(entry)
        clearDraft()
        FeedbackSubmitResult.Success(entry)
    }

    private fun fallbackBody(
        id: String,
        subject: String,
        category: String,
        content: String,
        contact: String,
        versionName: String,
        platform: String,
        createdAt: Long,
        diagnostics: String,
    ): String {
        val excerpt = content.replace(Regex("\\s+"), " ").take(360)
        val message = "【小U反馈】$category · $excerpt".take(500)
        val detail = JSONObject().apply {
            put("id", id)
            put("source", "xiaou")
            put("subject", subject.take(120))
            put("category", category)
            put("content", content.take(360))
            if (contact.isNotBlank()) put("contact", contact.take(80))
            put("appVersion", versionName)
            put("platform", platform)
            put("createdAt", createdAt)
            if (diagnostics.isNotBlank()) put("logs", diagnostics.take(180))
        }.toString()
        return JSONObject().apply {
            put("appVersion", "小U $versionName")
            put("platform", platform)
            put("message", message)
            put("detail", detail)
        }.toString()
    }

    private fun collectDiagnostics(): String = runCatching {
        val file = AppLog.export(appContext)
        try {
            file.readText().takeLast(MAX_LOG_CHARS)
        } finally {
            file.delete()
        }
    }.getOrDefault("")

    private fun postJson(url: String, body: String): HttpResult {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 12000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "XiaoU-Android")
            }
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { input ->
                BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
            val parsedOk = runCatching { JSONObject(text).optBoolean("ok", false) }.getOrDefault(false)
            HttpResult(url, code, text, code in 200..299 && parsedOk)
        } catch (e: Exception) {
            HttpResult(url, 0, e.message.orEmpty(), false)
        } finally {
            connection?.disconnect()
        }
    }

    private fun errorMessage(body: String): String? = runCatching {
        val obj = JSONObject(body)
        obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: obj.optString("message").takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun readHistory(): List<FeedbackEntry> = runCatching {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return@runCatching emptyList()
        json.decodeFromString<List<FeedbackEntry>>(raw)
    }.getOrDefault(emptyList())

    @Synchronized
    private fun appendHistory(entry: FeedbackEntry) {
        val next = (listOf(entry) + _history.value.filterNot { it.id == entry.id }).take(MAX_HISTORY)
        _history.value = next
        runCatching { prefs.edit().putString(KEY_HISTORY, json.encodeToString(next)).apply() }
    }

    private fun readDraft(): FeedbackDraft = runCatching {
        val raw = prefs.getString(KEY_DRAFT, null) ?: return@runCatching FeedbackDraft()
        json.decodeFromString<FeedbackDraft>(raw)
    }.getOrDefault(FeedbackDraft())

    private fun appVersionName(): String = runCatching {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        info.versionName.orEmpty().ifBlank { "1.0.0" }
    }.getOrDefault("1.0.0")

    private fun appVersionCode(): Long = runCatching {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }.getOrDefault(0L)

    private data class HttpResult(
        val url: String,
        val code: Int,
        val body: String,
        val ok: Boolean,
    )

    companion object {
        const val MIN_CONTENT_LENGTH = 5
        const val MAX_CONTENT_LENGTH = 1000
        private const val MAX_HISTORY = 20
        private const val MAX_LOG_CHARS = 1200
        private const val PREFS_NAME = "xiaou_feedback_secure"
        private const val KEY_HISTORY = "history"
        private const val KEY_DRAFT = "draft"
        private const val PRIMARY_URL = "https://api.aijiayouzhan.com/api/feedback"
        private const val FALLBACK_URL = "https://api.aijiayouzhan.com/api/crash/report"
    }
}