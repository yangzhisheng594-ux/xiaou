package com.openschedule.core.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * 统一 AI Gateway（客户端侧边界）：所有 AI 能力（OCR / ASR / 摘要 / 搜索 / RAG 问答 / 笔记 / 作业题面解析）走同一个入口。
 * 职责：能力路由、用户自配 HTTPS 模型服务、密钥加密存储与脱敏、超时、重试、配额、幂等、临时文件生命周期。
 * 约定：API Key 只存 EncryptedSharedPreferences，绝不写入 APK / Git / 日志 / 异常信息；后端职责与客户端职责见 docs/architecture/ai-gateway.md。
 */
enum class AiCapability(val label: String) {
    OCR("图片文字识别"),
    ASR("语音转写"),
    SUMMARY("摘要"),
    SEARCH("检索"),
    RAG_QA("课件问答"),
    NOTES("笔记整理"),
    ASSIGNMENT_PARSE("作业题面解析"),
}

/** 用户自配模型服务配置；apiKey 只存在加密偏好里，内存中也不打日志。 */
@Serializable
data class AiGatewayConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val timeoutMs: Long = 60_000L,
    val maxRetries: Int = 2,
    val maxCharsPerRequest: Int = 30_000,
    val maxRequestsPerMinute: Int = 20,
)

/** 校验配置：只接受 HTTPS（避免明文传输密钥），返回 null 表示通过。 */
fun validateAiGatewayConfig(config: AiGatewayConfig): String? {
    val url = config.baseUrl.trim()
    if (url.isBlank()) return "请先填写模型服务地址"
    if (!url.startsWith("https://", ignoreCase = true)) return "模型服务地址必须是 HTTPS"
    val host = url.removePrefix("https://").substringBefore('/').substringBefore(':')
    if (host.isBlank() || !host.contains('.')) return "模型服务地址格式不正确"
    if (config.apiKey.isBlank()) return "请填写 API Key"
    if (config.model.isBlank()) return "请填写模型名称"
    if (config.timeoutMs !in 5_000L..180_000L) return "超时时间需在 5–180 秒之间"
    return null
}

/** 日志脱敏：把密钥与常见凭据字段值替换为 ***。 */
fun redactAiSecrets(text: String, apiKey: String = ""): String {
    var out = text
    if (apiKey.length >= 4) out = out.replace(apiKey, "***")
    out = Regex("(?i)(authorization\\s*[:=]\\s*bearer\\s+)[A-Za-z0-9._\\-]+").replace(out, "$1***")
    out = Regex("(?i)((?:api[_-]?key|token|password)\\s*[=:]\\s*)[^\\s,&\"']+").replace(out, "$1***")
    return out
}

/** 只显示末尾 4 位的密钥掩码，供设置页展示。 */
fun maskAiKey(apiKey: String): String = when {
    apiKey.isBlank() -> ""
    apiKey.length <= 4 -> "****"
    else -> "****" + apiKey.takeLast(4)
}

/** 密钥存储：复用项目加密偏好（AES256-GCM），明文永不落盘。 */
class AiCredentialStore(context: Context) {
    private val prefs = securePreferences(context.applicationContext, PREFS_NAME)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): AiGatewayConfig = runCatching {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return@runCatching AiGatewayConfig()
        json.decodeFromString(AiGatewayConfig.serializer(), raw)
    }.getOrDefault(AiGatewayConfig())

    fun save(config: AiGatewayConfig) {
        val error = validateAiGatewayConfig(config)
        require(error == null) { error ?: "" }
        prefs.edit().putString(KEY_CONFIG, json.encodeToString(AiGatewayConfig.serializer(), config.trimmed())).apply()
    }

    fun clear() = prefs.edit().remove(KEY_CONFIG).apply()

    /** 能力开关：默认全开，存于同一加密偏好；在 Gateway 执行前拦截被关闭的能力。 */
    fun disabledCapabilities(): Set<AiCapability> =
        parseDisabledCapabilities(prefs.getStringSet(KEY_DISABLED_CAPABILITIES, emptySet()).orEmpty())

    fun setCapabilityEnabled(capability: AiCapability, enabled: Boolean) {
        val next = disabledCapabilities().toMutableSet()
        if (enabled) next.remove(capability) else next.add(capability)
        prefs.edit().putStringSet(KEY_DISABLED_CAPABILITIES, next.map { it.name }.toSet()).apply()
    }

    private fun AiGatewayConfig.trimmed() = copy(baseUrl = baseUrl.trim().trimEnd('/'), apiKey = apiKey.trim(), model = model.trim())

    private companion object {
        const val PREFS_NAME = "xiaou_ai_gateway_secure"
        const val KEY_CONFIG = "config_v1"
        const val KEY_DISABLED_CAPABILITIES = "disabled_capabilities_v1"
    }
}

