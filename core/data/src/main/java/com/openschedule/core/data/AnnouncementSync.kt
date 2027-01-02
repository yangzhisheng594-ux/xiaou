package com.openschedule.core.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 公告自动同步管线：官方公告源 → Source Adapter → 解析 → 去重 → 本地数据库 → 仓库 API → 通知中心。
 * 说明：项目未引入 Room/KSP 依赖（离线环境不新增），这里用系统自带 SQLiteOpenHelper 实现同构 DAO，
 * 上层只依赖 [NoticeDao] 接口，后续换 Room 只需替换实现，不影响 Adapter / 去重 / 通知中心。
 */

/** 公告分类：通知订阅按分类过滤。 */
enum class NoticeCategory(val label: String) {
    COURSE_SELECTION("选课教务"),
    EXAM("考试"),
    ACADEMIC("教学通知"),
    SCHOLARSHIP("奖助评优"),
    ACTIVITY("活动竞赛"),
    GENERAL("综合"),
}

internal fun classifyNotice(title: String, summary: String = ""): NoticeCategory {
    val t = "$title $summary"
    return when {
        Regex("选课|选教材|教材预订").containsMatchIn(t) -> NoticeCategory.COURSE_SELECTION
        Regex("考试|四六级|缓考|补考|监考|成绩").containsMatchIn(t) -> NoticeCategory.EXAM
        Regex("奖学金|助学金|评优|表彰|公示|困难生|资助").containsMatchIn(t) -> NoticeCategory.SCHOLARSHIP
        Regex("竞赛|大赛|创新创业|活动|讲座|报名").containsMatchIn(t) -> NoticeCategory.ACTIVITY
        Regex("教学|课程|培养方案|学籍|毕业|实习|调课|停课").containsMatchIn(t) -> NoticeCategory.ACADEMIC
        else -> NoticeCategory.GENERAL
    }
}

data class NoticeItem(
    val id: String,
    val sourceId: String,
    val sourceName: String,
    val title: String,
    val url: String,
    val summary: String,
    val publishedAt: String,
    val fetchedAt: Long,
    val fingerprint: String,
    val category: NoticeCategory = NoticeCategory.GENERAL,
    val read: Boolean = false,
    val notified: Boolean = true,
)

sealed interface NoticeFetchResult {
    data class Success(val items: List<NoticeItem>) : NoticeFetchResult
    data class Failure(val reason: String) : NoticeFetchResult
}

/** 公告源适配器：一个官方源一个实现，互不代替；失败必须显式返回 Failure，不能伪装成“没更新”。 */
interface NoticeSourceAdapter {
    val id: String
    val name: String
    suspend fun fetch(nowMs: Long): NoticeFetchResult
}

internal suspend fun noticeHttpGet(address: String): String? = withContext(Dispatchers.IO) {
    try {
        val conn = URL(address).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 5_000
            conn.readTimeout = 6_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) XiaoU")
            if (conn.responseCode != 200) return@withContext null
            val limit = 2_000_000
            conn.inputStream.bufferedReader().use { input ->
                val buf = CharArray(8192)
                val sb = StringBuilder()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (sb.length + n > limit) return@withContext null
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null
    }
}

internal fun noticeFingerprint(title: String, url: String, summary: String): String =
    MessageDigest.getInstance("SHA-256").digest("$title\n$url\n$summary".toByteArray())
        .joinToString("") { "%02x".format(it) }

internal fun canonicalNoticeUrl(raw: String): String =
    raw.trim().substringBefore('#').substringBefore('?').trimEnd('/').lowercase()

