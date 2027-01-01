package com.openschedule.app

import android.content.Context
import android.os.Build
import android.os.Process
import com.openschedule.core.data.AppLog
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.system.exitProcess

/**
 * 包崩溃预警：未捕获异常 → 同步落盘 → 下次启动上报到友友校园企业微信机器人。
 *
 * 崩溃当下进程已经不可靠，只做一件事：把脱敏后的崩溃摘要写进 `filesDir/crash_pending/`
 * （不放 cacheDir，免得清缓存把日志清掉），然后交还给已有的处理器（AppLog + 系统默认）。
 * 上报走 `api.aijiayouzhan.com/api/crash/report`：和 U资料 / 反馈共用同一个服务端入口，
 * webhook 只存在 Cloudflare 环境变量里，不进公开仓库；失败保留文件，下次启动再报。
 */
internal object CrashReporter {

    private const val DIR = "crash_pending"
    private const val PREFS = "xiaou_crash_reporter"
    private const val KEY_ENABLED = "enabled"
    /** 同一版本一次启动最多报几条，防崩溃循环刷屏。 */
    private const val MAX_UPLOAD_PER_LAUNCH = 3
    /** 待报文件最多留几个，崩溃循环时最旧的丢掉。 */
    private const val MAX_PENDING = 10
    private const val FINGERPRINT_FRAMES = 5
    private const val FINGERPRINT_CAUSES = 5
    private const val ENDPOINT = "https://api.aijiayouzhan.com/api/crash/report"

    private val keyValue = Regex(
        """(?i)\b(password|passwd|pwd|token|tgc|ticket|sessionid|session|auth|authorization|secret|key)=([^\s&"']+)""",
    )
    private val jsonSecret = Regex(
        """(?i)("?(?:password|passwd|pwd|token|tgc|ticket|sessionid|session|auth|authorization|secret|key)"?\s*[:=]\s*"?)([^"\s,}&]+)""",
    )
    private val queryString = Regex("""\?[^\s"')]*""")
    private val longDigits = Regex("""(?<!\d)\d{10,}(?!\d)""")
    @Volatile
    private var installed = false

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    /** 在 Application.onCreate 里尽早调用；会保留并继续调用之前安装的崩溃处理器。 */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { if (isEnabled(app)) write(app, thread, throwable) }
            if (previous != null) {
                runCatching { previous.uncaughtException(thread, throwable) }.onFailure {
                    Process.killProcess(Process.myPid())
                    exitProcess(10)
                }
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    /** 启动后在后台线程调用：把上次留下的崩溃报告逐条上报，成功删除，失败留到下次。 */
    fun uploadPending(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) return
        val files = dir(app)
            .listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.sortedBy { it.name }
            ?: return
        var uploaded = 0
        for (file in files.take(MAX_UPLOAD_PER_LAUNCH)) {
            val body = runCatching { file.readText() }.getOrNull() ?: continue
            if (runCatching { JSONObject(body) }.isFailure) {
                file.delete()
                continue
            }
            if (!postJson(body)) break
            file.delete()
            uploaded++
        }
        if (uploaded > 0) AppLog.i("Crash", "崩溃预警已上报 $uploaded 条")
    }

    private fun write(context: Context, thread: Thread, throwable: Throwable) {
        val directory = dir(context).apply { mkdirs() }
        directory.listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.sortedBy { it.name }
            ?.dropLast(MAX_PENDING - 1)
            ?.forEach { runCatching { it.delete() } }

        val appVersion = "小U ${versionName(context)} (${versionCode(context)})"
        val platform = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        val stackWriter = StringWriter()
        runCatching { throwable.printStackTrace(PrintWriter(stackWriter)) }
        val stack = redact(stackWriter.toString()).take(1800)
        val summary = redact(throwable.message.orEmpty())
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(120)
        val message = buildString {
            append("【小U】")
            append(throwable.javaClass.simpleName)
            if (summary.isNotBlank()) append(": ").append(summary)
        }.take(500)
        val fingerprint = runCatching { fingerprint(throwable) }.getOrNull().orEmpty()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val detail = buildString {
            append("fingerprint=").append(fingerprint).append('\n')
            append("thread=").append(thread.name).append('\n')
            append("time=").append(time).append('\n')
            append("device=").append(platform).append('\n')
        }.take(800)
        val payload = JSONObject().apply {
            put("appVersion", appVersion)
            put("platform", platform)
            put("message", message)
            put("stack", stack)
            put("detail", detail)
        }
        val file = File(directory, "${System.currentTimeMillis()}.json")
        file.writeText(payload.toString())
    }

    private fun dir(context: Context) = File(context.filesDir, DIR)

    private fun postJson(body: String): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "XiaoU-Android")
            }
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            if (code !in 200..299) return false
            runCatching { JSONObject(text).optBoolean("ok", true) }.getOrDefault(true)
        } catch (_: Throwable) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    /** 崩溃指纹：同一种异常、同一处栈顶帧得到同一个值，后台按指纹归组。 */
    internal fun fingerprint(throwable: Throwable): String {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val key = buildString {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < FINGERPRINT_CAUSES && seen.add(current)) {
                append(current.javaClass.name).append('\n')
                current.stackTrace.take(FINGERPRINT_FRAMES).forEach {
                    append(it.className).append('.').append(it.methodName).append('\n')
                }
                current = current.cause
                depth++
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /** 堆栈/go 异常里可能带密码、token、学号、手机号；上报前统一脱敏。 */
    internal fun redact(input: String): String = input
        .replace(jsonSecret, "$1***")
        .replace(keyValue, "$1=***")
        .replace(queryString, "?…")
        .replace(longDigits, "***")

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "?" }

    private fun versionCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }.getOrNull() ?: 0L
}
