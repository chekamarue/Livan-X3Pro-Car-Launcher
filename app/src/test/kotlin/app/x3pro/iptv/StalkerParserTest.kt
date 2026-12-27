package app.x3pro.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StalkerParserTest {
    @Test fun parsesChannelsAndGenres() {
        val channels = StalkerParser.parseChannels(
            """{"js":1,"data":[{"id":11,"name":"News One","cmd":"ffmpeg http://cdn.example.com/news.ts?token=abc","logo":"http:\/\/img.example.com\/news.png","tv_genre_id":"3","xmltv_id":"news.uk"},{"id":12,"name":"Sport","cmd":"http://cdn.example.com/sport.m3u8"}]}"""
        )
        assertEquals(2, channels.size)
        assertEquals("News One", channels[0].name)
        assertEquals("11", channels[0].stalkerId)
        assertEquals("http://img.example.com/news.png", channels[0].logo)
        assertEquals("3", channels[0].group)
        assertEquals("news.uk", channels[0].tvgId)
        assertEquals("http://cdn.example.com/sport.m3u8", StalkerParser.extractUrlFromCmd(channels[1].cmd))

        val genres = StalkerParser.parseGenres(
            """{"js":1,"data":[{"id":"3","title":"News"},{"id":4,"title":"Sports"}]}"""
        )
        assertEquals("News", genres["3"])
        assertEquals("Sports", genres["4"])
    }

    @Test fun dedupesChannelsByStalkerId() {
        val channels = StalkerParser.parseChannels(
            """{"data":[{"id":11,"name":"One","cmd":"http://a/1"},{"id":11,"name":"One dup","cmd":"http://a/2"},{"id":12,"name":"Two","cmd":"http://a/3"}]}"""
        )
        assertEquals(2, channels.size)
        assertEquals("One", channels[0].name)
    }

    @Test fun parsesCreateLink() {
        val json = """{"js":1,"cmd":"ffmpeg http://cdn.example.com/live.ts?token=x"}"""
        assertEquals("http://cdn.example.com/live.ts?token=x",
            StalkerParser.extractUrlFromCmd(StalkerParser.cmdFromCreateLink(json)!!))
        assertEquals("http://cdn.example.com/direct.ts",
            StalkerParser.linkFromCreateLink("""{"js":1,"link":"http://cdn.example.com/direct.ts"}"""))
        assertNull(StalkerParser.linkFromCreateLink("""{"js":0,"cmd":""}"""))
    }
}
