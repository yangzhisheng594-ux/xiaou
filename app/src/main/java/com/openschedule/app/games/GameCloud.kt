package com.openschedule.app.games

import android.content.Context
import com.openschedule.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 小游戏云服务（排行榜 / 开放投稿 / 联机房间）的客户端配置与匿名身份。
 * BuildConfig.GAME_API_BASE 由 gradle.properties 的 xiaou.gameApiBase 注入；留空时 [enabled] 为 false，相关入口隐藏、其余玩法不联网。
 * 正式环境只认 https；本机局域网 http（192.168/10/172.16-31/localhost）仅用于宿舍同 WiFi 联调。
 */
object GameCloud {
    const val GAME_2048 = "hecheng-huannong"
    const val PREF = "xiaou_games"
    private const val KEY_UID = "anon_uid"
    private const val KEY_NICK = "leaderboard_name"
    private val UID_RE = Regex("^[A-Za-z0-9_-]{8,64}$")

    val baseUrl: String get() = BuildConfig.GAME_API_BASE.trim().trimEnd('/')
    private val localHttp = Regex("^http://(localhost|127\\.0\\.0\\.1|10\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+)(:\\d+)?$")
    val enabled: Boolean get() = baseUrl.startsWith("https://") || localHttp.matches(baseUrl)

    /** 设备级匿名 UUID，不含学号/姓名/手机号。旧版本存下的非法值自动重置，避免服务端拒收。 */
    @Synchronized
    fun uid(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_UID, null)
        if (!saved.isNullOrBlank() && UID_RE.matches(saved)) return saved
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
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /** 跨境公网偶发丢包：普通读请求和房间操作自动重试一次，首次失败 350ms 后重发。 */
    private fun execute(req: Request, retries: Int): Response {
        var last: IOException? = null
        for (attempt in 0..retries) {
            try {
                return client.newCall(req).execute()
            } catch (e: IOException) {
                last = e
                if (attempt < retries) Thread.sleep(350)
            }
        }
        throw last ?: IOException("network")
    }

    data class BoardEntry(val rank: Int, val name: String, val score: Int, val updatedAt: Long, val me: Boolean)
    data class Board(val list: List<BoardEntry>, val me: BoardEntry?)
    data class SubmitResult(val best: Int, val name: String, val rank: Int, val top100: Boolean, val improved: Boolean)

    private fun get(path: String): JSONObject {
        val req = Request.Builder().url(GameCloud.baseUrl + path).get().build()
        execute(req, retries = 1).use { resp ->
            val obj = parse(readTextLimited(resp.body, MAX_JSON_BYTES))
            if (!resp.isSuccessful || !obj.optBoolean("ok")) throw IllegalStateException(obj.optString("error", "http_${resp.code}"))
            return obj
        }
    }

    private fun post(path: String, body: JSONObject, retries: Int = 0): JSONObject {
        val req = Request.Builder().url(GameCloud.baseUrl + path).post(body.toString().toRequestBody(jsonType)).build()
        execute(req, retries = retries).use { resp ->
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

    /* ---------- 联机房（CF 式房间大厅 + 多容量） ---------- */

    data class RoomMove(
        val x: Int,
        val y: Int,
        val side: Int,
        val toX: Int? = null,
        val toY: Int? = null,
    ) {
        val pass: Boolean get() = x < 0 && y < 0
    }
    data class RoomPlayer(
        val name: String,
        val seat: Int,
        val team: Int,
        val host: Boolean,
        val you: Boolean,
    )

    data class RoomState(
        val code: String,
        val game: String = "gomoku",
        val title: String = "",
        val status: String,
        val hostName: String,
        val guestName: String,
        val hostSide: Int,
        val yourSide: Int,
        val yourSeat: Int = -1,
        val yourTeam: Int = 0,
        val turn: Int,
        val currentSeat: Int = 0,
        val turnName: String = "",
        val maxPlayers: Int = 2,
        val teamSize: Int = 1,
        val playerCount: Int = 0,
        val players: List<RoomPlayer> = emptyList(),
        val seq: Int,
        val moves: List<RoomMove>,
        val winner: Int?,
    ) {
        val waiting: Boolean get() = status == "waiting"
        val playing: Boolean get() = status == "playing"
        val finished: Boolean get() = status == "finished"
        val missing: Int get() = (maxPlayers - playerCount).coerceAtLeast(0)
        val isMyTurn: Boolean get() = currentSeat == yourSeat && yourSeat >= 0
    }

    data class RoomSummary(
        val code: String,
        val game: String,
        val title: String,
        val hostName: String,
        val maxPlayers: Int,
        val teamSize: Int,
        val playerCount: Int,
        val missing: Int,
        val players: List<RoomPlayer>,
        val createdAt: Long,
        val isHost: Boolean,
        val joined: Boolean,
    )

    private fun parseRoomPlayers(arr: JSONArray?): List<RoomPlayer> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val p = arr.optJSONObject(i) ?: return@mapNotNull null
            RoomPlayer(
                name = p.optString("name"),
                seat = p.optInt("seat", i),
                team = p.optInt("team", 1),
                host = p.optBoolean("host"),
                you = p.optBoolean("you"),
            )
        }
    }

