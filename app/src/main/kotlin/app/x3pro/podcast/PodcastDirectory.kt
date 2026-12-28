package app.x3pro.podcast

import org.json.JSONArray
import org.json.JSONObject

/** Discovery-only metadata. Playback still uses PodcastRepository + PodcastCarPresentation. */
data class PodcastDirectoryItem(
    val title: String,
    val author: String,
    val description: String,
    val feedUrl: String,
    val artworkUrl: String,
    val categories: List<String>,
)

data class PodcastCategory(val title: String, val term: String)

/**
 * Browse categories, in the search language set on the phone
 * ([app.x3pro.settings.AppSettings.podcastSearchLanguage]). Only French is
 * curated today; other languages fall back to the generic row terms.
 */
object PodcastCategories {
    val french = listOf(
        PodcastCategory("Actualités", "actualite podcast france"),
        PodcastCategory("Histoire", "histoire podcast france"),
        PodcastCategory("Sciences", "sciences podcast francais"),
        PodcastCategory("Technologie", "technologie podcast francais"),
        PodcastCategory("Éducation", "education podcast francais"),
        PodcastCategory("Culture", "culture podcast france"),
        PodcastCategory("Société", "societe podcast francais"),
        PodcastCategory("Religion & Spiritualité", "religion spiritualite podcast francais"),
        PodcastCategory("Développement personnel", "developpement personnel podcast francais"),
        PodcastCategory("Documentaires", "documentaire podcast francais"),
        PodcastCategory("Sport", "sport podcast france"),
        PodcastCategory("Économie & Business", "economie business podcast france"),
        PodcastCategory("Enfants & Famille", "enfants famille podcast francais"),
        PodcastCategory("Cinéma & Télévision", "cinema television podcast francais"),
        PodcastCategory("Divertissement", "divertissement podcast francais"),
    )
    val generic = listOf(
        PodcastCategory("News", "news podcast"),
        PodcastCategory("History", "history podcast"),
        PodcastCategory("Science", "science podcast"),
        PodcastCategory("Technology", "technology podcast"),
        PodcastCategory("Education", "education podcast"),
        PodcastCategory("Culture", "culture podcast"),
        PodcastCategory("Society", "society podcast"),
        PodcastCategory("Religion", "religion podcast"),
        PodcastCategory("Self-improvement", "self improvement podcast"),
        PodcastCategory("Documentary", "documentary podcast"),
        PodcastCategory("Sport", "sport podcast"),
        PodcastCategory("Business", "business podcast"),
        PodcastCategory("Kids & Family", "kids family podcast"),
        PodcastCategory("Film & TV", "film tv podcast"),
        PodcastCategory("Entertainment", "entertainment podcast"),
    )

    fun forLanguage(code: String): List<PodcastCategory> =
        if (code.startsWith("fr")) french else generic
}

/** One podcast search language, picked on the phone and used by the car's discovery. */
data class PodcastSearchLanguage(val code: String, val label: String) {
    /** ISO 3166-1 alpha-2 for the iTunes Search `country` parameter. */
    val country: String get() = when (code) {
        "fr" -> "FR"
        "en" -> "US"
        "ar" -> "SA"
        else -> "US"
    }
}

object PodcastSearchLanguages {
    val all = listOf(
        PodcastSearchLanguage("fr", "Français"),
        PodcastSearchLanguage("en", "English"),
        PodcastSearchLanguage("ar", "العربية"),
    )

    fun find(code: String): PodcastSearchLanguage = all.firstOrNull { it.code == code } ?: all.first()
}

object ItunesPodcastParser {
    fun parse(json: String): List<PodcastDirectoryItem> {
        val arr = JSONObject(json).optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val feed = o.optString("feedUrl").trim()
            if (feed.isBlank()) return@mapNotNull null
            PodcastDirectoryItem(
                title = o.optString("trackName", o.optString("collectionName")).trim(),
                author = o.optString("artistName").trim(),
                description = o.optString("description").trim(),
                feedUrl = feed,
                artworkUrl = o.optString("artworkUrl600", o.optString("artworkUrl100")).trim(),
                categories = o.optJSONArray("genres")?.let { genres ->
                    (0 until genres.length()).mapNotNull { genres.optString(it).takeIf(String::isNotBlank) }
                }.orEmpty(),
            )
        }.distinctBy { it.feedUrl.lowercase() }
    }
}
