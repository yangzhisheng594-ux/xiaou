package com.openschedule.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

class ProactiveBubbleTest {

    @Test fun chatterPoolIsValidAndShort() {
        assertTrue(ChatterPool.lines.size >= 60)
        assertEquals(ChatterPool.lines.size, ChatterPool.lines.map { it.id }.distinct().size)
        assertEquals(ChatterPool.lines.size, ChatterPool.lines.map { it.text }.distinct().size)
        ChatterPool.lines.forEach { line ->
            assertTrue("${line.id} 超长", line.text.length <= ChatterPool.MAX_CHARS)
            assertTrue("${line.id} 空文案", line.text.isNotBlank())
        }
    }

    @Test fun chatterPickRespectsHourAndAvoidsRecentAndCurrent() {
        val late = LocalDateTime.of(2026, 12, 31, 2, 0)
        repeat(50) {
            val line = ChatterPool.pick(late, emptyList(), random = Random(it))!!
            assertTrue(line.hours?.contains(2) != false)
        }
        val pool = ChatterPool.lines.map { it.id }
        val recent = pool.take(12)
        repeat(50) {
            val line = ChatterPool.pick(LocalDateTime.of(2026, 6, 15, 12, 0), recent, random = Random(it))!!
            assertFalse(line.id in recent)
        }
        val current = ChatterPool.pick(late, emptyList(), random = Random(1))!!
        val next = ChatterPool.pick(late, emptyList(), currentLineId = current.id, random = Random(2))!!
        assertFalse(next.id == current.id)
    }

    @Test fun chatterSlotBoundariesMatchDzhz() {
        assertEquals(0, ProactiveRules.chatterSlot(0))
        assertEquals(0, ProactiveRules.chatterSlot(5))
        assertEquals(1, ProactiveRules.chatterSlot(6))
        assertEquals(1, ProactiveRules.chatterSlot(10))
        assertEquals(2, ProactiveRules.chatterSlot(11))
        assertEquals(2, ProactiveRules.chatterSlot(13))
        assertEquals(3, ProactiveRules.chatterSlot(14))
        assertEquals(3, ProactiveRules.chatterSlot(17))
        assertEquals(4, ProactiveRules.chatterSlot(18))
        assertEquals(4, ProactiveRules.chatterSlot(23))
        assertEquals("2026-12-31#0", ProactiveRules.slotKey(
            LocalDateTime.of(2026, 12, 31, 2, 0).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(),
            ZoneId.of("Asia/Shanghai"),
        ))
    }

    @Test fun dismissedChatterCooldownDoublesAndCaps() {
        assertEquals(10 * 60_000L, ProactiveRules.chatterCooldownMs(0))
        assertEquals(20 * 60_000L, ProactiveRules.chatterCooldownMs(1))
        assertEquals(40 * 60_000L, ProactiveRules.chatterCooldownMs(2))
        assertEquals(60 * 60_000L, ProactiveRules.chatterCooldownMs(3))
        assertEquals(60 * 60_000L, ProactiveRules.chatterCooldownMs(9))
    }

    @Test fun alertPriorityCooldownAndClockSkew() {
        val now = 10_000_000L
        assertTrue(ProactiveRules.canShowAlert(now, 0L, 0L))
        assertFalse(ProactiveRules.canShowAlert(now, 0L, now - 1_000L))
        assertFalse(ProactiveRules.canShowAlert(now, now - 5 * 60_000L, 0L))
        assertTrue(ProactiveRules.canShowAlert(now, now - 60 * 60_000L, now - 3 * 60_000L))
        // 时钟被拨到未来：未来时间戳当作没冒过
        assertTrue(ProactiveRules.canShowAlert(now, now + 60_000_000L, now + 60_000_000L))
    }

    @Test fun chatterCadenceNewSlotVsSameSlot() {
        val now = 100_000_000L
        // 新时段：离上一句满 3 分钟就能说，不受 10 分钟闲话冷却影响
        assertTrue(ProactiveRules.canShowChatter(now, lastAnyAt = now - 3 * 60_000L, lastChatterAt = now - 4 * 60_000L, newSlot = true, dismissed = 0))
        assertFalse(ProactiveRules.canShowChatter(now, lastAnyAt = now - 3 * 60_000L + 1, lastChatterAt = 0L, newSlot = true, dismissed = 0))
        // 同一时段：既要过 15 分钟全局冷却，也要过闲话冷却
        assertFalse(ProactiveRules.canShowChatter(now, lastAnyAt = now - 10 * 60_000L, lastChatterAt = now - 5 * 60_000L, newSlot = false, dismissed = 0))
        assertTrue(ProactiveRules.canShowChatter(now, lastAnyAt = now - 15 * 60_000L, lastChatterAt = now - 10 * 60_000L, newSlot = false, dismissed = 0))
        assertFalse(ProactiveRules.canShowChatter(now, lastAnyAt = now - 15 * 60_000L, lastChatterAt = now - 10 * 60_000L, newSlot = false, dismissed = 1))
        assertTrue(ProactiveRules.canShowChatter(now, lastAnyAt = now - 15 * 60_000L, lastChatterAt = now - 20 * 60_000L, newSlot = false, dismissed = 1))
    }

    @Test fun noticeTextShortensBureaucraticTitle() {
        assertEquals("通知：开展期末教学检查", ProactiveRules.shortNoticeText("关于 开展期末教学检查 的通知"))
        val long = ProactiveRules.shortNoticeText("关于做好二〇二七年春季学期本科生选课及补退选工作的通知")
        assertTrue(long.startsWith("通知："))
        assertTrue(long.length <= ProactiveMessage.MAX_CHARS)
        assertEquals(ProactiveMessage.MAX_CHARS, ProactiveRules.shortNoticeText("关于" + "很长的标题".repeat(20) + "的通知").length)
    }

    @Test fun bubblePlacesAboveBallOrFlipsBelowNearTop() {
        val above = placeProactiveBubble(
            bubbleWidth = 200, bubbleHeight = 50,
            ballLeft = 800, ballTop = 600, ballSize = 120,
            containerWidth = 1080, containerHeight = 1800,
            marginPx = 20, gapPx = 20,
        )
        assertEquals(760, above.x)
        assertEquals(530, above.y)

        // 球贴右边：气泡夹在右边距内
        val right = placeProactiveBubble(
            bubbleWidth = 200, bubbleHeight = 50,
            ballLeft = 1000, ballTop = 600, ballSize = 120,
            containerWidth = 1080, containerHeight = 1800,
            marginPx = 20, gapPx = 20,
        )
        assertEquals(860, right.x)
        assertEquals(530, right.y)

        // 球靠上：翻到球下方
        val below = placeProactiveBubble(
            bubbleWidth = 200, bubbleHeight = 50,
            ballLeft = 400, ballTop = 30, ballSize = 120,
            containerWidth = 1080, containerHeight = 1800,
            marginPx = 20, gapPx = 20,
        )
        assertEquals(170, below.y)
    }
}
