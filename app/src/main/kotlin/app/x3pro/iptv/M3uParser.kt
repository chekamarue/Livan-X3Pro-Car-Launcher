package app.x3pro.iptv

/** A playable IPTV channel from a user-provided M3U playlist or Stalker portal. */
data class IptvChannel(
    val name: String,
    val url: String,
    val group: String,
    val logo: String,
    val tvgId: String,
    val stalkerId: String = "",
    val cmd: String = "",
)

/** Result of parsing an M3U document: channels plus the optional EPG URL. */
data class M3uParseResult(val channels: List<IptvChannel>, val epgUrl: String)

object M3uParser {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(text: String): List<IptvChannel> = parseResult(text).channels

    fun parseResult(text: String): M3uParseResult {
        val out = ArrayList<IptvChannel>()
        var pending: Pending? = null
        var epgUrl = ""
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) ->
                    epgUrl = attr.findAll(line)
                        .firstOrNull { it.groupValues[1].equals("x-tvg-url", ignoreCase = true) }
                        ?.groupValues?.get(2).orEmpty()
                line.startsWith("#EXTINF", ignoreCase = true) -> pending = parseExtinf(line)
                line.startsWith("#") || line.isBlank() -> Unit
                pending != null && line.contains("://") && !line.any(Char::isWhitespace) -> {
                    val p = pending!!
                    out.add(IptvChannel(p.name.ifBlank { line }, line, p.group, p.logo, p.tvgId))
                    pending = null
                }
                else -> pending = null
            }
        }
        return M3uParseResult(out.distinctBy { it.url }, epgUrl)
    }

    private fun parseExtinf(line: String): Pending {
        val attrs = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }
        var inQuotes = false
        var comma = -1
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) { comma = i; break }
            }
        }
        return Pending(
            name = if (comma >= 0) line.substring(comma + 1).trim() else attrs["tvg-name"].orEmpty(),
            group = attrs["group-title"].orEmpty().ifBlank { "Other" },
            logo = attrs["tvg-logo"].orEmpty(),
            tvgId = attrs["tvg-id"].orEmpty(),
        )
    }

    private data class Pending(val name: String, val group: String, val logo: String, val tvgId: String)
}
