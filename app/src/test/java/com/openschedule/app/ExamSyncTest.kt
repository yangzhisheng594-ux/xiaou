package com.openschedule.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ExamSyncTest {

    @Test
    fun examPayloadsKeepCurrentSemesterAndMapFields() {
        val arr = JSONArray()
            .put(
                JSONObject()
                    .put("kcmc", "组织胚胎学")
                    .put("ksmc", "期末考试")
                    .put("kssj", "2027-01-13(14:00-16:00)")
                    .put("cdmc", "三教A105")
                    .put("zwh", "27"),
            )
            .put(
                JSONObject()
                    .put("kcmc", "旧学期课程")
                    .put("ksmc", "期末考试")
                    .put("kssj", "2026-06-20(08:30-10:30)")
                    .put("cdmc", "一教"),
            )
            .put(
                JSONObject()
                    .put("kcmc", "无时间课程")
                    .put("kssm", "考试")
                    .put("kssj", ""),
            )
        val payloads = examPayloadsFromJson(arr.toString(), "2026-08-31")
        assertEquals(1, payloads.size)
        val p = payloads.single()
        assertEquals("【考试】组织胚胎学", p.getString("name"))
        assertEquals("期末考试", p.getString("teacher"))
        assertEquals("三教A105 座27", p.getString("location"))
        assertEquals("2027-01-13", p.getString("date"))
        assertEquals("14:00", p.getString("startTime"))
        assertEquals("16:00", p.getString("endTime"))
        assertEquals("考试时间 2027-01-13(14:00-16:00)", p.getString("note"))
    }
}
