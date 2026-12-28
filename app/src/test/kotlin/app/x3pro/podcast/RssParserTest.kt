package app.x3pro.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RssParserTest {
    @Test fun parsesChannelAndEpisodes() {
        val feed = RssParser.parse(
            """
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title>Test Show</title>
                <description>About the show</description>
                <image><url>https://example.com/cover.png</url></image>
                <language>fr-FR</language>
                <item>
                  <title>Episode One</title>
                  <description><![CDATA[First <b>episode</b>]]></description>
                  <pubDate>Mon, 01 Jan 2024 10:00:00 GMT</pubDate>
                  <itunes:duration>12:34</itunes:duration>
                  <enclosure url="https://example.com/ep1.mp3" type="audio/mpeg" length="123"/>
                </item>
                <item>
                  <title>No enclosure here</title>
                </item>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals("Test Show", feed.title)
        assertEquals("https://example.com/cover.png", feed.imageUrl)
        assertEquals("fr-FR", feed.language)
        assertEquals(1, feed.episodes.size)
        val ep = feed.episodes.single()
        assertEquals("Episode One", ep.title)
        assertEquals("First <b>episode</b>", ep.description)
        assertEquals("https://example.com/ep1.mp3", ep.audioUrl)
        assertEquals("12:34", ep.duration)
    }

    @Test fun throwsOnMalformedXml() {
        var threw = false
        try { RssParser.parse("<rss><channel>") } catch (e: Exception) { threw = true }
        assertTrue(threw)
    }
}
