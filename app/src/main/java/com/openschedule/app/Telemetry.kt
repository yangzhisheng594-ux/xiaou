package com.openschedule.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * 运营埋点：只回答三件事——这个装机有没有被打开过、今天有几台设备在用、哪些功能真有人用。
 *
 * 上报走 `api.aijiayouzhan.com/api/ops/event`，和崩溃预警共用同一个服务端入口。只带匿名设备 ID、
 * 事件名、版本号、功能名；不带学号、姓名、手机号，也不带课表和成绩内容。
 *
 * 事件先落盘再发，发送失败留到下次启动；上传全程在后台线程，埋点自身出任何问题都不影响 App 使用。
 */
internal object Telemetry {

    private const val ENDPOINT = "https://api.aijiayouzhan.com/api/ops/event"
    private const val PREFS = "xiaou_telemetry"
    private const val KEY_UID = "uid"
    private const val KEY_FIRST_OPEN = "first_open_done"
    private const val PENDING = "telemetry_pending.jsonl"
    /** 待发事件上限：断网久了也不会把手机空间占满。 */
    private const val MAX_PENDING = 400
    /** 单次上报条数，和服务端 50 条/次的上限对齐。 */
    private const val BATCH = 50

    private val lock = Any()

    @Volatile
    private var busy = false

    /**
     * 在 Application.onCreate 里调用。首次安装发 `first_open`，之后每次启动发 `launch`；
     * 两者都由服务端按北京时间切天，所以"新增"和"日活"能直接算出来。
     */
    fun install(context: Context) {
        val app = context.applicationContext
        // 隐私合规：未点同意或用户关掉了匿名统计，就什么都不发
        if (!com.openschedule.core.data.PrivacyConsent.isAnalyticsEnabled(app)) return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val uid = ensureUid(prefs)
        val firstOpen = !prefs.getBoolean(KEY_FIRST_OPEN, false)
        if (firstOpen) prefs.edit().putBoolean(KEY_FIRST_OPEN, true).apply()
        enqueue(app, if (firstOpen) "first_open" else "launch", "")
        flush(app, uid)
    }

    /** 功能打点：`name` 用稳定英文短名（如 timetable、campus_portal、materials），别带用户内容。 */
    fun feature(context: Context, name: String) {
        if (name.isBlank()) return
        val app = context.applicationContext
        if (!com.openschedule.core.data.PrivacyConsent.isAnalyticsEnabled(app)) return
        enqueue(app, "feature", name.trim().take(60))
        flush(app, ensureUid(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)))
    }

    private fun ensureUid(prefs: android.content.SharedPreferences): String {
        val saved = prefs.getString(KEY_UID, null)
        if (!saved.isNullOrBlank()) return saved
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_UID, created).apply()
        return created
    }

    private fun pendingFile(context: Context) = File(context.filesDir, PENDING)

    private fun enqueue(context: Context, event: String, extra: String) {
        runCatching {
            val line = JSONObject().apply {
                put("e", event)
                if (extra.isNotEmpty()) put("x", extra)
            }.toString()
            synchronized(lock) {
                val file = pendingFile(context)
                val lines = readLines(file).toMutableList()
                lines.add(line)
                file.writeText(lines.takeLast(MAX_PENDING).joinToString("\n"))
            }
        }
    }

    private fun flush(context: Context, uid: String) {
        if (busy) return
        busy = true
        Thread({
            try {
                val file = pendingFile(context)
                repeat(8) {
                    val lines = synchronized(lock) { readLines(file) }
                    if (lines.isEmpty()) return@repeat
                    val batch = lines.take(BATCH)
                    val events = JSONArray()
                    for (line in batch) {
                        runCatching { JSONObject(line) }.getOrNull()?.let { events.put(it) }
                    }
                    if (!post(context, uid, events)) return@repeat
                    synchronized(lock) {
                        val rest = readLines(file).drop(batch.size)
                        if (rest.isEmpty()) file.delete() else file.writeText(rest.joinToString("\n"))
                    }
                }
            } catch (_: Throwable) {
                // 埋点失败不做任何提示，也不重试到影响启动
            } finally {
                busy = false
            }
        }, "xiaou-telemetry").start()
    }

    private fun post(context: Context, uid: String, events: JSONArray): Boolean {
        if (events.length() == 0) return true
        val body = JSONObject().apply {
            put("uid", uid)
            put("ver", versionName(context))
            put("vc", versionCode(context))
            put("events", events)
        }.toString()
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
            code in 200..299
        } catch (_: Throwable) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    private fun readLines(file: File): List<String> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "?" }

    private fun versionCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }.getOrNull() ?: 0L
}
