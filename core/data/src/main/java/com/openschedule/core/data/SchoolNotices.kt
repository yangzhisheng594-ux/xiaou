package com.openschedule.core.data

import org.jsoup.Jsoup
import java.net.URI
import java.time.LocalDate

internal const val SCHOOL = "https://www.hzau.edu.cn/"

fun verifiedNoticeUrl(value: String): Boolean = runCatching {
    val url = URI(value)
    val host = url.host?.lowercase() ?: return false
    url.scheme == "https" && url.userInfo == null && url.port in listOf(-1, 443) &&
        (host == "hzau.edu.cn" || host.endsWith(".hzau.edu.cn")) && url.path.length > 1
}.getOrDefault(false)

private val sectionTitle = Regex("通知公告|通知与公告|学校公告|公示公告|校内通知|公告通知")
private val fullDate = Regex("""(20[0-9]{2})[-./年]([0-9]{1,2})[-./月]([0-9]{1,2})日?""")

internal fun schoolNotices(html: String): List<Announcement> {
    val document = Jsoup.parse(html, SCHOOL)
    val sections = document.select("[class*=notice], [id*=notice], [class*=tzgg], [id*=tzgg]").toMutableSet()
    document.getElementsMatchingOwnText(sectionTitle.toPattern()).forEach { heading ->
        heading.parents().take(3).firstOrNull { it.tagName() !in listOf("html", "body") && it.select("li a[href]").isNotEmpty() }?.let(sections::add)
    }
    return sections.asSequence().flatMap { it.select("li,article").asSequence() }.mapNotNull { row ->
        val link = row.selectFirst("a[href]") ?: return@mapNotNull null
        val url = link.absUrl("href").substringBefore('#')
        if (!verifiedNoticeUrl(url)) return@mapNotNull null
        val title = link.attr("title").ifBlank { fullDate.replace(link.text(), "") }.trim()
        if (title.length !in 4..200 || sectionTitle.matches(title)) return@mapNotNull null
        val stamp = row.selectFirst("time[datetime]")?.attr("datetime").orEmpty() + " " + row.text()
        val parts = fullDate.find(stamp)?.groupValues ?: return@mapNotNull null
        val date = runCatching { LocalDate.of(parts[1].toInt(), parts[2].toInt(), parts[3].toInt()) }.getOrNull() ?: return@mapNotNull null
        Announcement("hzau:$url", title, "来源：华中农业大学官网 · $date\n请打开学校原文核对具体要求和截止时间。" , date.toString(), sourceUrl = url)
    }.distinctBy { it.id }.sortedByDescending { it.date }.take(30).toList()
}

/**
 * 校方公告页解析入口：页面里连公告区标题或公告容器都识别不到时返回 null，按“本次拉取失败”处理，保留旧缓存；
 * 能识别出公告区但确实没有条目时返回空列表，表示学校官网当前确实没有公告。
 */
internal fun schoolNoticeFeed(html: String): List<Announcement>? {
    val document = Jsoup.parse(html, SCHOOL)
    val recognizable = sectionTitle.containsMatchIn(html) ||
        document.select("[class*=notice], [id*=notice], [class*=tzgg], [id*=tzgg]").isNotEmpty()
    return if (recognizable) schoolNotices(html) else null
}

/**
 * 合并缓存与本次拉取结果：null 表示该来源本次拉取失败，沿用它的旧缓存；空列表表示来源明确返回空，清掉该来源的缓存。
 */
internal fun mergeFeeds(cached: List<Announcement>, campus: List<Announcement>?, local: List<Announcement>?) =
    ((campus ?: cached.filter { it.sourceUrl.isNotBlank() }) +
        (local ?: cached.filter { it.sourceUrl.isBlank() })).distinctBy { it.id }.sortedByDescending { it.date }
