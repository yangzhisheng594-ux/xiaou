package com.openschedule.app.games

import org.json.JSONArray
import org.json.JSONObject

/** 开发者投稿的小游戏 manifest（manifest.json）。 */
data class MinigameManifest(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String = "",
    val entry: String = "index.html",
    val icon: String = "",
    val orientation: String = "portrait",
    val permissions: List<String> = emptyList(),
    val network: Boolean = false,
)

/** 小游戏包规则：客户端预检与 Worker 校验同一套口径（见 server/games-api/src/index.js validateManifest）。 */
object MinigameRules {
    const val MAX_ZIP_BYTES = 5 * 1024 * 1024
    const val MAX_UNZIPPED_BYTES = 12 * 1024 * 1024
    const val MAX_FILES = 200
    val ALLOWED_PERMISSIONS = setOf("sound", "haptic", "score")
    private val ID_RE = Regex("^[a-z0-9][a-z0-9._-]{2,40}$")
    private val VERSION_RE = Regex("^\\d+\\.\\d+\\.\\d+$")
    private val SCHEME_RE = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    fun safeRelPath(path: String): Boolean {
        if (path.isEmpty() || path.length > 120) return false
        if (path.startsWith("/") || path.contains('\\') || path.contains("..")) return false
        if (SCHEME_RE.containsMatchIn(path)) return false
        if (path.any { it < ' ' }) return false
        return true
    }

    fun parseManifest(json: String): MinigameManifest? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        fun text(name: String, fallback: String = ""): String =
            if (o.isNull(name)) fallback else o.optString(name, fallback)
        val perms = o.optJSONArray("permissions")
        val permissions = if (perms == null) emptyList() else (0 until perms.length()).map { idx ->
            if (perms.isNull(idx)) "" else perms.optString(idx, "")
        }
        return MinigameManifest(
            id = text("id"),
            name = text("name"),
            version = text("version"),
            author = text("author"),
            description = text("description"),
            entry = text("entry", "index.html").ifBlank { "index.html" },
            icon = text("icon"),
            orientation = text("orientation", "portrait").ifBlank { "portrait" },
            permissions = permissions,
            network = o.optBoolean("network", false),
        )
    }

    /** 返回错误码；合格返回 null。 */
    fun validateManifest(m: MinigameManifest): String? {
        if (!ID_RE.matches(m.id)) return "bad_id"
        val nameLen = m.name.trim().let { it.codePointCount(0, it.length) }
        if (nameLen !in 1..16) return "bad_name"
        if (!VERSION_RE.matches(m.version)) return "bad_version"
        val authorLen = m.author.trim().let { it.codePointCount(0, it.length) }
        if (authorLen !in 1..16) return "bad_author"
        if (!safeRelPath(m.entry) || m.entry == "manifest.json") return "bad_entry"
        if (m.icon.isNotEmpty() && !safeRelPath(m.icon)) return "bad_icon"
        if (m.network) return "network_not_allowed"
        if (m.permissions.any { it !in ALLOWED_PERMISSIONS }) return "bad_permissions"
        return null
    }

    /** zip 内条目名检查：相对路径、无穿越、文件数 ≤200。 */
    fun validateZipEntries(names: List<String>): String? {
        var files = 0
        for (raw in names) {
            val name = raw.trimEnd('/')
            if (name.isEmpty()) continue
            if (raw.startsWith("/") || raw.contains('\\') || name.split('/').any { it == ".." } || raw.any { it < ' ' }) return "bad_zip_entry"
            if (raw.contains(':')) return "bad_zip_entry"
            if (!raw.endsWith("/")) files++
        }
        if (files == 0) return "empty_zip"
        if (files > MAX_FILES) return "too_many_files"
        return null
    }

    fun humanError(code: String): String = when (code) {
        "bad_json", "bad_manifest" -> "manifest.json 格式不对"
        "bad_id" -> "id 需为 3~41 位小写字母/数字/点/横线"
        "bad_name" -> "游戏名 1~16 个字"
        "bad_version" -> "版本号需形如 1.0.0"
        "bad_author" -> "作者名 1~16 个字"
        "bad_entry", "bad_icon" -> "入口/图标路径不合法"
        "network_not_allowed" -> "第一版不支持联网游戏（network 必须为 false）"
        "bad_permissions" -> "permissions 只支持 sound / haptic / score"
        "bad_zip_entry" -> "zip 内含非法路径（.. / 绝对路径 / 反斜杠）"
        "empty_zip" -> "zip 是空的"
        "too_many_files" -> "文件数超过 200"
        "missing_manifest" -> "zip 根目录缺少 manifest.json"
        "missing_entry" -> "zip 内缺少入口文件"
        "not_zip" -> "不是有效的 zip 文件"
        "not_html" -> "只支持 zip 或单个 HTML 文件"
        "empty" -> "文件是空的"
        "zip_too_large" -> "文件超过 5MB"
        "unzipped_too_large" -> "解压后超过 12MB"
        else -> "预检未通过（$code）"
    }
}

/** 小写十六进制 SHA-256，与 Worker / 目录里的 sha256 对账用。 */
fun sha256Hex(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun String.takeCodePoints(max: Int): String {
    if (codePointCount(0, length) <= max) return this
    return substring(0, offsetByCodePoints(0, max))
}

/**
 * 把单个 HTML 小游戏包成小U小游戏 zip：自动生成 manifest，用户不用自己写 json / 打包。
 * 作者留空时默认「匿名玩家」。
 */
fun packSingleHtmlGame(htmlBytes: ByteArray, name: String, author: String): Pair<MinigameManifest, ByteArray> {
    val manifest = MinigameManifest(
        id = "u" + java.util.UUID.randomUUID().toString().replace("-", "").take(12),
        name = name.trim().takeCodePoints(16).ifBlank { "我的小游戏" },
        version = "1.0.0",
        author = author.trim().takeCodePoints(16).ifBlank { "匿名玩家" },
        entry = "index.html",
        orientation = "portrait",
        permissions = emptyList(),
        network = false,
    )
    val json = JSONObject()
        .put("id", manifest.id)
        .put("name", manifest.name)
        .put("version", manifest.version)
        .put("author", manifest.author)
        .put("entry", manifest.entry)
        .put("orientation", manifest.orientation)
        .put("network", false)
    val out = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(out).use { zos ->
        zos.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
        zos.write(json.toString().toByteArray(Charsets.UTF_8))
        zos.closeEntry()
        zos.putNextEntry(java.util.zip.ZipEntry("index.html"))
        zos.write(htmlBytes)
        zos.closeEntry()
    }
    return manifest to out.toByteArray()
}