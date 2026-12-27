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

internal fun mergeFeeds(cached: List<Announcement>, campus: List<Announcement>, local: List<Announcement>) =
    (campus.ifEmpty { cached.filter { it.sourceUrl.isNotBlank() } } +
        local.ifEmpty { cached.filter { it.sourceUrl.isBlank() } }).distinctBy { it.id }.sortedByDescending { it.date }
