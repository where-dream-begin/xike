package com.tomato.clock.service.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateDownloaderTest {

    private fun info(url: String) = UpdateInfo(
        version = "0.4.51",
        notes = "",
        downloadUrl = url,
        releaseUrl = "https://github.com/where-dream-begin/xike/releases/tag/v0.4.51",
        endpoint = "direct"
    )

    @Test
    fun mirrorFirstTriesMirrorsThenDirect() {
        val base = "https://github.com/where-dream-begin/xike/releases/download/v0.4.51/xike-v0.4.51.apk"
        val urls = UpdateDownloader.candidateUrls(info(base), mirrorFirst = true)
        assertEquals(
            listOf("https://gh-proxy.com/$base", "https://ghfast.top/$base", base),
            urls
        )
    }

    @Test
    fun directFirstTriesDirectThenMirrors() {
        val base = "https://github.com/where-dream-begin/xike/releases/download/v0.4.51/xike-v0.4.51.apk"
        val urls = UpdateDownloader.candidateUrls(info(base), mirrorFirst = false)
        assertEquals(
            listOf(base, "https://gh-proxy.com/$base", "https://ghfast.top/$base"),
            urls
        )
    }

    @Test
    fun releasePageUrlIsNotDownloadable() {
        val urls = UpdateDownloader.candidateUrls(
            info("https://github.com/where-dream-begin/xike/releases/tag/v0.4.51"),
            mirrorFirst = true
        )
        assertEquals(emptyList<String>(), urls)
    }

    @Test
    fun progressFractionHandlesKnownAndUnknownSize() {
        assertNull(UpdateDownloader.Progress(100, -1).fraction)
        assertEquals(0.5f, UpdateDownloader.Progress(50, 100).fraction!!, 0.0001f)
        assertEquals(1f, UpdateDownloader.Progress(120, 100).fraction!!, 0.0001f)
    }
}
