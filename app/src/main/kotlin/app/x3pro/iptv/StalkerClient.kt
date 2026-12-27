package app.x3pro.iptv

import android.content.Context
import app.x3pro.net.HttpGet
import app.x3pro.settings.AppSettings
import java.net.URLEncoder

/** Minimal Stalker/MAG portal client: handshake -> token -> channel list -> create_link. Live TV only. */
object StalkerClient {
    private const val MAG_UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 " +
        "(KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 25041 Mobile Safari/533.3"
    private const val MAX_BYTES = 16 * 1024 * 1024

    @Volatile private var token: String? = null
    @Volatile private var tokenKey: String? = null

    fun configured(context: Context): Boolean =
        AppSettings.stalkerPortalUrl(context).isNotBlank() && AppSettings.stalkerMac(context).isNotBlank()

    fun channels(context: Context): List<IptvChannel> {
        val base = baseUrl(context)
        val mac = AppSettings.stalkerMac(context)
        val genres = runCatching { genreNames(base, mac) }.getOrDefault(emptyMap())
        val json = load(base, mac, "type=itv&action=get_all_channels")
        // `group` still holds the raw tv_genre_id here; map it to the genre title.
        return StalkerParser.parseChannels(json).map { c ->
            c.copy(group = genres[c.group].orEmpty().ifBlank { "Other" })
        }
    }

    /** Resolves a channel's one-time stream link. Call off the main thread. */
    fun createLink(context: Context, channel: IptvChannel): String {
        val base = baseUrl(context)
        val mac = AppSettings.stalkerMac(context)
        val cmd = channel.cmd.ifBlank { return channel.url }
        fun attempt(): String? {
            val json = runCatching {
                load(base, mac,
                    "type=itv&action=create_link&cmd=${URLEncoder.encode(cmd, Charsets.UTF_8.name())}" +
                        "&id=${channel.stalkerId}&series=0&forced_storage=0")
            }.getOrNull() ?: return null
            return StalkerParser.linkFromCreateLink(json)
                ?: StalkerParser.extractUrlFromCmd(StalkerParser.cmdFromCreateLink(json) ?: cmd)
        }
        return attempt() ?: run {
            // Token may have expired: drop it, re-handshake, retry once.
            clear()
            attempt() ?: error("Stalker portal returned no stream link")
        }
    }

    fun clear() { token = null; tokenKey = null }

    private fun baseUrl(context: Context): String {
        val raw = AppSettings.stalkerPortalUrl(context).trim().trimEnd('/')
        return when {
            raw.endsWith("/portal.php", ignoreCase = true) -> raw.substringBeforeLast("/portal.php")
            raw.endsWith("/stalker_portal", ignoreCase = true) -> raw
            else -> raw
        }
    }

    private fun load(base: String, mac: String, query: String): String {
        fun attempt(): String = HttpGet.text(
            "$base/stalker_portal/server/load.php?$query&token=${handshake(base, mac)}&JsHttpRequest=1-xml",
            connectMs = 10_000, readMs = 30_000, maxBytes = MAX_BYTES,
            accept = "application/json", followRedirects = true, headers = stalkerHeaders(mac),
        )
        return try {
            attempt()
        } catch (e: Exception) {
            clear() // token may be stale; one re-handshake retry
            attempt()
        }
    }

    private fun handshake(base: String, mac: String): String {
        val key = "$base|$mac"
        token?.takeIf { tokenKey == key }?.let { return it }
        val url = "$base/stalker_portal/server/load.php?type=stb&action=handshake&token=&" +
            "device_id=${URLEncoder.encode(mac, Charsets.UTF_8.name())}&device_type=stb&" +
            "device_no=1&mac=${URLEncoder.encode(mac, Charsets.UTF_8.name())}&" +
            "sn=${URLEncoder.encode(mac, Charsets.UTF_8.name())}&signature=signature&" +
            "stb_type=1&model=1&module=1&hw_version=1&software_version=1&" +
            "time_zone=UTC&JsHttpRequest=1-xml"
        val json = HttpGet.text(url, connectMs = 10_000, readMs = 20_000, maxBytes = 1 * 1024 * 1024,
            accept = "application/json", followRedirects = true, headers = stalkerHeaders(mac))
        val newToken = Regex(""""token"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: error("Stalker handshake failed")
        token = newToken; tokenKey = key
        return newToken
    }

    private fun genreNames(base: String, mac: String): Map<String, String> =
        StalkerParser.parseGenres(load(base, mac, "type=itv&action=get_genres"))

    private fun stalkerHeaders(mac: String) = mapOf(
        "User-Agent" to MAG_UA,
        "X-User-Agent" to "STB",
        "Cookie" to "mac=$mac",
    )
}

/** Regex-based Stalker JSON parsing (kept dependency-free and JVM-testable). */
object StalkerParser {
    fun parseChannels(json: String): List<IptvChannel> {
        val out = ArrayList<IptvChannel>()
        // Each channel object starts with "id"; slice between ids.
        val idRegex = Regex(""""id"\s*:\s*"?(\d+)"?""")
        val starts = idRegex.findAll(json).toList()
        for ((i, m) in starts.withIndex()) {
            val slice = json.substring(m.range.first, starts.getOrNull(i + 1)?.range?.first ?: json.length)
            val cmd = field(slice, "cmd") ?: continue
            val name = field(slice, "name").orEmpty()
            if (name.isBlank()) continue
            out.add(IptvChannel(
                name = name,
                url = "stalker://${m.groupValues[1]}",
                group = field(slice, "tv_genre_id").orEmpty().ifBlank { "Other" },
                logo = field(slice, "logo").orEmpty(),
                tvgId = field(slice, "xmltv_id").orEmpty(),
                stalkerId = m.groupValues[1],
                cmd = cmd,
            ))
        }
        return out.distinctBy { it.stalkerId }
    }

    fun parseGenres(json: String): Map<String, String> {
        val out = HashMap<String, String>()
        val idRegex = Regex(""""id"\s*:\s*"?(\d+)"?""")
        val starts = idRegex.findAll(json).toList()
        for ((i, m) in starts.withIndex()) {
            val slice = json.substring(m.range.first, starts.getOrNull(i + 1)?.range?.first ?: json.length)
            field(slice, "title")?.let { out[m.groupValues[1]] = it }
        }
        return out
    }

    fun linkFromCreateLink(json: String): String? =
        field(json, "link")?.takeIf { it.startsWith("http") }

    fun cmdFromCreateLink(json: String): String? = field(json, "cmd")

    fun extractUrlFromCmd(cmd: String): String? =
        Regex("""https?://[^\s"']+""").find(cmd)?.value?.trimEnd('"', '\'')

    private fun field(json: String, name: String): String? =
        Regex(""""$name"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(json)?.groupValues?.get(1)
            ?.replace("\\/", "/")?.replace("\\\"", "\"")?.trim()?.takeIf { it.isNotEmpty() }
}
