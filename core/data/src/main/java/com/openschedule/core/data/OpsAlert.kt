package com.openschedule.core.data

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 静默失败上报：热更新、检查更新、公告拉取这类被 catch 掉只写本地日志的失败，
 * 复用崩溃预警通道（/api/crash/report）落库并推到企业微信机器人。
 *
 * 同一个 key 客户端 10 分钟内只报一次；上报在后台线程，任何异常都不影响主流程。
 */
object OpsAlert {

    private const val ENDPOINT = "https://api.aijiayouzhan.com/api/crash/report"
    private const val PREFS = "xiaou_ops_alert"
    private const val MIN_INTERVAL_MS = 10 * 60_000L

    fun report(context: Context, key: String, message: String, detail: String = "") {
        // 隐私合规：未同意或用户关掉崩溃诊断时不上报
        if (!PrivacyConsent.isDiagnosticsEnabled(context)) return
        runCatching {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            synchronized(this) {
                if (now - prefs.getLong(key, 0L) < MIN_INTERVAL_MS) return
                prefs.edit().putLong(key, now).apply()
            }
            val body = JSONObject().apply {
                put("appVersion", "小U ${versionName(app)} (${versionCode(app)})")
                put(
                    "platform",
                    "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                )
                put("message", ("【小U-静默失败】$key: ${message.replace(Regex("\\s+"), " ")}").take(400))
                put("stack", "")
                put("detail", detail.take(1500))
            }.toString()
            Thread({ post(body) }, "xiaou-ops-alert").start()
        }
    }

    private fun post(body: String) {
        var connection: HttpURLConnection? = null
        try {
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
            connection.responseCode
        } catch (_: Throwable) {
            // 上报失败不做任何处理：故障本身已经记在 AppLog
        } finally {
            connection?.disconnect()
        }
    }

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
