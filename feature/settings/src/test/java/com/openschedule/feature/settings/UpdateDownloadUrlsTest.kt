package com.openschedule.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateDownloadUrlsTest {

    private val githubApk =
        "https://github.com/yangzhisheng594-ux/xiaou/releases/download/v0.1.0-alpha58/xiaou-0.1.0-alpha58.apk"
    private val ghProxy = "https://gh-proxy.com/$githubApk"
    private val ghProxyNet = "https://ghproxy.net/$githubApk"

    @Test
    fun githubReleaseGetsAutomaticAccelerators() {
        assertEquals(
            listOf(githubApk, ghProxy, ghProxyNet),
            buildUpdateDownloadUrls(githubApk, emptyList()),
        )
    }

    @Test
    fun manifestOrderIsKeptAndDuplicatesAreDropped() {
        assertEquals(
            listOf(ghProxy, githubApk, ghProxyNet),
            buildUpdateDownloadUrls(ghProxy, listOf(githubApk, ghProxy)),
        )
    }

    @Test
    fun nonGithubMirrorsAndInvalidUrlsAreHandled() {
        val other = "https://mirror.example.com/xiaou.apk"
        assertEquals(
            listOf(ghProxy, other),
            buildUpdateDownloadUrls(ghProxy, listOf("http://insecure", other, "  ")),
        )
    }

    @Test
    fun blankManifestHasNoDownloadUrls() {
        assertTrue(buildUpdateDownloadUrls("", emptyList()).isEmpty())
    }
}