internal fun parseDisabledCapabilities(raw: Set<String>): Set<AiCapability> =
    raw.mapNotNull { name -> AiCapability.entries.firstOrNull { it.name == name } }.toSet()

/** 重试策略：只对超时 / 网络错误 / 429 / 5xx 重试，指数退避封顶。 */
object AiRetryPolicy {
    fun shouldRetry(httpStatus: Int?, attempt: Int, maxRetries: Int, timedOut: Boolean = false): Boolean {
        if (attempt > maxRetries) return false
        if (timedOut || httpStatus == null) return true
        return httpStatus == 429 || httpStatus in 500..599
    }

    fun backoffMs(attempt: Int, baseMs: Long = 500L, maxMs: Long = 4_000L): Long =
        (baseMs shl (attempt - 1).coerceIn(0, 4)).coerceAtMost(maxMs)
}

/** 简单配额：滑动窗口限制每分钟请求数与单次字符数，防止误操作刷爆用户额度。 */
class AiQuotaGuard(private val maxRequestsPerWindow: Int, private val windowMs: Long = 60_000L) {
    private val stamps = ArrayDeque<Long>()
    @Synchronized
    fun tryAcquire(nowMs: Long): Boolean {
        while (stamps.isNotEmpty() && nowMs - stamps.first() >= windowMs) stamps.removeFirst()
        if (stamps.size >= maxRequestsPerWindow) return false
        stamps.addLast(nowMs)
        return true
    }
}

/** 幂等缓存：同一 idempotencyKey 的已成功结果直接复用，避免重复扣费；只缓存成功结果。 */
class AiIdempotencyCache(private val maxEntries: Int = 64) {
    private val map = LinkedHashMap<String, AiResult.Success>()
    @Synchronized
    fun get(key: String): AiResult.Success? = map[key]
    @Synchronized
    fun put(key: String, value: AiResult.Success) {
        if (key.isBlank()) return
        map.remove(key)
        map[key] = value
        while (map.size > maxEntries) map.remove(map.keys.first())
    }
    @Synchronized
    fun clear() = map.clear()
}

/** 临时文件生命周期：上传/转写的中间文件放私有缓存目录，超时未用自动清理。 */
class AiTempFileManager(private val dir: File, private val ttlMs: Long = 24 * 3600 * 1000L) {
    fun newFile(prefix: String, ext: String): File {
        dir.mkdirs()
        return File.createTempFile(prefix, ".$ext", dir)
    }

    fun cleanupExpired(nowMs: Long = System.currentTimeMillis()): Int {
        val files = dir.listFiles() ?: return 0
        var removed = 0
        for (f in files) {
            if (f.isFile && nowMs - f.lastModified() > ttlMs && f.delete()) removed++
        }
        return removed
    }
}

data class AiTaskRequest(
    val idempotencyKey: String = "",
    val capability: AiCapability,
    val prompt: String = "",
    val text: String = "",
    val images: List<ByteArray> = emptyList(),
    val audioFile: File? = null,
)

sealed interface AiResult {
    data class Success(
        val taskId: String,
        val capability: AiCapability,
        val text: String,
        val model: String,
        val elapsedMs: Long,
        val attempts: Int,
        val cached: Boolean = false,
    ) : AiResult

    data class Failure(
        val taskId: String,
        val capability: AiCapability,
        val code: String,
        val message: String,
        val retryable: Boolean = false,
    ) : AiResult
}

/** OCR / ASR 由独立提供方实现（本地引擎或后端任务），Gateway 不伪造结果。 */
fun interface AiOcrProvider { suspend fun recognize(image: ByteArray): String? }
fun interface AiAsrProvider { suspend fun transcribe(audio: File): String? }

data class AiBackendResponse(val httpStatus: Int, val text: String?, val error: String? = null)

