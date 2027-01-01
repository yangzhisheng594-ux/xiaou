package com.openschedule.core.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class Announcement(
    val id: String,
    val title: String,
    val content: String = "",
    val date: String = "",
    val pinned: Boolean = false,
    val sourceUrl: String = "",
    val category: String = "",
    val linkLabel: String = "",
    val linkUrl: String = "",
)

@Serializable
private data class AnnouncementFeed(
    val announcements: List<Announcement> = emptyList(),
)

class AnnouncementStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheFile = File(appContext.filesDir, CACHE_FILE)

    private val _announcements = MutableStateFlow(loadInitial())
    val announcements: StateFlow<List<Announcement>> = _announcements.asStateFlow()

    private val _readIds = MutableStateFlow(
        prefs.getStringSet(KEY_READ_IDS, emptySet()).orEmpty(),
    )
    val readIds: StateFlow<Set<String>> = _readIds.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _campusStatus = MutableStateFlow("")
    val campusStatus = _campusStatus.asStateFlow()

    suspend fun refresh(manual: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        if (!_refreshing.compareAndSet(false, true)) return@withContext false
        try {
            val now = System.currentTimeMillis()
            val checkSchool = manual || now - prefs.getLong("campusChecked", 0) !in 0L..3_600_000L
            val campus = if (checkSchool) {
                val notices = fetch(SCHOOL, ::schoolNoticeFeed)
                if (notices == null) {
                    _campusStatus.value = "校方公告未更新，已保留缓存。请连接校园网或 aTrust 后重试。"
                } else {
                    // 只在成功拿到响应后记录检查时间；失败后下一次刷新仍可自动重试。
                    prefs.edit().putLong("campusChecked", now).apply()
                    _campusStatus.value = if (notices.isEmpty()) "学校官网暂无公告。"
                        else "学校官网 · 已更新 ${notices.size} 条"
                }
                prefs.edit().putString("campusStatus", _campusStatus.value).apply()
                notices
            } else {
                _campusStatus.value = prefs.getString("campusStatus", "").orEmpty()
                null
            }
            val local = fetchAny(FEED_URLS, ::parseFeed)
                ?.filter { it.id.startsWith("xiaou-") && it.sourceUrl.isEmpty() }
            if (local == null) {
                OpsAlert.report(appContext, "announcement_feed", "公告订阅源全部线路失败")
            }
            if (campus == null && local == null) return@withContext false
            val next = mergeFeeds(_announcements.value, campus, local)
            _announcements.value = next
            runCatching { cacheFile.writeText(json.encodeToString(AnnouncementFeed.serializer(), AnnouncementFeed(next))) }
                .onFailure { AppLog.w("Announcement", "公告缓存写入失败") }
            true
        } finally { _refreshing.value = false }
    }

    /** 网络失败、非 200、超长、解析失败或页面结构无法识别时返回 null；成功拿到空列表时返回空列表，用于区分“源已清空”和“这次没拉到”。 */
    private fun fetch(address: String, parse: (String) -> List<Announcement>?): List<Announcement>? {
        return try {
            val connection = URL(address).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 5000
                connection.readTimeout = 6000
                if (connection.responseCode != 200) return null
                val limit = 2_000_000
                val body = connection.inputStream.bufferedReader().use { input ->
                    val buffer = CharArray(8192)
                    buildString {
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (length + count > limit) return null
                            append(buffer, 0, count)
                        }
                    }
                }
                parse(body)
            } finally { connection.disconnect() }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    private fun fetchAny(addresses: List<String>, parse: (String) -> List<Announcement>?): List<Announcement>? {
        for (address in addresses) {
            fetch(address, parse)?.let { return it }
        }
        return null
    }

    fun markRead(id: String) {
        if (id.isBlank() || id in _readIds.value) return
        val next = _readIds.value + id
        prefs.edit().putStringSet(KEY_READ_IDS, next).apply()
        _readIds.value = next
    }

    fun markAllRead() {
        val next = _announcements.value.map { it.id }.toSet()
        prefs.edit().putStringSet(KEY_READ_IDS, next).apply()
        _readIds.value = next
    }

    private fun loadInitial(): List<Announcement> {
        cached()?.let { return it }
        val bundled = runCatching {
            appContext.resources.openRawResource(R.raw.announcements)
                .bufferedReader()
                .use { it.readText() }
        }.getOrNull() ?: return emptyList()
        return runCatching { parseFeed(bundled) }.getOrDefault(emptyList())
    }

    private fun cached(): List<Announcement>? {
        if (!cacheFile.isFile) return null
        return runCatching { parseFeed(cacheFile.readText()) }.getOrNull()
    }

    private fun parseFeed(raw: String): List<Announcement> =
        json.decodeFromString(AnnouncementFeed.serializer(), raw)
            .announcements
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { it.id }
            .sortedByDescending { it.date }

    private companion object {
        const val PREFS_NAME = "openschedule_announcements"
        const val KEY_READ_IDS = "read_ids"
        const val CACHE_FILE = "announcements.json"
        // 读 main 分支的 announcements.json；旧分支/tag 地址已 404，坏链由静默失败上报兜底。
        val FEED_URLS = listOf(
            "https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/announcements.json",
            "https://gh-proxy.com/https://raw.githubusercontent.com/yangzhisheng594-ux/xiaou/main/announcements.json",
        )
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}
