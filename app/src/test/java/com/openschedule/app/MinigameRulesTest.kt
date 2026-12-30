package com.openschedule.app

import com.openschedule.app.games.MinigameRules
import com.openschedule.app.games.packSingleHtmlGame
import com.openschedule.app.games.sha256Hex
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinigameRulesTest {
    private val goodJson = """
        {"id":"youyou.demo.tap","name":"点点星光","version":"1.0.0","author":"小U官方",
         "entry":"index.html","permissions":["sound","haptic","score"],"network":false}
    """.trimIndent()

    @Test
    fun parseAndValidateGoodManifest() {
        val m = MinigameRules.parseManifest(goodJson)
        assertNotNull(m)
        assertEquals("youyou.demo.tap", m!!.id)
        assertEquals("点点星光", m.name)
        assertEquals("index.html", m.entry)
        assertEquals(listOf("sound", "haptic", "score"), m.permissions)
        assertNull(MinigameRules.validateManifest(m))
    }

    @Test
    fun manifestDefaultsWhenOptionalFieldsMissing() {
        val m = MinigameRules.parseManifest("""{"id":"abc.demo","name":"演示","version":"0.1.0","author":"张三"}""")!!
        assertEquals("index.html", m.entry)
        assertFalse(m.network)
        assertTrue(m.permissions.isEmpty())
        assertNull(MinigameRules.validateManifest(m))
    }

    @Test
    fun manifestRejectsBadFields() {
        val base = MinigameRules.parseManifest(goodJson)!!
        assertEquals("bad_id", MinigameRules.validateManifest(base.copy(id = "A")) )
        assertEquals("bad_id", MinigameRules.validateManifest(base.copy(id = "../x")))
        assertEquals("bad_name", MinigameRules.validateManifest(base.copy(name = "  ")))
        assertEquals("bad_name", MinigameRules.validateManifest(base.copy(name = "一二三四五六七八九十一二三四五六七")))
        assertEquals("bad_version", MinigameRules.validateManifest(base.copy(version = "1.0")))
        assertEquals("bad_author", MinigameRules.validateManifest(base.copy(author = "")))
        assertEquals("bad_entry", MinigameRules.validateManifest(base.copy(entry = "../index.html")))
        assertEquals("bad_icon", MinigameRules.validateManifest(base.copy(icon = "https://x/y.png")))
        assertEquals("network_not_allowed", MinigameRules.validateManifest(base.copy(network = true)))
        assertEquals("bad_permissions", MinigameRules.validateManifest(base.copy(permissions = listOf("camera"))))
    }

    @Test
    fun parseManifestReturnsNullOnBrokenJson() {
        assertNull(MinigameRules.parseManifest("not json"))
    }

    @Test
    fun zipEntriesChecked() {
        assertNull(MinigameRules.validateZipEntries(listOf("index.html", "assets/app.js", "assets/")))
        assertEquals("empty_zip", MinigameRules.validateZipEntries(emptyList()))
        assertEquals("empty_zip", MinigameRules.validateZipEntries(listOf("assets/")))
        assertEquals("bad_zip_entry", MinigameRules.validateZipEntries(listOf("index.html", "../evil.js")))
        assertEquals("bad_zip_entry", MinigameRules.validateZipEntries(listOf("index.html", "/abs.js")))
        assertEquals("bad_zip_entry", MinigameRules.validateZipEntries(listOf("index.html", "a\\b.js")))
        assertEquals("bad_zip_entry", MinigameRules.validateZipEntries(listOf("index.html", "javascript:alert(1)")))
    }

    @Test
    fun tooManyFilesRejected() {
        val names = (0..MinigameRules.MAX_FILES).map { "f$it.js" }
        assertEquals("too_many_files", MinigameRules.validateZipEntries(names))
    }

    @Test
    fun sha256KnownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256Hex("abc".toByteArray()))
    }

    @Test
    fun humanErrorCoversEveryCode() {
        val codes = listOf(
            "bad_json", "bad_id", "bad_name", "bad_version", "bad_author", "bad_entry",
            "network_not_allowed", "bad_permissions", "bad_zip_entry", "empty_zip",
            "too_many_files", "missing_manifest", "missing_entry", "not_zip", "not_html",
            "empty", "zip_too_large", "unzipped_too_large",
        )
        for (c in codes) assertFalse(c, MinigameRules.humanError(c).startsWith("预检未通过"))
    }

    @Test
    fun packSingleHtmlGameProducesValidInstallableZip() {
        val html = "<!doctype html><html><body><canvas id='c'></canvas><script>1</script></body></html>"
        val (m, zip) = packSingleHtmlGame(html.toByteArray(), "  一个小游戏名字特别特别特别长长长  ", "")
        assertNull(MinigameRules.validateManifest(m))
        assertEquals("一个小游戏名字特别特别特别长长长", m.name)
        assertEquals("匿名玩家", m.author)
        assertEquals("index.html", m.entry)
        assertFalse(m.network)

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(zip)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entries[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                e = zis.nextEntry
            }
        }
        assertEquals(setOf("manifest.json", "index.html"), entries.keys)
        assertEquals(html, entries["index.html"])
        assertEquals(m, MinigameRules.parseManifest(entries.getValue("manifest.json")))
    }
}