package app.x3pro.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class M3uParseResultTest {
    @Test fun capturesEpgUrlAndDedupesByUrl() {
        val result = M3uParser.parseResult(
            """
            #EXTM3U x-tvg-url="https://example.com/guide.xml"
            #EXTINF:-1 tvg-id="bbc.uk" group-title="News",BBC
            https://example.com/bbc.m3u8
            #EXTINF:-1 tvg-id="bbc.uk" group-title="News",BBC duplicate
            https://example.com/bbc.m3u8
            #EXTINF:-1 group-title="Sports",Sport
            https://example.com/sport.m3u8
            """.trimIndent(),
        )
        assertEquals("https://example.com/guide.xml", result.epgUrl)
        assertEquals(2, result.channels.size)
        assertEquals("BBC", result.channels[0].name)
    }

    @Test fun noEpgUrlWhenAbsent() {
        assertEquals("", M3uParser.parseResult("#EXTINF:-1,Only\nhttps://x.example/a.m3u8").epgUrl)
    }
}
