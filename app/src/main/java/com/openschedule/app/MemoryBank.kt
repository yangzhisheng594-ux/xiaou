package com.openschedule.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** 用户导入的记忆翻牌题库：本地文件导入后离线保存，在线链接订阅后随时可更新。 */
internal data class MemoryBankPack(
    val id: String,
    val name: String,
    val pairs: List<Pair<String, String>>,
    val accentArgb: Long,
    val sourceUrl: String? = null,
    val updatedAt: Long = 0L,
)

internal object MemoryBankStore {
    private const val PREFS = "xiaou_games"
    private const val KEY = "memory_banks_v1"
    private const val MAX_CHARS = 262_144
    private const val MAX_PAIRS = 500
    private const val MIN_PAIRS = 4
    private const val MAX_FACE_CHARS = 60
    private val ACCENTS = longArrayOf(
        0xFF2F6FD6, 0xFFCC6438, 0xFF2A82A8, 0xFFBC7E22, 0xFF5962C6, 0xFFB35793,
    )

    private data class Parsed(
        val name: String?,
        val accent: Long?,
        val pairs: List<Pair<String, String>>,
    )

    fun load(context: Context): List<MemoryBankPack> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val pairs = ArrayList<Pair<String, String>>()
                    val pa = o.optJSONArray("pairs")
                    if (pa != null) {
                        for (j in 0 until pa.length()) {
                            val p = pa.optJSONArray(j) ?: continue
                            val a = p.optString(0).trim()
                            val b = p.optString(1).trim()
                            if (a.isNotEmpty() && b.isNotEmpty()) pairs += a to b
                        }
                    }
                    if (pairs.isEmpty()) continue
                    add(
                        MemoryBankPack(
                            id = id,
                            name = o.optString("name").ifBlank { "题库" },
                            pairs = pairs,
                            accentArgb = o.optLong("accent", ACCENTS[0]),
                            sourceUrl = o.optString("url").ifBlank { null },
                            updatedAt = o.optLong("updatedAt", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, packs: List<MemoryBankPack>) {
        val arr = JSONArray()
        packs.forEach { p ->
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("accent", p.accentArgb)
            o.put("updatedAt", p.updatedAt)
            p.sourceUrl?.let { o.put("url", it) }
            val pa = JSONArray()
            p.pairs.forEach { (a, b) -> pa.put(JSONArray().put(a).put(b)) }
            o.put("pairs", pa)
            arr.put(o)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun merge(existing: List<MemoryBankPack>, pack: MemoryBankPack): List<MemoryBankPack> =
        if (existing.any { it.id == pack.id }) existing.map { if (it.id == pack.id) pack else it } else existing + pack

    fun fromLocal(existing: List<MemoryBankPack>, fileName: String?, raw: String): MemoryBankPack {
        val parsed = parse(raw)
        val name = (parsed.name ?: cleanFileName(fileName) ?: "本地题库").take(24)
        return MemoryBankPack(
            id = "mem_local_${UUID.randomUUID().toString().take(8)}",
            name = name,
            pairs = parsed.pairs,
            accentArgb = parsed.accent ?: nextAccent(existing),
            sourceUrl = null,
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun fromPasted(existing: List<MemoryBankPack>, name: String?, frontText: String, backText: String): MemoryBankPack {
        val fronts = frontText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val backs = backText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (fronts.isEmpty() && backs.isEmpty()) throw IllegalArgumentException("请粘贴正面和背面两列内容")
        if (fronts.size != backs.size) {
            throw IllegalArgumentException("正面 ${fronts.size} 行，背面 ${backs.size} 行，行数需要一一对应")
        }
        if (fronts.size < MIN_PAIRS) throw IllegalArgumentException("至少需要 $MIN_PAIRS 组配对（当前 ${fronts.size} 组）")
        if (fronts.size > MAX_PAIRS) throw IllegalArgumentException("题目太多（最多 $MAX_PAIRS 组）")
        val pairs = ArrayList<Pair<String, String>>(fronts.size)
        for (i in fronts.indices) addPair(pairs, fronts[i], backs[i], i + 1)
        val packName = name?.trim()?.ifBlank { null } ?: "我的题库"
        return MemoryBankPack(
            id = "mem_local_${UUID.randomUUID().toString().take(8)}",
            name = packName.take(24),
            pairs = pairs,
            accentArgb = nextAccent(existing),
            sourceUrl = null,
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun fromOnline(existing: List<MemoryBankPack>, url: String, raw: String): MemoryBankPack {
        val cleanUrl = url.trim()
        val parsed = parse(raw)
        val old = existing.firstOrNull { it.sourceUrl == cleanUrl }
        val host = runCatching { URL(cleanUrl).host.removePrefix("www.") }.getOrDefault("在线题库")
        val name = (parsed.name ?: old?.name ?: host.ifBlank { "在线题库" }).take(24)
        return MemoryBankPack(
            id = old?.id ?: "mem_web_${Integer.toHexString(cleanUrl.hashCode())}",
            name = name,
            pairs = parsed.pairs,
            accentArgb = parsed.accent ?: old?.accentArgb ?: nextAccent(existing),
            sourceUrl = cleanUrl,
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun fetch(urlText: String): String {
        val cleanUrl = urlText.trim()
        val url = try {
            URL(cleanUrl)
        } catch (_: Exception) {
            throw IllegalArgumentException("链接格式不正确")
        }
        val scheme = url.protocol.lowercase()
        if (scheme != "http" && scheme != "https") throw IllegalArgumentException("只支持 http:// 或 https:// 链接")
        val conn = (url.openConnection() as? HttpURLConnection) ?: throw IOException("不支持的链接")
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "XiaouMemoryBank/1.0")
        conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("服务器返回 HTTP $code")
            val text = conn.inputStream.reader(Charsets.UTF_8).use { readLimited(it) }
            return text.removePrefix("\uFEFF")
        } finally {
            conn.disconnect()
        }
    }

    fun readLimited(reader: Reader): String {
        val sb = StringBuilder()
        val buf = CharArray(4096)
        var total = 0
        while (true) {
            val n = reader.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_CHARS) throw IllegalArgumentException("题库文件过大（最多 256KB）")
            sb.append(buf, 0, n)
        }
        return sb.toString().removePrefix("\uFEFF")
    }

    private fun parse(raw: String): Parsed {
        val text = raw.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) throw IllegalArgumentException("题库文件是空的")
        val parsed = if (text.startsWith("{") || text.startsWith("[")) parseJson(text) else parseText(text)
        if (parsed.pairs.size < MIN_PAIRS) {
            throw IllegalArgumentException("至少需要 $MIN_PAIRS 组配对（当前 ${parsed.pairs.size} 组）")
        }
        return parsed
    }

    private fun parseJson(text: String): Parsed {
        return if (text.startsWith("{")) {
            val obj = try { JSONObject(text) } catch (_: Exception) { throw IllegalArgumentException("JSON 格式错误") }
            val name = obj.optString("name").trim().ifBlank { null }
            val accent = parseAccent(obj.optString("accent"))
            val arr = obj.optJSONArray("pairs") ?: obj.optJSONArray("cards")
            if (arr != null) {
                Parsed(name, accent, readJsonPairs(arr))
            } else {
                val fronts = firstArray(obj, "front", "fronts", "left", "terms", "a")
                val backs = firstArray(obj, "back", "backs", "right", "names", "b")
                if (fronts != null && backs != null) {
                    if (fronts.length() != backs.length()) {
                        throw IllegalArgumentException("正面 ${fronts.length()} 项，背面 ${backs.length()} 项，数量需要一一对应")
                    }
                    val pairs = ArrayList<Pair<String, String>>(fronts.length())
                    for (i in 0 until fronts.length()) {
                        addPair(pairs, fronts.optString(i), backs.optString(i), i + 1)
                    }
                    Parsed(name, accent, pairs)
                } else {
                    throw IllegalArgumentException("JSON 需要 pairs 数组，或 front 与 back 两个数组")
                }
            }
        } else {
            val arr = try { JSONArray(text) } catch (_: Exception) { throw IllegalArgumentException("JSON 格式错误") }
            Parsed(null, null, readJsonPairs(arr))
        }
    }

    private fun firstArray(obj: JSONObject, vararg keys: String): JSONArray? {
        for (k in keys) {
            val arr = obj.optJSONArray(k)
            if (arr != null) return arr
        }
        return null
    }

    private fun readJsonPairs(arr: JSONArray): List<Pair<String, String>> {
        if (arr.length() > MAX_PAIRS) throw IllegalArgumentException("题目太多（最多 $MAX_PAIRS 组）")
        val out = ArrayList<Pair<String, String>>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val a: String
            val b: String
            when (item) {
                is JSONArray -> {
                    if (item.length() < 2) throw IllegalArgumentException("第 ${i + 1} 组需要两个值")
                    a = item.optString(0)
                    b = item.optString(1)
                }
                is JSONObject -> {
                    a = firstString(item, "a", "front", "term", "left", "question", "q")
                    b = firstString(item, "b", "back", "definition", "desc", "right", "answer")
                }
                is String -> {
                    val pair = splitLine(item, i + 1)
                    a = pair[0]
                    b = pair[1]
                }
                else -> throw IllegalArgumentException("第 ${i + 1} 组格式不对")
            }
            addPair(out, a, b, i + 1)
        }
        return out
    }

    private fun firstString(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) return obj.optString(k)
        }
        throw IllegalArgumentException("JSON 配对象缺少字段（需要 a/b 或 front/back）")
    }

    private fun parseText(text: String): Parsed {
        var name: String? = null
        val out = ArrayList<Pair<String, String>>()
        text.lineSequence().forEachIndexed { idx, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEachIndexed
            if (line.startsWith("#") || line.startsWith("//")) {
                if (name == null) {
                    val m = Regex("^#\\s*(?:name|名称|标题)\\s*[:：=]\\s*(.+)$", RegexOption.IGNORE_CASE).find(line)
                    if (m != null) name = m.groupValues[1].trim().ifBlank { null }
                }
                return@forEachIndexed
            }
            if (out.size >= MAX_PAIRS) throw IllegalArgumentException("题目太多（最多 $MAX_PAIRS 组）")
            val pair = splitLine(line, idx + 1)
            if (pair.size > 2) throw IllegalArgumentException("第 ${idx + 1} 行只能有两列（用 正面|背面）")
            addPair(out, pair[0], pair[1], idx + 1)
        }
        return Parsed(name, null, out)
    }

    private fun splitLine(line: String, lineNo: Int): List<String> {
        val sep = when {
            line.contains('|') -> '|'
            line.contains('｜') -> '｜'
            line.contains('\t') -> '\t'
            line.contains(',') -> ','
            else -> throw IllegalArgumentException("第 $lineNo 行缺少分隔符（每行写成 正面|背面）")
        }
        return if (sep == ',') splitCsv(line, lineNo) else line.split(sep, limit = 2)
    }

    private fun splitCsv(line: String, lineNo: Int): List<String> {
        val fields = ArrayList<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    cur.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        fields += cur.toString()
                        cur.clear()
                    }
                    else -> cur.append(ch)
                }
            }
            i++
        }
        if (inQuotes) throw IllegalArgumentException("第 $lineNo 行引号未闭合")
        fields += cur.toString()
        return fields
    }

    private fun addPair(out: MutableList<Pair<String, String>>, rawA: String, rawB: String, index: Int) {
        val a = rawA.trim()
        val b = rawB.trim()
        if (a.isEmpty() || b.isEmpty()) throw IllegalArgumentException("第 $index 组有一面是空的")
        if (a.length > MAX_FACE_CHARS || b.length > MAX_FACE_CHARS) {
            throw IllegalArgumentException("第 $index 组单面最多 $MAX_FACE_CHARS 字")
        }
        out += a to b
    }

    private fun parseAccent(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val hex = s.removePrefix("#").removePrefix("0x").removePrefix("0X")
        val full = when (hex.length) {
            6 -> "FF$hex"
            8 -> hex
            else -> return null
        }
        return full.toLongOrNull(16)
    }

    private fun cleanFileName(fileName: String?): String? {
        val n = fileName?.substringAfterLast('/')?.substringAfterLast('\\')?.substringBeforeLast('.')?.trim()
        return n?.takeIf { it.isNotBlank() }
    }

    private fun nextAccent(existing: List<MemoryBankPack>): Long = ACCENTS[existing.size % ACCENTS.size]
}
