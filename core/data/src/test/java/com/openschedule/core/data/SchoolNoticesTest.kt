package com.openschedule.core.data

import org.junit.Assert.*
import org.junit.Test

class SchoolNoticesTest {
    @Test fun officialLinksAndDatesOnly() {
        val html = """<div><h3>通知公告</h3><ul>
            <li><a href="/info/1.htm" title="选课时间安排">选课</a>2026-9-1</li>
            <li><a href="/info/1.htm">选课时间安排</a>2026-9-1</li>
            <li><a href="https://hzau.edu.cn.example.org/f">伪造通知</a>2026-9-2</li>
            <li><a href="/info/2.htm">错误日期</a>2026-02-30</li>
            <li><a href="/info/3.htm">日期缺失</a></li>
            </ul></div>"""
        val item = schoolNotices(html).single()
        assertEquals("2026-09-01", item.date)
        assertEquals("https://www.hzau.edu.cn/info/1.htm", item.sourceUrl)
        assertFalse(verifiedNoticeUrl("https://user@hzau.edu.cn/f"))
        assertFalse(verifiedNoticeUrl("http://hzau.edu.cn/f"))
        assertTrue(schoolNotices("403 Forbidden").isEmpty())
        // 无法识别的页面（403/反爬页/改版）按本次拉取失败处理，不能当成“学校官网没有公告”去清缓存。
        assertNull(schoolNoticeFeed("403 Forbidden"))
        assertNull(schoolNoticeFeed("<html><body><h1>请开启 JavaScript</h1></body></html>"))
        assertEquals(emptyList<Announcement>(), schoolNoticeFeed("<html><body><h3>通知公告</h3><ul></ul></body></html>"))
        assertEquals(1, schoolNoticeFeed(html)?.size)
    }

    @Test fun failedSourceKeepsItsOwnCache() {
        val local = Announcement("xiaou-1", "内置公告")
        val school = Announcement("hzau:1", "学校公告", sourceUrl = SCHOOL + "info/1.htm")
        val cache = listOf(school, local)
        // null = 本次拉取失败，保留该来源旧缓存。
        assertEquals(cache, mergeFeeds(cache, null, listOf(local)))
        assertEquals(cache, mergeFeeds(cache, listOf(school), null))
        assertEquals(cache, mergeFeeds(cache, null, null))
    }

    @Test fun successfulEmptySourceClearsOnlyItsOwnCache() {
        val local = Announcement("xiaou-1", "内置公告")
        val school = Announcement("hzau:1", "学校公告", sourceUrl = SCHOOL + "info/1.htm")
        val cache = listOf(school, local)
        // 空列表 = 来源明确返回空，只清掉该来源自己的旧缓存。
        assertEquals(listOf(local), mergeFeeds(cache, emptyList(), null))
        assertEquals(listOf(school), mergeFeeds(cache, null, emptyList()))
        assertEquals(emptyList<Announcement>(), mergeFeeds(cache, emptyList(), emptyList()))
    }
}
