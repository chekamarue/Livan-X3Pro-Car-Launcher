package app.x3pro.podcast

import org.junit.Assert.assertEquals
import org.junit.Test

class PodcastDirectoryTest {
    @Test fun parsesItunesFeedUrls() {
        val items = ItunesPodcastParser.parse(
            """
            {"results":[{"trackName":"Affaires sensibles","artistName":"Radio France","feedUrl":"https://example.com/rss","artworkUrl100":"https://example.com/a.jpg","genres":["News","History"]}]}
            """.trimIndent(),
        )
        assertEquals(1, items.size)
        assertEquals("Affaires sensibles", items.single().title)
        assertEquals("https://example.com/rss", items.single().feedUrl)
        assertEquals(listOf("News", "History"), items.single().categories)
    }

    @Test fun frenchSearchLanguageMapsToFranceCountry() {
        assertEquals("FR", PodcastSearchLanguages.find("fr").country)
        assertEquals("US", PodcastSearchLanguages.find("en").country)
        assertEquals("SA", PodcastSearchLanguages.find("ar").country)
    }

    @Test fun unknownLanguageFallsBackToFrench() {
        assertEquals("fr", PodcastSearchLanguages.find("de").code)
        assertEquals("fr", PodcastSearchLanguages.find("").code)
    }
}
