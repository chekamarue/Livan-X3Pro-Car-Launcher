package app.x3pro.podcast

import android.content.Context
import app.x3pro.settings.AppSettings

/** Fetches + caches podcast feeds. Playback still reads the active URL from settings. */
object PodcastRepository {
    @Volatile private var cacheUrl: String? = null
    @Volatile private var cacheTime: Long = 0
    @Volatile private var cache: PodcastFeed? = null

    fun feed(context: Context): PodcastFeed {
        val url = AppSettings.podcastFeedUrl(context)
        require(url.isNotBlank()) { "No podcast feed URL configured" }
        return feed(context, url)
    }

    fun feed(context: Context, url: String, maxAgeMs: Long = 6L * 60 * 60 * 1000): PodcastFeed {
        val now = System.currentTimeMillis()
        cache?.takeIf { cacheUrl == url && now - cacheTime < maxAgeMs }?.let { return it }
        val parsed = RssParser.parse(
            PodcastFeedCache.text(context, url, maxAgeMs),
        )
        cacheUrl = url
        cacheTime = now
        cache = parsed
        return parsed
    }

    fun clear() {
        cacheUrl = null
        cacheTime = 0
        cache = null
    }
}
