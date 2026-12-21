package app.x3pro.settings

import android.content.Context
import org.json.JSONObject

/**
 * Known-quirks database for head units the app has seen (Phase 0.5 of
 * docs/FEATURE_ROADMAP.md): a bundled JSON asset keyed by identity substring,
 * each entry with the quirks observed on that unit and suggested settings
 * values. Lookup is **suggest-only**: it never touches live settings -- the
 * settings screen shows a suggestion chip and a dialog the user must accept.
 * Nothing here reads the network; new entries are added by shipping a new
 * asset (community reports feed the seed, "Report my car" pre-fills a
 * diagnostics bundle the user can share).
 */
object CarCompat {

    /** One known unit: matched by identity substring, carries quirks + suggested setting values. */
    data class Entry(
        val id: String,
        val match: String,
        val quirks: List<String>,
        val suggestions: Map<String, String>,
    )

    /** Parses the asset JSON; empty when the asset is missing or malformed. */
    internal fun parse(json: String?): List<Entry> {
        val raw = json ?: return emptyList()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        return root.keys().asSequence().mapNotNull { id ->
            val o = root.optJSONObject(id) ?: return@mapNotNull null
            val match = o.optString("match").trim()
            if (match.isEmpty()) return@mapNotNull null
            val quirks = o.optJSONArray("quirks")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).ifBlank { null } }
            } ?: emptyList()
            val suggestions = o.optJSONObject("suggestions")?.let { s ->
                s.keys().asSequence().associateWith { s.optString(it) }
            } ?: emptyMap()
            Entry(id, match, quirks, suggestions)
        }.toList()
    }

    /** Entries whose [match] appears (case-insensitive) in [identity], first match wins. */
    internal fun lookup(entries: List<Entry>, identity: String?): List<Entry> {
        val id = identity?.trim()?.lowercase() ?: return emptyList()
        if (id.isEmpty()) return emptyList()
        return entries.filter { it.match.lowercase() in id }
    }

    /** Asset text for [context]; null when the bundled asset is missing. */
    internal fun assetText(context: Context): String? =
        runCatching { context.assets.open("cars.json").use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()

    /** Live lookup against the bundled asset for the currently connected car ([identity]). */
    fun suggestFor(context: Context, identity: String?): List<Entry> =
        lookup(parse(assetText(context)), identity)
}