    private fun parseRoom(obj: JSONObject): RoomState {
        if (!obj.optBoolean("ok")) throw IllegalStateException(obj.optString("error", "room_error"))
        val arr = obj.optJSONArray("moves") ?: JSONArray()
        val moves = (0 until arr.length()).mapNotNull { i ->
            val m = arr.optJSONArray(i) ?: return@mapNotNull null
            if (m.length() >= 5) {
                RoomMove(m.optInt(0), m.optInt(1), m.optInt(4), m.optInt(2), m.optInt(3))
            } else {
                RoomMove(m.optInt(0), m.optInt(1), m.optInt(2))
            }
        }
        val winner = if (obj.isNull("winner")) null else obj.optInt("winner")
        val yourSide = obj.optInt("yourSide")
        val maxPlayers = obj.optInt("maxPlayers", 2).coerceAtLeast(2)
        val turn = obj.optInt("turn", 1)
        val fallbackSeat = if (yourSide > 0) (if (yourSide == obj.optInt("hostSide", 1)) 0 else 1) else -1
        return RoomState(
            code = obj.optString("code"),
            game = obj.optString("game", "gomoku"),
            title = obj.optString("title"),
            status = obj.optString("status"),
            hostName = obj.optString("hostName"),
            guestName = obj.optString("guestName"),
            hostSide = obj.optInt("hostSide", 1),
            yourSide = yourSide,
            yourSeat = obj.optInt("yourSeat", fallbackSeat),
            yourTeam = obj.optInt("yourTeam", yourSide),
            turn = turn,
            currentSeat = obj.optInt("currentSeat", (turn - 1).coerceIn(0, maxPlayers - 1)),
            turnName = obj.optString("turnName"),
            maxPlayers = maxPlayers,
            teamSize = obj.optInt("teamSize", maxPlayers / 2),
            playerCount = obj.optInt("playerCount", 1),
            players = parseRoomPlayers(obj.optJSONArray("players")),
            seq = obj.optInt("seq"),
            moves = moves,
            winner = winner,
        )
    }

    /**
     * 创建房间：四款棋类传 maxPlayers=2(1V1) 或 6(3V3)；以后赛车 5 人混战传
     * game="racing", maxPlayers=5, teamSize=0 即可，服务端返回完整房间状态。
     */
    fun createRoom(
        uid: String,
        name: String,
        maxPlayers: Int = 2,
        title: String = "",
        game: String = "gomoku",
        teamSize: Int = maxPlayers / 2,
    ): Result<RoomState> = runCatching {
        val body = JSONObject()
            .put("game", game)
            .put("uid", uid)
            .put("name", name)
            .put("maxPlayers", maxPlayers)
            .put("teamSize", teamSize)
            .put("title", title)
        parseRoom(post("/rooms/create", body, retries = 1))
    }

    fun listRooms(uid: String, game: String = "gomoku"): Result<List<RoomSummary>> = runCatching {
        val obj = get("/rooms/list?game=${enc(game)}&uid=${enc(uid)}")
        val arr = obj.optJSONArray("rooms") ?: JSONArray()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            RoomSummary(
                code = o.optString("code"),
                game = o.optString("game", game),
                title = o.optString("title"),
                hostName = o.optString("hostName"),
                maxPlayers = o.optInt("maxPlayers", 2),
                teamSize = o.optInt("teamSize", 1),
                playerCount = o.optInt("playerCount", 1),
                missing = o.optInt("missing", 0),
                players = parseRoomPlayers(o.optJSONArray("players")),
                createdAt = o.optLong("createdAt"),
                isHost = o.optBoolean("isHost"),
                joined = o.optBoolean("joined"),
            )
        }
    }

    fun joinRoom(code: String, uid: String, name: String): Result<RoomState> = runCatching {
        parseRoom(post("/rooms/join", JSONObject().put("code", code).put("uid", uid).put("name", name), retries = 1))
    }

    fun roomState(code: String, uid: String): Result<RoomState> = runCatching {
        parseRoom(get("/rooms/state?code=${enc(code)}&uid=${enc(uid)}"))
    }

    fun roomMove(
        code: String,
        uid: String,
        seq: Int,
        x: Int,
        y: Int,
        toX: Int? = null,
        toY: Int? = null,
    ): Result<Int> = runCatching {
        val body = JSONObject().put("code", code).put("uid", uid).put("seq", seq).put("x", x).put("y", y)
        if (toX != null && toY != null) body.put("toX", toX).put("toY", toY)
        val obj = post("/rooms/move", body)
        obj.optInt("seq", seq + 1)
    }

    fun roomResign(code: String, uid: String): Result<Unit> = runCatching {
        post("/rooms/resign", JSONObject().put("code", code).put("uid", uid), retries = 1)
        Unit
    }

    fun roomLeave(code: String, uid: String): Result<Unit> = runCatching {
        post("/rooms/leave", JSONObject().put("code", code).put("uid", uid), retries = 1)
        Unit
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    private const val MAX_JSON_BYTES = 1024L * 1024
    private const val MAX_MINIGAME_BYTES = 8L * 1024 * 1024
}