package app.x3pro.podcast

import android.content.Context
import app.x3pro.net.HttpGet
import app.x3pro.settings.AppSettings
import androidx.preference.PreferenceManager
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Discovery (Apple Podcasts Search API) + subscription storage. The car's
 * podcast screen and the phone-side language selector share this: the search
 * language/country comes from [AppSettings.podcastSearchLanguage], and the
 * chosen subscription ([select]) sets the feed the car player streams.
 */
object PodcastLibrary {
    private const val KEY_ITEMS = "podcast_library_items"
    private const val KEY_DISCOVERY_PREFIX = "podcast_discovery_"
    private const val DAY_MS = 24L * 60 * 60 * 1000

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

    /** Discovery for the car screen: cached per search language, never validates feeds (fast). */
    fun discover(context: Context): List<PodcastDirectoryItem> = cachedDiscover(context, "podcast")

    fun discover(context: Context, term: String): List<PodcastDirectoryItem> = cachedDiscover(context, term)

    private fun cachedDiscover(context: Context, term: String): List<PodcastDirectoryItem> {
        val p = prefs(context)
        val key = KEY_DISCOVERY_PREFIX + langTag(context) + ":" + term
        val now = System.currentTimeMillis()
        val cached = p.getString(key, null)
        if (cached != null && now - p.getLong("${key}_time", 0) < DAY_MS) return decodeItems(cached)
        return runCatching { fetchDiscover(context, term) }.onSuccess {
            pruneDiscovery(p, now)
            p.edit().putString(key, encodeItems(it)).putLong("${key}_time", now).apply()
        }.getOrElse { cached?.let(::decodeItems).orEmpty() }
    }

    /**
     * Apple Podcasts search, no feed validation. The car renders whatever comes
     * back and the subscription ([select]) keeps the chosen feed.
     */
    private fun fetchDiscover(context: Context, term: String): List<PodcastDirectoryItem> {
        val lang = PodcastSearchLanguages.find(AppSettings.podcastSearchLanguage(context))
        val encoded = URLEncoder.encode(term, "UTF-8")
        val json = HttpGet.text(
            "https://itunes.apple.com/search?term=$encoded&media=podcast&entity=podcast&country=${lang.country}&limit=50",
            connectMs = 8_000,
            readMs = 12_000,
            maxBytes = 512 * 1024,
            accept = "application/json",
            followRedirects = true,
        )
        return ItunesPodcastParser.parse(json)
    }

    // iTunes Search has no page token/offset for podcasts; repeat category refreshes are cached for 24h.
    /** Drop discovery entries older than 2 days, keeping at most 20 freshest. */
    private fun pruneDiscovery(p: android.content.SharedPreferences, now: Long) {
        val entries = p.all.filterKeys { it.startsWith(KEY_DISCOVERY_PREFIX) && !it.endsWith("_time") }.entries
        val stale = entries.filter { now - p.getLong("${it.key}_time", 0) > 2 * DAY_MS }
        val fresh = entries.filter { it !in stale }.sortedByDescending { p.getLong("${it.key}_time", 0) }
        val excess = fresh.drop(20)
        val remove = (stale + excess).map { it.key }.toSet()
        if (remove.isEmpty()) return
        val editor = p.edit()
        remove.forEach { editor.remove(it).remove("${it}_time") }
        editor.apply()
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    private fun langTag(context: Context): String = PodcastSearchLanguages.find(AppSettings.podcastSearchLanguage(context)).code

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