/** 学校官网通知公告源：复用现有 schoolNoticeFeed 解析器，解析失败返回 Failure。 */
class HzauSchoolNoticeAdapter(
    private val url: String = "https://www.hzau.edu.cn/",
) : NoticeSourceAdapter {
    override val id: String = "hzau-www"
    override val name: String = "学校官网"

    override suspend fun fetch(nowMs: Long): NoticeFetchResult {
        val html = noticeHttpGet(url) ?: return NoticeFetchResult.Failure("学校官网不可达（需校园网或 aTrust）")
        val parsed = schoolNoticeFeed(html) ?: return NoticeFetchResult.Failure("学校官网页面结构无法识别")
        val items = parsed.mapNotNull { a ->
            val link = a.sourceUrl.ifBlank { a.linkUrl }
            if (a.title.isBlank() || link.isBlank() || !verifiedNoticeUrl(link)) return@mapNotNull null
            val key = canonicalNoticeUrl(link)
            NoticeItem(
                id = "hzau:$key",
                sourceId = id,
                sourceName = name,
                title = a.title.trim(),
                url = link,
                summary = a.content.take(200),
                publishedAt = a.date,
                fetchedAt = nowMs,
                fingerprint = noticeFingerprint(a.title.trim(), key, a.content.take(200)),
                category = classifyNotice(a.title, a.content),
                notified = false,
            )
        }
        return NoticeFetchResult.Success(items)
    }
}

/** 小U 云端静态公告源（GitHub raw announcements.json）：仅作兜底补充，不算官方自动采集。 */
class CloudFeedNoticeAdapter(
    private val urls: List<String> = listOf(
        "https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/announcements.json",
        "https://gh-proxy.com/https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/announcements.json",
    ),
) : NoticeSourceAdapter {
    override val id: String = "xiaou-cloud"
    override val name: String = "小U公告"

    override suspend fun fetch(nowMs: Long): NoticeFetchResult {
        for (u in urls) {
            val body = noticeHttpGet(u) ?: continue
            val list = runCatching {
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                    .decodeFromString(CloudFeed.serializer(), body).announcements
            }.getOrNull() ?: continue
            val items = list.filter { it.id.isNotBlank() && it.title.isNotBlank() }.map { a ->
                NoticeItem(
                    id = a.id, sourceId = id, sourceName = name, title = a.title, url = a.linkUrl,
                    summary = a.content.take(200), publishedAt = a.date, fetchedAt = nowMs,
                    fingerprint = noticeFingerprint(a.title, a.linkUrl, a.content.take(200)),
                    category = classifyNotice(a.title, a.content), notified = false,
                )
            }
            return NoticeFetchResult.Success(items)
        }
        return NoticeFetchResult.Failure("公告订阅源全部线路失败")
    }

    @kotlinx.serialization.Serializable
    private data class CloudFeed(val announcements: List<CloudAnnouncement> = emptyList())
    @kotlinx.serialization.Serializable
    private data class CloudAnnouncement(
        val id: String = "", val title: String = "", val content: String = "", val date: String = "",
        val linkUrl: String = "",
    )
}

