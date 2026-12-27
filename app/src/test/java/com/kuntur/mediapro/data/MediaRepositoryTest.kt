package com.kuntur.mediapro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaRepositoryTest {

    @Test
    fun allCatalogIdsAreUnique() {
        val items = MediaRepository.all()
        assertEquals(items.size, items.map { it.id }.toSet().size)
    }

    @Test
    fun allCatalogStreamsUseHttps() {
        assertTrue(MediaRepository.all().all { it.streamUrl.startsWith("https://") })
    }

    @Test
    fun categoryListsContainOnlyTheirOwnMediaTypes() {
        assertTrue(MediaRepository.radios.all { it.category.equals("Radio", ignoreCase = true) })
        assertTrue(MediaRepository.channels.all { it.category.equals("TV", ignoreCase = true) })
        assertTrue(MediaRepository.movies.all { it.category.equals("Película", ignoreCase = true) })
    }
    @Test
    fun parserKeepsPerStreamHttpHeadersAndRemovesInlineSuffixFromUrl() {
        val source = """
            #EXTM3U
            #EXTINF:-1 group-title="TV",Canal de prueba
            #EXTVLCOPT:http-user-agent=KunturTest/1.0
            https://example.com/live.m3u8|Referer=https://example.com/
        """.trimIndent()
        val item = M3uPlaylistParser.parse(source).single()
        assertEquals("https://example.com/live.m3u8", item.streamUrl)
        assertEquals("KunturTest/1.0", item.requestHeaders["User-Agent"])
        assertEquals("https://example.com/", item.requestHeaders["Referer"])
    }

    @Test
    fun parserRemovesDuplicateStreamUrls() {
        val source = """
            #EXTM3U
            #EXTINF:-1,Canal uno
            https://example.com/live.m3u8
            #EXTINF:-1,Canal repetido
            https://example.com/live.m3u8
        """.trimIndent()
        assertEquals(1, M3uPlaylistParser.parse(source).size)
    }

}
