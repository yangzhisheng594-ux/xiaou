package com.openschedule.app

import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class XiaouTimetableLayoutTest {
    private fun course(id: String, day: Int, start: Int, end: Int, weeks: Set<Int> = emptySet()) =
        Course(id, "课$id", day = day, startPeriod = start, endPeriod = end, weeks = weeks)

    @Test fun overlappingCoursesShareLaneInSeparateColumns() {
        val courses = listOf(course("a", 1, 1, 2), course("b", 1, 2, 3), course("c", 1, 3, 4))
        val blocks = layoutTimetableBlocks(courses, week = 3, day = 1)
        assertEquals(3, blocks.size)
        val byId = blocks.associateBy { it.course.id }
        // a(1-2) 与 b(2-3) 重叠分两列；c(3-4) 只和 b 重叠，可回到第一列，整体仍按两列排。
        assertEquals(0, byId.getValue("a").col)
        assertEquals(1, byId.getValue("b").col)
        assertEquals(0, byId.getValue("c").col)
        assertTrue(blocks.all { it.cols == 2 })
    }

    @Test fun nonOverlappingCoursesStayFullWidth() {
        val blocks = layoutTimetableBlocks(listOf(course("a", 2, 1, 2), course("b", 2, 3, 4)), week = 1, day = 2)
        assertTrue(blocks.all { it.col == 0 && it.cols == 1 })
    }

    @Test fun weekFilterAndOtherDaysExcluded() {
        val courses = listOf(course("a", 3, 1, 2, weeks = setOf(1, 2)), course("b", 4, 1, 2))
        assertTrue(layoutTimetableBlocks(courses, week = 3, day = 3).isEmpty())
        assertEquals(1, layoutTimetableBlocks(courses, week = 2, day = 3).size)
        assertTrue(layoutTimetableBlocks(courses, week = 1, day = 3).single().slot.day == 3)
        assertTrue(layoutTimetableBlocks(courses, week = 1, day = 1).isEmpty())
    }

    @Test fun multiSlotCourseAppearsOnEverySlotDay() {
        val c = Course("m", "多节课", day = 1, startPeriod = 1, endPeriod = 2,
            slots = listOf(CourseSlot(1, 1, 2), CourseSlot(5, 5, 6)))
        assertEquals(1, layoutTimetableBlocks(listOf(c), 1, 1).size)
        assertEquals(1, layoutTimetableBlocks(listOf(c), 1, 5).size)
    }

    @Test fun randomOverlapsNeverShareAColumnOnSamePeriods() {
        val rnd = Random(42)
        repeat(200) {
            val courses = (0 until rnd.nextInt(1, 7)).map { i ->
                val start = rnd.nextInt(1, 10)
                course("$i", day = 1, start = start, end = start + rnd.nextInt(0, 3))
            }
            val blocks = layoutTimetableBlocks(courses, week = 1, day = 1)
            for (a in blocks) for (b in blocks) {
                if (a === b) continue
                val overlap = a.slot.startPeriod <= b.slot.endPeriod && b.slot.startPeriod <= a.slot.endPeriod
                if (overlap) assertTrue("同格重叠课程不能落在同一列", a.col != b.col)
                assertTrue("列号必须在可视列内", a.col >= 0 && a.col < a.cols)
            }
        }
    }
}