/** 本科生院（教务处）通知公告网页采集：官方列表页无 RSS 时按固定频率抓取，只取 /info/ 详情链接。 */
class BksyNoticeAdapter(
    private val listUrl: String = "https://bksy.hzau.edu.cn/jgsz/tzgg/11.htm",
) : NoticeSourceAdapter {
    override val id: String = "hzau-bksy"
    override val name: String = "本科生院（教务处）"

    override suspend fun fetch(nowMs: Long): NoticeFetchResult {
        val html = noticeHttpGet(listUrl) ?: return NoticeFetchResult.Failure("本科生院公告页不可达")
        val base = runCatching { java.net.URI(listUrl) }.getOrNull() ?: return NoticeFetchResult.Failure("公告源地址非法")
        val items = runCatching {
            val doc = org.jsoup.Jsoup.parse(html, listUrl)
            val out = LinkedHashMap<String, NoticeItem>()
            for (a in doc.select("a[href]")) {
                val href = a.absUrl("href").ifBlank { a.attr("href") }
                if (!href.contains("/info/") || !href.contains("hzau.edu.cn")) continue
                val title = a.text().trim().ifBlank { a.attr("title").trim() }
                if (title.length < 4) continue
                val key = canonicalNoticeUrl(href)
                if (key in out) continue
                // 发布时间取链接同一行/父节点里的日期文本（yyyy-MM-dd 或 yyyy/MM/dd），没有就留空不编造。
                val rowText = (a.parent()?.text().orEmpty() + " " + (a.parent()?.parent()?.text().orEmpty())).take(400)
                val date = Regex("(20\\d{2})[-/](\\d{1,2})[-/](\\d{1,2})").find(rowText)?.value.orEmpty()
                out[key] = NoticeItem(
                    id = "bksy:$key", sourceId = id, sourceName = name, title = title, url = href,
                    summary = "", publishedAt = date, fetchedAt = nowMs,
                    fingerprint = noticeFingerprint(title, key, date),
                    category = classifyNotice(title), notified = false,
                )
                if (out.size >= MAX_ITEMS) break
            }
            out.values.toList()
        }.getOrElse { return NoticeFetchResult.Failure("本科生院公告页解析失败") }
        if (items.isEmpty()) return NoticeFetchResult.Failure("本科生院公告页未识别到通知（页面结构可能变化）")
        return NoticeFetchResult.Success(items)
    }

    private companion object { const val MAX_ITEMS = 30 }
}

/** 公告订阅设置：按分类订阅，默认全订；存普通 SharedPreferences（非敏感数据）。 */
class NoticeSubscriptionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("xiaou_notice_subs", Context.MODE_PRIVATE)

    fun subscribed(): Set<NoticeCategory> {
        val raw = prefs.getStringSet(KEY, null) ?: return NoticeCategory.entries.toSet()
        return raw.mapNotNull { runCatching { NoticeCategory.valueOf(it) }.getOrNull() }.toSet()
    }

    fun isSubscribed(category: NoticeCategory): Boolean = category in subscribed()

    fun setSubscribed(categories: Set<NoticeCategory>) {
        prefs.edit().putStringSet(KEY, categories.map { it.name }.toSet()).apply()
    }

    fun toggle(category: NoticeCategory): Set<NoticeCategory> {
        val cur = subscribed()
        val next = if (category in cur) cur - category else cur + category
        setSubscribed(next)
        return next
    }

    private companion object { const val KEY = "categories" }
}

data class NoticeMergeResult(val added: List<NoticeItem>, val updated: List<NoticeItem>, val unchanged: List<NoticeItem>)

/** 纯函数去重：同 id 已存在则按 fingerprint 判断变更，不存在则新增；空标题丢弃。 */
internal fun mergeNotices(existing: Map<String, NoticeItem>, incoming: List<NoticeItem>): NoticeMergeResult {
    val added = mutableListOf<NoticeItem>()
    val updated = mutableListOf<NoticeItem>()
    val unchanged = mutableListOf<NoticeItem>()
    val seen = HashSet<String>()
    for (item in incoming) {
        if (item.title.isBlank() || !seen.add(item.id)) continue
        val old = existing[item.id]
        when {
            old == null -> added += item
            old.fingerprint != item.fingerprint -> updated += item.copy(read = old.read, notified = old.notified)
            else -> unchanged += item.copy(read = old.read, notified = old.notified)
        }
    }
    return NoticeMergeResult(added, updated, unchanged)
}

/** DAO 抽象：当前由 [SqliteNoticeDao] 实现，后续可替换为 Room。 */
interface NoticeDao {
    fun all(sourceId: String? = null): List<NoticeItem>
    fun upsert(items: List<NoticeItem>)
    fun markRead(id: String)
    fun markNotified(ids: Collection<String>)
    suspend fun pendingNotification(): List<NoticeItem>
}

