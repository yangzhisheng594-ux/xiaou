package com.openschedule.core.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable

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

/**
 * 公告对外适配层：底层数据源已切换到 [AnnouncementSyncRepository]（多源采集 → 去重 → SQLite 缓存），
 * 这里把 [NoticeItem] 映射成老页面在用的 [Announcement]，通知中心/首页/设置页无需改数据模型。
 */
class AnnouncementStore(context: Context) {

    private val appContext = context.applicationContext
    private val repo = AnnouncementSyncRepository(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val announcements: StateFlow<List<Announcement>> = repo.notices
        .map { list -> list.map { it.toAnnouncement() } }
        .stateIn(scope, SharingStarted.Eagerly, repo.notices.value.map { it.toAnnouncement() })

    val readIds: StateFlow<Set<String>> = repo.notices
        .map { list -> list.filter { it.read }.map { it.id }.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, repo.notices.value.filter { it.read }.map { it.id }.toSet())

    val refreshing: StateFlow<Boolean> = repo.syncing

    private val subscriptions = NoticeSubscriptionStore(appContext)
    private val _subscribedCategories = MutableStateFlow(subscriptions.subscribed())
    /** 公告订阅分类（默认全订）；只决定哪些分类会发新公告系统提醒，通知中心列表仍显示全部。 */
    val subscribedCategories: StateFlow<Set<NoticeCategory>> = _subscribedCategories.asStateFlow()

    private val alertPrefs = appContext.getSharedPreferences("xiaou_notice_alerts", Context.MODE_PRIVATE)

    private val _pendingAlerts = MutableStateFlow<List<NoticeItem>>(emptyList())
    /** 本次同步新出现且属于已订阅分类的公告；App 层发完系统通知后调用 [consumePendingAlerts]。 */
    val pendingAlerts: StateFlow<List<NoticeItem>> = _pendingAlerts.asStateFlow()

    private val _campusStatus = MutableStateFlow("")
    val campusStatus: StateFlow<String> = _campusStatus.asStateFlow()

    fun toggleCategory(category: NoticeCategory): Set<NoticeCategory> {
        val next = subscriptions.toggle(category)
        _subscribedCategories.value = next
        return next
    }

    fun consumePendingAlerts() {
        _pendingAlerts.value = emptyList()
    }

    /** 拉取各公告源并合并去重；返回是否至少有一个源成功。 */
    suspend fun refresh(manual: Boolean = true): Boolean {
        val hadCache = repo.notices.value.isNotEmpty()
        val summary = repo.sync(force = manual)
        _campusStatus.value = summary.toStatusText()
        deliverAlerts(repo.takePendingNotifications(), hadCache)
        return summary.statuses.any { it.ok }
    }

    /**
     * 首次（或升级后首次）同步只建立基线：把旧公告全部标记已通知但不打扰；
     * 之后每轮同步取到已订阅分类的新公告时，才交给 App 层发系统通知。
     */
    private fun deliverAlerts(pending: List<NoticeItem>, hadCache: Boolean) {
        if (pending.isEmpty()) return
        if (!alertPrefs.getBoolean(KEY_ALERT_BASELINE, false)) {
            alertPrefs.edit().putBoolean(KEY_ALERT_BASELINE, true).apply()
            return
        }
        if (!hadCache) return
        _pendingAlerts.value = pending
    }

    fun markRead(id: String) = repo.markRead(id)

    fun markAllRead() {
        repo.notices.value.forEach { repo.markRead(it.id) }
    }

    private fun NoticeSyncSummary.toStatusText(): String {
        val oks = statuses.filter { it.ok }
        val fails = statuses.filter { !it.ok }
        return when {
            fails.isEmpty() && oks.isNotEmpty() -> "已同步 ${oks.size} 个源 · 共 $total 条"
            oks.isEmpty() -> fails.joinToString("；") { it.message }.ifEmpty { "公告源不可达" }
            else -> "部分源未更新：" + fails.joinToString("；") { it.message }
        }
    }

    private fun NoticeItem.toAnnouncement() = Announcement(
        id = id,
        title = title,
        content = summary,
        date = publishedAt,
        pinned = false,
        sourceUrl = url,
        category = category.label,
        linkLabel = "",
        linkUrl = url,
    )

    private companion object {
        const val KEY_ALERT_BASELINE = "baseline_done"
    }
}
