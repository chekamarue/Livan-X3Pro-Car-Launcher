package app.x3pro.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class M3uParserTest {
    @Test fun parsesExtinfChannels() {
        val channels = M3uParser.parse("""
            #EXTM3U x-tvg-url="https://example.com/guide.xml"
            #EXTINF:-1 tvg-id="bbc.uk" tvg-logo="https://example.com/bbc.png" group-title="News",BBC News
            https://example.com/bbc.m3u8
            #EXTVLCOPT:http-user-agent=ignored-for-now
            #EXTINF:-1 group-title="Sports",Sport 1
            http://example.com/sport.ts
        """.trimIndent())

        assertEquals(2, channels.size)
        assertEquals("BBC News", channels[0].name)
        assertEquals("News", channels[0].group)
        assertEquals("https://example.com/bbc.png", channels[0].logo)
        assertEquals("bbc.uk", channels[0].tvgId)
        assertEquals("http://example.com/sport.ts", channels[1].url)
    }

    @Test fun ignoresCommasInsideQuotedAttributes() {
        val channels = M3uParser.parse("""
            #EXTINF:-1 group-title="News, World" tvg-name="A, B",BBC News
            https://example.com/bbc.m3u8
        """.trimIndent())

        assertEquals(1, channels.size)
        assertEquals("BBC News", channels[0].name)
        assertEquals("News, World", channels[0].group)
    }
}
