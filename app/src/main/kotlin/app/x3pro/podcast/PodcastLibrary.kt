package app.x3pro.podcast

import android.content.Context
import androidx.preference.PreferenceManager
import app.x3pro.net.HttpGet
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

object PodcastLibrary {
    private const val KEY_ITEMS = "podcast_library_items"
    private const val KEY_DISCOVERY_PREFIX = "podcast_discovery_"
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val SIX_HOURS_MS = 6L * 60 * 60 * 1000

    private val defaults = emptyList<PodcastDirectoryItem>()

    fun saved(context: Context): List<PodcastDirectoryItem> {
        val json = prefs(context).getString(KEY_ITEMS, null) ?: return defaults
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return defaults
        val items = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toItem() }
        return (defaults + items).distinctBy { it.feedUrl.lowercase() }
    }

    fun add(context: Context, item: PodcastDirectoryItem) {
        val items = (saved(context) + item).distinctBy { it.feedUrl.lowercase() }
        prefs(context).edit().putString(KEY_ITEMS, JSONArray(items.drop(defaults.size).map { it.toJson() }).toString()).apply()
    }

    fun select(context: Context, item: PodcastDirectoryItem) {
        add(context, item)
        prefs(context).edit().putString("podcast_feed_url", item.feedUrl).apply()
        PodcastRepository.clear()
    }

    fun selectedUrl(context: Context): String = prefs(context).getString("podcast_feed_url", "").orEmpty()

    fun category(context: Context, category: PodcastCategory): List<PodcastDirectoryItem> = cachedDiscover(context, category.term)

    fun search(context: Context, term: String, limit: Int = 50): List<PodcastDirectoryItem> = discover(context, term, limit)

    fun popular(context: Context): List<PodcastDirectoryItem> = cachedDiscover(context, "podcast francais populaire")

    fun newShows(context: Context): List<PodcastDirectoryItem> = cachedDiscover(context, "nouveau podcast francais")

    fun latestEpisodes(context: Context): List<Episode> = saved(context).take(8).flatMap { item ->
        val feed = runCatching { refreshFeed(context, item.feedUrl) }.getOrNull() ?: return@flatMap emptyList()
        feed.episodes.take(3)
    }.take(20)

    private fun cachedDiscover(context: Context, term: String): List<PodcastDirectoryItem> {
        val p = prefs(context)
        val key = KEY_DISCOVERY_PREFIX + term
        val now = System.currentTimeMillis()
        val cached = p.getString(key, null)
        if (cached != null && now - p.getLong("${key}_time", 0) < DAY_MS) return decodeItems(cached)
        return runCatching { discover(context, term) }.onSuccess {
            p.edit().putString(key, encodeItems(it)).putLong("${key}_time", now).apply()
        }.getOrElse { cached?.let(::decodeItems).orEmpty() }
    }

    private fun discover(context: Context, term: String, limit: Int = 50): List<PodcastDirectoryItem> {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val json = HttpGet.text(
            "https://itunes.apple.com/search?term=$encoded&media=podcast&entity=podcast&country=fr&limit=$limit",
            connectMs = 8_000,
            readMs = 12_000,
            maxBytes = 512 * 1024,
            accept = "application/json",
            followRedirects = true,
        )
        return ItunesPodcastParser.parse(json).mapNotNull { item ->
            val feed = runCatching { refreshFeed(context, item.feedUrl, maxAgeMs = SIX_HOURS_MS) }.getOrNull() ?: return@mapNotNull null
            item.takeIf {
                feed.episodes.isNotEmpty() && FrenchPodcastLanguage.accept(feed.language, item.title, item.author, item.description, feed.title, feed.description)
            }
        }
    }

    private fun refreshFeed(context: Context, url: String, maxAgeMs: Long = SIX_HOURS_MS): PodcastFeed =
        RssParser.parse(PodcastFeedCache.text(context, url, maxAgeMs))

    // iTunes Search has no page token/offset for podcasts; repeat category refreshes are cached for 24h.
    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    private fun decodeItems(json: String): List<PodcastDirectoryItem> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toItem() }
    }.getOrDefault(emptyList())

    private fun encodeItems(items: List<PodcastDirectoryItem>) = JSONArray(items.map { it.toJson() }).toString()

    private fun JSONObject.toItem() = PodcastDirectoryItem(
        optString("title"), optString("author"), optString("description"), optString("feedUrl"), optString("artworkUrl"),
        optJSONArray("categories")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) } }.orEmpty(),
    ).takeIf { it.feedUrl.isNotBlank() && it.title.isNotBlank() }

    private fun PodcastDirectoryItem.toJson() = JSONObject()
        .put("title", title)
        .put("author", author)
        .put("description", description)
        .put("feedUrl", feedUrl)
        .put("artworkUrl", artworkUrl)
        .put("categories", JSONArray(categories))
}