interface AiChatBackend {
    suspend fun chat(config: AiGatewayConfig, systemPrompt: String, userPrompt: String): AiBackendResponse
}

/** OpenAI 兼容的 HTTPS Chat Completions 后端：兼容用户自配的任意兼容服务；密钥只进请求头。 */
class OpenAiCompatibleBackend : AiChatBackend {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun chat(config: AiGatewayConfig, systemPrompt: String, userPrompt: String): AiBackendResponse =
        postJson(config, buildJsonObject {
            put("model", config.model)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                add(buildJsonObject { put("role", "user"); put("content", userPrompt) })
            })
        }.toString())

    /** 多模态识图（image_url data URL）：给支持视觉的兼容模型做 OCR；模型不支持图片时返回错误由上层提示。 */
    suspend fun vision(config: AiGatewayConfig, systemPrompt: String, userPrompt: String, image: ByteArray): AiBackendResponse =
        postJson(config, buildJsonObject {
            put("model", config.model)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        add(buildJsonObject { put("type", "text"); put("text", userPrompt) })
                        add(buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject {
                                put("url", "data:${imageMimeType(image)};base64," + java.util.Base64.getEncoder().encodeToString(image))
                            })
                        })
                    })
                })
            })
        }.toString())

    /** 语音转写：OpenAI 兼容 /audio/transcriptions（multipart 上传音频文件）。 */
    suspend fun transcribe(config: AiGatewayConfig, audio: File): AiBackendResponse = withContext(Dispatchers.IO) {
        val url = config.baseUrl.trimEnd('/') + "/audio/transcriptions"
        val boundary = "----xiaou" + System.nanoTime()
        val conn = openConnection(url, config, "multipart/form-data; boundary=$boundary")
        try {
            conn.outputStream.use { out ->
                fun textPart(name: String, value: String) {
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray(Charsets.UTF_8))
                }
                textPart("model", config.model)
                val fileName = audio.name.takeIf { it.isNotBlank() } ?: "audio.m4a"
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
                audio.inputStream().use { it.copyTo(out) }
                out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            }
            readResponse(conn) { raw -> json.parseToJsonElement(raw).jsonObject["text"]?.jsonPrimitive?.content }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun postJson(config: AiGatewayConfig, body: String): AiBackendResponse = withContext(Dispatchers.IO) {
        val conn = openConnection(config.baseUrl.trimEnd('/') + "/chat/completions", config, "application/json; charset=utf-8")
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            readResponse(conn) { raw -> extractChatContent(raw, json) }
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(url: String, config: AiGatewayConfig, contentType: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = config.timeoutMs.toInt().coerceIn(5_000, 180_000)
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", contentType)
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
        }

    private inline fun readResponse(conn: HttpURLConnection, parse: (String) -> String?): AiBackendResponse {
        val status = conn.responseCode
        val stream = if (status in 200..299) conn.inputStream else conn.errorStream
        val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (status !in 200..299) return AiBackendResponse(status, null, "HTTP $status")
        val text = runCatching { parse(raw) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return AiBackendResponse(status, null, "模型返回格式无法解析")
        return AiBackendResponse(status, text)
    }
}

/** 解析 chat/completions 的回复文本：content 可为字符串或 [{type:text,text}] 数组；解析不了返回 null。 */
internal fun extractChatContent(raw: String, json: Json = Json { ignoreUnknownKeys = true; isLenient = true }): String? {
    val root = json.parseToJsonElement(raw).jsonObject
    val content = root["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject["content"]!!
    return when (content) {
        is JsonPrimitive -> content.content
        is JsonArray -> content.joinToString("") { part -> part.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
        else -> null
    }
}

/** 按文件头猜图片 MIME（PNG/JPEG/WebP/GIF），猜不出按 png。 */
internal fun imageMimeType(bytes: ByteArray): String = when {
    bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
    bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
    bytes.size >= 12 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
    bytes.size >= 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "GIF8" -> "image/gif"
    else -> "image/png"
}

/**
 * OCR 提供方：优先用本地离线 OCR（真机 ML Kit 中日文识别，不耗流量/无 key），失败或未装模块时回退到
 * 用户自配的 OpenAI 兼容多模态模型（chat/completions 带 image_url）。两者都没有时返回 null。
 */
class AiGatewayOcrProvider(
    private val store: AiCredentialStore,
    private val backend: OpenAiCompatibleBackend = OpenAiCompatibleBackend(),
    private val localOcr: (suspend (ByteArray) -> String?)? = null,
) : AiOcrProvider {
    override suspend fun recognize(image: ByteArray): String? {
        localOcr?.let { local -> runCatching { local(image) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }?.let { return it } }
        val config = store.load()
        if (validateAiGatewayConfig(config) != null) return null
        return backend.vision(
            config,
            "你是 OCR 文字识别助手。只输出图片里的文字，按阅读顺序分行；不翻译、不解释、不补全。",
            "识别这张图片里的全部文字。",
            image,
        ).text?.trim()?.takeIf { it.isNotBlank() }
    }
}

/** ASR 提供方：走 OpenAI 兼容 /audio/transcriptions（Whisper 类接口）。 */
class AiGatewayAsrProvider(
    private val store: AiCredentialStore,
    private val backend: OpenAiCompatibleBackend = OpenAiCompatibleBackend(),
) : AiAsrProvider {
    override suspend fun transcribe(audio: File): String? {
        val config = store.load()
        if (validateAiGatewayConfig(config) != null) return null
        return backend.transcribe(config, audio).text?.trim()?.takeIf { it.isNotBlank() }
    }
}

/** 各能力的系统提示词：统一在此定义，避免 UI 层各自拼协议。 */
fun aiSystemPrompt(capability: AiCapability): String = when (capability) {
    AiCapability.SUMMARY -> "你是课程内容摘要助手。用中文分点总结，保留关键定义、公式与页码线索，不编造原文没有的内容。"
    AiCapability.RAG_QA -> "你是课程问答助手。只依据提供的课件/转写片段回答，每个结论后用 [文档名 第N页] 或 [mm:ss] 标注来源；资料不足时直说不知道。"
    AiCapability.NOTES -> "你是笔记整理助手。把内容整理成结构化中文笔记（要点/待办/疑问），不添加资料外的结论。"
    AiCapability.ASSIGNMENT_PARSE -> "你是作业题面解析助手。提取题干条件、问题、提交要求与截止时间，输出结构化结果，不直接给出答案。"
    AiCapability.SEARCH -> "你是检索助手。根据用户问题提炼检索关键词，输出关键词列表。"
    AiCapability.OCR, AiCapability.ASR -> ""
}

/** 统一 AI 入口。 */
class AiGateway(
    private val store: AiCredentialStore,
    private val backend: AiChatBackend = OpenAiCompatibleBackend(),
    private val ocrProvider: AiOcrProvider? = null,
    private val asrProvider: AiAsrProvider? = null,
    private val tempFiles: AiTempFileManager? = null,
) {
    private val idempotency = AiIdempotencyCache()
    private var quotaLimit = -1
    private var quota: AiQuotaGuard? = null
    private val quotaLock = Any()

    private fun acquireQuota(limit: Int, nowMs: Long): Boolean = synchronized(quotaLock) {
        if (quota == null || quotaLimit != limit) {
            quotaLimit = limit
            quota = AiQuotaGuard(limit)
        }
        quota!!.tryAcquire(nowMs)
    }

    suspend fun execute(request: AiTaskRequest): AiResult {
        val taskId = request.idempotencyKey.ifBlank { "${request.capability.name}-${System.nanoTime()}" }
        val started = System.currentTimeMillis()
        if (request.capability in store.disabledCapabilities()) {
            return AiResult.Failure(taskId, request.capability, "CAPABILITY_DISABLED", "${request.capability.label}已在设置中关闭", retryable = false)
        }
        val config = store.load()
        val configError = validateAiGatewayConfig(config)
        if (configError != null) return AiResult.Failure(taskId, request.capability, "NOT_CONFIGURED", configError)

        if (request.text.length + request.prompt.length > config.maxCharsPerRequest) {
            return AiResult.Failure(taskId, request.capability, "PAYLOAD_TOO_LARGE", "内容超过单次 ${config.maxCharsPerRequest} 字符上限，请分段后再试")
        }

        idempotency.get(taskId)?.let { return it.copy(elapsedMs = System.currentTimeMillis() - started, cached = true) }

        // OCR / ASR 走独立提供方；未配置提供方明确失败，不拿聊天模型假装能识图/听音频。
        when (request.capability) {
            AiCapability.OCR -> {
                val provider = ocrProvider ?: return AiResult.Failure(taskId, request.capability, "CAPABILITY_UNSUPPORTED", "尚未配置 OCR 服务，无法识别图片文字", retryable = false)
                val image = request.images.firstOrNull() ?: return AiResult.Failure(taskId, request.capability, "EMPTY_INPUT", "没有待识别的图片", retryable = false)
                val text = runCatching { provider.recognize(image) }.getOrNull()
                return if (text.isNullOrBlank()) AiResult.Failure(taskId, request.capability, "OCR_EMPTY", "OCR 未识别出文字", retryable = true)
                else AiResult.Success(taskId, request.capability, text, "ocr-provider", System.currentTimeMillis() - started, 1)
            }
            AiCapability.ASR -> {
                val provider = asrProvider ?: return AiResult.Failure(taskId, request.capability, "CAPABILITY_UNSUPPORTED", "尚未配置 ASR 服务，无法转写音频", retryable = false)
                val audio = request.audioFile?.takeIf { it.isFile } ?: return AiResult.Failure(taskId, request.capability, "EMPTY_INPUT", "没有待转写的音频文件", retryable = false)
                val text = runCatching { provider.transcribe(audio) }.getOrNull()
                return if (text.isNullOrBlank()) AiResult.Failure(taskId, request.capability, "ASR_EMPTY", "ASR 未返回转写文本", retryable = true)
                else AiResult.Success(taskId, request.capability, text, "asr-provider", System.currentTimeMillis() - started, 1)
            }
            else -> Unit
        }

        if (!acquireQuota(config.maxRequestsPerMinute, System.currentTimeMillis())) {
            return AiResult.Failure(taskId, request.capability, "QUOTA_EXCEEDED", "请求过于频繁：每分钟最多 ${config.maxRequestsPerMinute} 次，请稍后再试", retryable = true)
        }

        val userPrompt = buildString {
            if (request.prompt.isNotBlank()) append(request.prompt.trim())
            if (request.text.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(request.text.trim())
            }
        }
        if (userPrompt.isBlank()) return AiResult.Failure(taskId, request.capability, "EMPTY_INPUT", "请求内容为空", retryable = false)

        val maxAttempts = config.maxRetries.coerceIn(0, 4) + 1
        var lastFailure: AiResult.Failure? = null
        var attempt = 1
        while (attempt <= maxAttempts) {
            try {
                val res = backend.chat(config, aiSystemPrompt(request.capability), userPrompt)
                if (res.httpStatus in 200..299 && !res.text.isNullOrBlank()) {
                    val success = AiResult.Success(taskId, request.capability, res.text, config.model, System.currentTimeMillis() - started, attempt)
                    idempotency.put(taskId, success)
                    return success
                }
                val retryable = AiRetryPolicy.shouldRetry(res.httpStatus, attempt, maxAttempts - 1)
                lastFailure = AiResult.Failure(
                    taskId, request.capability, if (res.httpStatus == 429) "RATE_LIMITED" else "HTTP_ERROR",
                    redactAiSecrets(res.error ?: "模型服务返回 ${res.httpStatus}，请检查模型名称与额度", config.apiKey),
                    retryable,
                )
                if (!retryable) return lastFailure
            } catch (e: SocketTimeoutException) {
                lastFailure = AiResult.Failure(taskId, request.capability, "TIMEOUT", "模型服务超时（${config.timeoutMs / 1000} 秒），可稍后重试或换更快模型", retryable = true)
            } catch (e: IOException) {
                lastFailure = AiResult.Failure(taskId, request.capability, "NETWORK_ERROR", "无法连接模型服务：${redactAiSecrets(e.javaClass.simpleName, config.apiKey)}", retryable = true)
            } catch (e: Exception) {
                return AiResult.Failure(taskId, request.capability, "INTERNAL_ERROR", redactAiSecrets(e.message ?: "未知错误", config.apiKey), retryable = false)
            }
            if (attempt < maxAttempts) delay(AiRetryPolicy.backoffMs(attempt))
            attempt++
        }
        return lastFailure ?: AiResult.Failure(taskId, request.capability, "UNKNOWN", "模型调用失败", retryable = true)
    }
}
