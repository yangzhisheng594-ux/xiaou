package com.openschedule.app.newyear

import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.Synth
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewYearShareTest {

    @Test
    fun cleanNicknameStripsControlsAndLimitsLength() {
        assertEquals("小U同学", NewYearShare.cleanNickname("  小U\n同学  "))
        assertEquals("小U 同学", NewYearShare.cleanNickname("小U   同学"))
        assertEquals("", NewYearShare.cleanNickname(" \n\t "))
        val long = "一二三四五六七八九十一二三四五六七八九十"
        val cleaned = NewYearShare.cleanNickname(long)
        assertEquals(16, cleaned.codePointCount(0, cleaned.length))
    }

    @Test
    fun captionsCarryNicknameEventAndDownloadUrl() {
        val timetable = NewYearShare.captionForTimetableFlip("阿胜", courseCount = 8, examCount = 2)
        assertTrue(timetable.contains("阿胜"))
        assertTrue(timetable.contains("2027"))
        assertTrue(timetable.contains("8 门课"))
        assertTrue(timetable.contains("2 场考试"))
        assertTrue(timetable.contains(NewYearShare.DOWNLOAD_URL))

        val fireworks = NewYearShare.captionForFireworks("小U同学")
        assertTrue(fireworks.contains("小U同学"))
        assertTrue(fireworks.contains("烟花"))
        assertTrue(fireworks.contains(NewYearShare.DOWNLOAD_URL))

        val win = NewYearShare.captionForGame("阿胜", "2027 上岸战机", 1234, cleared = true)
        assertTrue(win.contains("阿胜"))
        assertTrue(win.contains("通关 2027"))
        assertTrue(win.contains("1234"))
        assertTrue(win.contains(NewYearShare.DOWNLOAD_URL))

        val fail = NewYearShare.captionForGame("阿胜", "2027 上岸战机", 88, cleared = false)
        assertTrue(fail.contains("88"))
        assertFalse(fail.contains("通关 2027"))
        assertTrue(fail.contains(NewYearShare.DOWNLOAD_URL))
    }

    @Test
    fun hitSoundIsShortAndAudible() {
        val samples = Synth.make(Sfx.HIT)
        assertTrue("samples=${samples.size}", samples.size in 9000..12000)
        val peak = samples.maxOf { abs(it) }
        assertTrue("peak=$peak", peak > 0.5f)
        assertTrue(samples.all { it.isFinite() })
    }
}
