package com.openschedule.app

import org.junit.Assert.*
import org.junit.Test

class MaterialCatalogTest {
    @Test fun onlySubjectAndFileNameAreSearchable() {
        val file = MaterialLink("高等数学", "Math 期末", "https://pan.baidu.com/s/example", "X123")
        check(file.matches("数学") && file.matches("math"))
        check(!file.matches("example") && !file.matches("X123"))
    }

    private val row = """{"subject":"英语","name":"听力","url":"https://pan.baidu.com/s/sample","code":"A2b3","date":"2026-12-12"}"""

    @Test fun dedupesAndCopiesLinkAndCode() {
        val one = parseMaterials("\uFEFF[$row,$row]").single()
        assertEquals("https://pan.baidu.com/s/sample  提取码 A2b3", one.clipboard)
        assertTrue(parseMaterials("[]").isEmpty())
    }

    @Test fun rejectsEntireImportWhenOneRecordIsInvalid() {
        for (invalid in listOf("http://pan.baidu.com/s/a", "https://pan.baidu.com.example.org/s/a",
            "https://x@pan.baidu.com/s/a", "https://pan.baidu.com/", "file:///a")) {
            val bad = row.replace("https://pan.baidu.com/s/sample", invalid)
            assertTrue(runCatching { parseMaterials("[$row,$bad]") }.isFailure)
        }
        assertTrue(runCatching { parseMaterials("[$row]".replace("2026-12-12", "2026-02-31")) }.isFailure)
    }
}
