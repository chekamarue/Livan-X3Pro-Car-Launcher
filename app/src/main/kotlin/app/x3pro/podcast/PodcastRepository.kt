package app.x3pro.podcast

import android.content.Context
import app.x3pro.net.HttpGet
import app.x3pro.settings.AppSettings

/** Fetches + caches the single user-provided podcast feed (MVP: one feed). */
object PodcastRepository {
    @Volatile private var cacheUrl: String? = null
    @Volatile private var cache: PodcastFeed? = null

    fun feed(context: Context): PodcastFeed {
        val url = AppSettings.podcastFeedUrl(context)
        require(url.isNotBlank()) { "No podcast feed URL configured" }
        cache?.takeIf { cacheUrl == url }?.let { return it }
        val parsed = RssParser.parse(
            HttpGet.text(url, connectMs = 10_000, readMs = 20_000, maxBytes = 8 * 1024 * 1024,
                accept = "application/rss+xml, application/xml, text/xml", followRedirects = true),
        )
        cacheUrl = url
        cache = parsed
        return parsed
    }

    fun clear() {
        cacheUrl = null
        cache = null
    }
}
