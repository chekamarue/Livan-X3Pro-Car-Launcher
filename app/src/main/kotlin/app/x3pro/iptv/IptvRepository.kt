package app.x3pro.iptv

import android.content.Context
import app.x3pro.net.HttpGet
import app.x3pro.settings.AppSettings

object IptvRepository {
    private const val PREF_FAVORITES = "iptv_favorite_urls"
    private const val PREF_RECENTS = "iptv_recent_urls"
    private const val PREF_LAST_CHANNEL = "iptv_last_channel"
    private const val PREF_LAST_GROUP = "iptv_last_group"
    private const val MAX_RECENTS = 10
    @Volatile private var cacheUrl: String? = null
    @Volatile private var cache: List<IptvChannel>? = null
    @Volatile private var cacheEpgUrl: String = ""
    @Volatile private var epgCache: List<EpgProgramme>? = null
    @Volatile private var epgCacheUrl: String = ""
    @Volatile private var epgCacheAt: Long = 0

    fun channels(context: Context): List<IptvChannel> {
        if (StalkerClient.configured(context)) {
            val key = "stalker:${AppSettings.stalkerPortalUrl(context)}:${AppSettings.stalkerMac(context)}"
            cache?.takeIf { cacheUrl == key }?.let { return it }
            val parsed = StalkerClient.channels(context)
            cacheUrl = key
            cache = parsed
            cacheEpgUrl = ""
            return parsed
        }
        val url = AppSettings.iptvPlaylistUrl(context)
        if (url.isBlank()) return emptyList()
        cache?.takeIf { cacheUrl == url }?.let { return it }
        // shortcut: URL playlists only for MVP; add local document import if real use needs it.
        val parsed = M3uParser.parseResult(
            HttpGet.text(url, connectMs = 10_000, readMs = 20_000, maxBytes = 8 * 1024 * 1024, accept = null, followRedirects = true),
        )
        cacheUrl = url
        cache = parsed.channels
        cacheEpgUrl = parsed.epgUrl
        return parsed.channels
    }

    /** Resolves a Stalker channel to its one-time stream link; M3U channels play directly. */
    fun streamUrl(context: Context, channel: IptvChannel): String =
        if (channel.stalkerId.isNotBlank()) StalkerClient.createLink(context, channel) else channel.url

    /** Best-effort EPG fetch for the cached M3U playlist; empty for Stalker or when absent. */
    fun epg(context: Context): List<EpgProgramme> {
        val url = cacheEpgUrl
        if (url.isBlank()) return emptyList()
        // Key the cache by the URL so switching playlist source can't serve
        // one playlist's EPG against another's channels.
        val cached = epgCache?.takeIf { epgCacheUrl == url && System.currentTimeMillis() - epgCacheAt < EPG_TTL_MS }
        if (cached != null) return cached
        val parsed = runCatching {
            XmltvParser.parse(
                HttpGet.text(url, connectMs = 10_000, readMs = 30_000, maxBytes = 8 * 1024 * 1024, accept = null, followRedirects = true),
            )
        }.getOrDefault(emptyList())
        epgCache = parsed; epgCacheUrl = url; epgCacheAt = System.currentTimeMillis()
        return parsed
    }

    private const val EPG_TTL_MS = 30 * 60 * 1000L

    /** Custom M3U playback headers (User-Agent / Referer); empty map when unset. */
    fun playbackHeaders(context: Context): Map<String, String> {
        val headers = HashMap<String, String>()
        AppSettings.iptvUserAgent(context).takeIf { it.isNotBlank() }?.let { headers["User-Agent"] = it }
        AppSettings.iptvReferer(context).takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
        return headers
    }

    fun favoriteUrls(context: Context): Set<String> =
        prefs(context).getStringSet(PREF_FAVORITES, emptySet()).orEmpty()

    fun setFavorite(context: Context, url: String, favorite: Boolean) {
        val next = favoriteUrls(context).toMutableSet()
        if (favorite) next.add(url) else next.remove(url)
        prefs(context).edit().putStringSet(PREF_FAVORITES, next).apply()
    }

    fun recentUrls(context: Context): List<String> =
        prefs(context).getString(PREF_RECENTS, "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun recordPlayed(context: Context, channel: IptvChannel) {
        val next = (listOf(channel.url) + recentUrls(context).filter { it != channel.url }).take(MAX_RECENTS)
        prefs(context).edit()
            .putString(PREF_RECENTS, next.joinToString("\n"))
            .putString(PREF_LAST_CHANNEL, channel.url)
            .apply()
    }

    fun lastChannelUrl(context: Context): String = prefs(context).getString(PREF_LAST_CHANNEL, "").orEmpty()

    fun lastGroup(context: Context): String = prefs(context).getString(PREF_LAST_GROUP, "").orEmpty()

    fun saveLastGroup(context: Context, group: String) =
        prefs(context).edit().putString(PREF_LAST_GROUP, group).apply()

    fun clear() {
        cacheUrl = null
        cache = null
        cacheEpgUrl = ""
        epgCache = null; epgCacheUrl = ""; epgCacheAt = 0
        StalkerClient.clear()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("iptv", Context.MODE_PRIVATE)
}
