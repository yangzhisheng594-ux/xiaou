package com.openschedule.app.games

import android.content.Context
import com.openschedule.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 小游戏云服务（排行榜 / 开放投稿 / 联机房间）的客户端配置与匿名身份。
 * BuildConfig.GAME_API_BASE 由 gradle.properties 的 xiaou.gameApiBase 注入；留空时 [enabled] 为 false，相关入口隐藏、其余玩法不联网。
 */
object GameCloud {
    const val GAME_2048 = "hecheng-huannong"
    const val PREF = "xiaou_games"
    private const val KEY_UID = "anon_uid"
    private const val KEY_NICK = "leaderboard_name"

    val baseUrl: String get() = BuildConfig.GAME_API_BASE.trim().trimEnd('/')
    val enabled: Boolean get() = baseUrl.startsWith("https://")

    /** 设备级匿名 UUID，不含学号/姓名/手机号。 */
    @Synchronized
    fun uid(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_UID, null)
        if (!saved.isNullOrBlank()) return saved
        val fresh = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_UID, fresh).apply()
        return fresh
    }

    fun nick(context: Context): String =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_NICK, "").orEmpty()

    fun setNick(context: Context, name: String) {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_NICK, name.trim()).apply()
    }
}

/** 小U 小游戏云服务的 HTTP 封装（同步调用，需在 IO 线程执行）。 */
object GamesApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class BoardEntry(val rank: Int, val name: String, val score: Int, val updatedAt: Long, val me: Boolean)
    data class Board(val list: List<BoardEntry>, val me: BoardEntry?)
    data class SubmitResult(val best: Int, val name: String, val rank: Int, val top100: Boolean, val improved: Boolean)

    private fun get(path: String): JSONObject {
        val req = Request.Builder().url(GameCloud.baseUrl + path).get().build()
        client.newCall(req).execute().use { resp ->
            val obj = parse(readTextLimited(resp.body, MAX_JSON_BYTES))
            if (!resp.isSuccessful || !obj.optBoolean("ok")) throw IllegalStateException(obj.optString("error", "http_${resp.code}"))
            return obj
        }
    }

    private fun post(path: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url(GameCloud.baseUrl + path).post(body.toString().toRequestBody(jsonType)).build()
        client.newCall(req).execute().use { resp ->
            val obj = parse(readTextLimited(resp.body, MAX_JSON_BYTES))
            if (!resp.isSuccessful || !obj.optBoolean("ok")) throw IllegalStateException(obj.optString("error", "http_${resp.code}"))
            return obj
        }
    }

    private fun parse(text: String): JSONObject = runCatching { JSONObject(text) }.getOrElse { JSONObject() }

    private fun readBytesLimited(body: okhttp3.ResponseBody?, limit: Long): ByteArray {
        if (body == null) return ByteArray(0)
        if (body.contentLength() > limit) throw IOException("响应内容过大")
        val input = body.byteStream()
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                if (n == 0) continue
                total += n
                if (total > limit) throw IOException("响应内容过大")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    private fun readTextLimited(body: okhttp3.ResponseBody?, limit: Long): String {
        val bytes = readBytesLimited(body, limit)
        return String(bytes, Charsets.UTF_8)
    }

    private fun getBytes(path: String): ByteArray {
        val req = Request.Builder().url(GameCloud.baseUrl + path).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("http_${resp.code}")
            return readBytesLimited(resp.body, MAX_MINIGAME_BYTES)
        }
    }

    /* ---------- 排行榜 ---------- */

    fun board(game: String, uid: String, limit: Int = 100): Result<Board> = runCatching {
        val obj = get("/games/board?game=${enc(game)}&uid=${enc(uid)}&limit=$limit")
        val arr = obj.optJSONArray("list") ?: JSONArray()
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            BoardEntry(o.optInt("rank"), o.optString("name"), o.optInt("score"), o.optLong("updatedAt"), o.optBoolean("me"))
        }
        val me = obj.optJSONObject("me")?.let {
            BoardEntry(it.optInt("rank"), it.optString("name"), it.optInt("score"), it.optLong("updatedAt"), true)
        }
        Board(list, me)
    }

    fun submitScore(game: String, uid: String, name: String, score: Int): Result<SubmitResult> = runCatching {
        val obj = post("/games/score", JSONObject().put("game", game).put("uid", uid).put("name", name).put("score", score))
        SubmitResult(obj.optInt("best"), obj.optString("name"), obj.optInt("rank"), obj.optBoolean("top100"), obj.optBoolean("improved"))
    }

    /* ---------- 开放投稿小游戏 ---------- */

    data class CatalogGame(
        val id: String,
        val name: String,
        val version: String,
        val author: String,
        val description: String,
        val entry: String,
        val orientation: String,
        val permissions: List<String>,
        val sizeBytes: Int,
        val sha256: String,
        val downloadPath: String,
    )

    fun minigameCatalog(): Result<List<CatalogGame>> = runCatching {
        val obj = get("/minigames/catalog")
        val arr = obj.optJSONArray("minigames") ?: JSONArray()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val perms = o.optJSONArray("permissions") ?: JSONArray()
            CatalogGame(
                id = o.optString("id"),
                name = o.optString("name"),
                version = o.optString("version"),
                author = o.optString("author"),
                description = o.optString("description"),
                entry = o.optString("entry", "index.html"),
                orientation = o.optString("orientation", "portrait"),
                permissions = (0 until perms.length()).map { perms.optString(it) },
                sizeBytes = o.optInt("sizeBytes"),
                sha256 = o.optString("sha256"),
                downloadPath = o.optString("download"),
            )
        }
    }

    fun downloadMinigame(path: String): Result<ByteArray> = runCatching { getBytes(path) }

    fun submitMinigame(manifest: MinigameManifest, contact: String, zipBytes: ByteArray): Result<Unit> = runCatching {
        val perms = JSONArray()
        manifest.permissions.forEach { perms.put(it) }
        val m = JSONObject()
            .put("schema", 1)
            .put("id", manifest.id)
            .put("name", manifest.name)
            .put("version", manifest.version)
            .put("author", manifest.author)
            .put("description", manifest.description)
            .put("entry", manifest.entry)
            .put("icon", manifest.icon)
            .put("orientation", manifest.orientation)
            .put("permissions", perms)
            .put("network", false)
        val body = JSONObject()
            .put("manifest", m)
            .put("contact", contact)
            .put("zipBase64", android.util.Base64.encodeToString(zipBytes, android.util.Base64.NO_WRAP))
        post("/minigames/submit", body)
        Unit
    }

    /* ---------- 联机房 ---------- */

    data class RoomMove(val x: Int, val y: Int, val side: Int)
    data class RoomState(
        val code: String,
        val status: String,
        val hostName: String,
        val guestName: String,
        val hostSide: Int,
        val yourSide: Int,
        val turn: Int,
        val seq: Int,
        val moves: List<RoomMove>,
        val winner: Int?,
    ) {
        val waiting: Boolean get() = status == "waiting"
        val playing: Boolean get() = status == "playing"
        val finished: Boolean get() = status == "finished"
    }

    private fun parseRoom(obj: JSONObject): RoomState {
        if (!obj.optBoolean("ok")) throw IllegalStateException(obj.optString("error", "room_error"))
        val arr = obj.optJSONArray("moves") ?: JSONArray()
        val moves = (0 until arr.length()).mapNotNull { i ->
            val m = arr.optJSONArray(i) ?: return@mapNotNull null
            RoomMove(m.optInt(0), m.optInt(1), m.optInt(2))
        }
        val winner = if (obj.isNull("winner")) null else obj.optInt("winner")
        return RoomState(
            code = obj.optString("code"),
            status = obj.optString("status"),
            hostName = obj.optString("hostName"),
            guestName = obj.optString("guestName"),
            hostSide = obj.optInt("hostSide", 1),
            yourSide = obj.optInt("yourSide"),
            turn = obj.optInt("turn", 1),
            seq = obj.optInt("seq"),
            moves = moves,
            winner = winner,
        )
    }

    /** 创建房间：返回（6 位房间号, 我方执子 1黑/2白）。 */
    fun createRoom(uid: String, name: String): Result<Pair<String, Int>> = runCatching {
        val obj = post("/rooms/create", JSONObject().put("game", "gomoku").put("uid", uid).put("name", name))
        obj.optString("code") to obj.optInt("side", 1)
    }

    fun joinRoom(code: String, uid: String, name: String): Result<RoomState> = runCatching {
        parseRoom(post("/rooms/join", JSONObject().put("code", code).put("uid", uid).put("name", name)))
    }

    fun roomState(code: String, uid: String): Result<RoomState> = runCatching {
        parseRoom(get("/rooms/state?code=${enc(code)}&uid=${enc(uid)}"))
    }

    fun roomMove(code: String, uid: String, seq: Int, x: Int, y: Int): Result<Int> = runCatching {
        val obj = post("/rooms/move", JSONObject().put("code", code).put("uid", uid).put("seq", seq).put("x", x).put("y", y))
        obj.optInt("seq", seq + 1)
    }

    fun roomResign(code: String, uid: String): Result<Unit> = runCatching {
        post("/rooms/resign", JSONObject().put("code", code).put("uid", uid))
        Unit
    }

    fun roomLeave(code: String, uid: String): Result<Unit> = runCatching {
        post("/rooms/leave", JSONObject().put("code", code).put("uid", uid))
        Unit
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    private const val MAX_JSON_BYTES = 1024L * 1024
    private const val MAX_MINIGAME_BYTES = 8L * 1024 * 1024
}