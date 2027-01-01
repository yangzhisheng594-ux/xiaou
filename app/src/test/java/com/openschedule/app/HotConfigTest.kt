package com.openschedule.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HotConfigTest {

    private val row = """{"subject":"英语","name":"听力","url":"https://pan.baidu.com/s/sample","code":"A2b3","date":"2026-12-12"}"""

    @Test
    fun parsesMaterialsAndKeepsKnownHttpsLinks() {
        val raw = """{"version":2,"updatedAt":"2026-12-31","materials":[$row],"links":{"portal":"https://portal-paas.hzau.edu.cn/main.html","unknown":"https://a.example"}}"""
        val config = parseHotConfig(raw)
        assertEquals(2, config.version)
        assertEquals(1, config.materials?.size)
        assertEquals(1, config.links.size)
        assertTrue(config.links.get("portal")!!.startsWith("https://"))
    }

    @Test
    fun rejectsUnsafeLinksAndBadMaterials() {
        assertTrue(runCatching { parseHotConfig("""{"version":1,"links":{"portal":"http://insecure"}}""") }.isFailure)
        assertTrue(
            runCatching {
                parseHotConfig("""{"version":1,"materials":[{"subject":"x","name":"y","url":"http://pan.baidu.com/s/a"}]}""")
            }.isFailure,
        )
    }

    @Test
    fun emptyConfigIsValid() {
        val config = parseHotConfig("""{"version":0}""")
        assertEquals(0, config.version)
        assertEquals(null, config.materials)
        assertTrue(config.links.isEmpty())
    }
}