class SqliteNoticeDao(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), NoticeDao {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE (" +
                "id TEXT PRIMARY KEY, source_id TEXT NOT NULL, source_name TEXT NOT NULL, title TEXT NOT NULL, " +
                "url TEXT NOT NULL, summary TEXT NOT NULL, published_at TEXT NOT NULL, fetched_at INTEGER NOT NULL, " +
                "fingerprint TEXT NOT NULL, category TEXT NOT NULL DEFAULT 'GENERAL', " +
                "read INTEGER NOT NULL DEFAULT 0, notified INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL("CREATE INDEX idx_notice_source ON $TABLE(source_id)")
        db.execSQL("CREATE INDEX idx_notice_fetched ON $TABLE(fetched_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE $TABLE ADD COLUMN category TEXT NOT NULL DEFAULT 'GENERAL'")
    }

    override fun all(sourceId: String?): List<NoticeItem> {
        val cursor = if (sourceId == null) {
            readableDatabase.query(TABLE, null, null, null, null, null, "fetched_at DESC, published_at DESC")
        } else {
            readableDatabase.query(TABLE, null, "source_id = ?", arrayOf(sourceId), null, null, "fetched_at DESC, published_at DESC")
        }
        return cursor.use { c -> buildList { while (c.moveToNext()) add(c.toItem()) } }
    }

    override fun upsert(items: List<NoticeItem>) {
        if (items.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEach { item ->
                db.insertWithOnConflict(TABLE, null, item.toValues(), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun markRead(id: String) {
        writableDatabase.execSQL("UPDATE $TABLE SET read = 1 WHERE id = ?", arrayOf(id))
    }

    override fun markNotified(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { db.execSQL("UPDATE $TABLE SET notified = 1 WHERE id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun pendingNotification(): List<NoticeItem> = withContext(Dispatchers.IO) {
        val c = readableDatabase.query(TABLE, null, "notified = 0", null, null, null, "fetched_at DESC")
        c.use { cur -> buildList { while (cur.moveToNext()) add(cur.toItem()) } }
    }

    private fun NoticeItem.toValues() = ContentValues().apply {
        put("id", id); put("source_id", sourceId); put("source_name", sourceName); put("title", title)
        put("url", url); put("summary", summary); put("published_at", publishedAt); put("fetched_at", fetchedAt)
        put("fingerprint", fingerprint); put("category", category.name)
        put("read", if (read) 1 else 0); put("notified", if (notified) 1 else 0)
    }

    private fun Cursor.toItem() = NoticeItem(
        id = getString(getColumnIndexOrThrow("id")),
        sourceId = getString(getColumnIndexOrThrow("source_id")),
        sourceName = getString(getColumnIndexOrThrow("source_name")),
        title = getString(getColumnIndexOrThrow("title")),
        url = getString(getColumnIndexOrThrow("url")),
        summary = getString(getColumnIndexOrThrow("summary")),
        publishedAt = getString(getColumnIndexOrThrow("published_at")),
        fetchedAt = getLong(getColumnIndexOrThrow("fetched_at")),
        fingerprint = getString(getColumnIndexOrThrow("fingerprint")),
        category = runCatching { NoticeCategory.valueOf(getString(getColumnIndexOrThrow("category"))) }.getOrDefault(NoticeCategory.GENERAL),
        read = getInt(getColumnIndexOrThrow("read")) != 0,
        notified = getInt(getColumnIndexOrThrow("notified")) != 0,
    )

    companion object {
        private const val DB_NAME = "xiaou_notices.db"
        private const val DB_VERSION = 2
        private const val TABLE = "notices"
    }
}

data class NoticeSourceStatus(val sourceId: String, val name: String, val ok: Boolean, val count: Int, val message: String)

data class NoticeSyncSummary(
    val finishedAt: Long,
    val added: Int,
    val updated: Int,
    val total: Int,
    val statuses: List<NoticeSourceStatus>,
)

/**
 * 仓库 API：拉取 → 合并去重 → 写库 → 刷新状态流，并给通知中心提供未通知队列。
 * 增量同步：每个源记录上次成功时间（SharedPreferences），未到间隔跳过，force=true 才强制全量；断网时直接读本地 SQLite 缓存。
 */
class AnnouncementSyncRepository(
    context: Context,
    private val adapters: List<NoticeSourceAdapter> = listOf(
        HzauSchoolNoticeAdapter(), BksyNoticeAdapter(), CloudFeedNoticeAdapter(),
    ),
    private val dao: NoticeDao = SqliteNoticeDao(context),
    private val subscriptionStore: NoticeSubscriptionStore = NoticeSubscriptionStore(context),
    private val minIntervalMs: Long = 30 * 60 * 1000L,
) {
    private val syncPrefs = context.applicationContext.getSharedPreferences("xiaou_notice_sync", Context.MODE_PRIVATE)
    private val _notices = MutableStateFlow(dao.all())
    val notices: StateFlow<List<NoticeItem>> = _notices.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _lastSummary = MutableStateFlow<NoticeSyncSummary?>(null)
    val lastSummary: StateFlow<NoticeSyncSummary?> = _lastSummary.asStateFlow()

    suspend fun sync(force: Boolean = true): NoticeSyncSummary = withContext(Dispatchers.IO) {
        if (!_syncing.compareAndSet(false, true)) {
            return@withContext _lastSummary.value ?: NoticeSyncSummary(System.currentTimeMillis(), 0, 0, _notices.value.size, emptyList())
        }
        try {
            val now = System.currentTimeMillis()
            val due = adapters.filter { force || now - syncPrefs.getLong("last_${it.id}", 0L) >= minIntervalMs }
            val results = due.map { adapter -> async { adapter to adapter.fetch(now) } }.awaitAll()
            val existing = _notices.value.associateBy { it.id }
            var added = 0
            var updated = 0
            val statuses = results.map { (adapter, result) ->
                when (result) {
                    is NoticeFetchResult.Success -> {
                        val merged = mergeNotices(existing, result.items)
                        added += merged.added.size
                        updated += merged.updated.size
                        if (merged.added.isNotEmpty() || merged.updated.isNotEmpty()) {
                            dao.upsert(merged.added + merged.updated)
                        }
                        syncPrefs.edit().putLong("last_${adapter.id}", now).apply()
                        NoticeSourceStatus(adapter.id, adapter.name, true, result.items.size, "成功 ${result.items.size} 条")
                    }
                    is NoticeFetchResult.Failure -> NoticeSourceStatus(adapter.id, adapter.name, false, 0, result.reason)
                }
            }
            val latest = dao.all()
            _notices.value = latest
            val summary = NoticeSyncSummary(now, added, updated, latest.size, statuses)
            _lastSummary.value = summary
            summary
        } finally {
            _syncing.value = false
        }
    }

    fun allNotices(sourceId: String? = null, category: NoticeCategory? = null): List<NoticeItem> {
        val list = if (sourceId == null) _notices.value else _notices.value.filter { it.sourceId == sourceId }
        return if (category == null) list else list.filter { it.category == category }
    }

    fun markRead(id: String) {
        dao.markRead(id)
        _notices.value = dao.all()
    }

    /** 通知中心取新公告：只取已订阅分类中尚未通知过的条目，并标记已通知避免重复提醒。 */
    suspend fun takePendingNotifications(): List<NoticeItem> {
        val pending = filterPendingForSubscribed(dao.pendingNotification(), subscriptionStore.subscribed())
        if (pending.isNotEmpty()) {
            dao.markNotified(pending.map { it.id })
            _notices.value = dao.all()
        }
        return pending
    }
}

/** 待通知队列只保留已订阅的分类（纯函数，便于单测）。 */
internal fun filterPendingForSubscribed(pending: List<NoticeItem>, subscribed: Set<NoticeCategory>): List<NoticeItem> =
    pending.filter { it.category in subscribed }
