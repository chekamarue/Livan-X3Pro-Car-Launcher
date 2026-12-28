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

object FrenchPodcastCategories {
    val all = listOf(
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

object FrenchPodcastLanguage {
    private val frenchWords = setOf(
        " le ", " la ", " les ", " des ", " une ", " dans ", " pour ", " avec ", " sur ", " par ",
        " actualite", " histoire", " culture", " societe", " francais", " francaise", " france", " quebec",
        " belgique", " suisse", " algerie", " maroc", " tunisie", " afrique", " economie", " politique",
    )
    private val clearlyOther = setOf("en", "en-us", "en-gb", "de", "es", "it", "pt", "nl", "ar", "ru")

    fun accept(language: String?, vararg metadata: String): Boolean {
        val lang = language.orEmpty().lowercase().substringBefore('_')
        if (lang.startsWith("fr")) return true
        val text = " " + metadata.joinToString(" ").lowercase()
            .replace('’', '\'')
            .replace('-', ' ') + " "
        val hasFrenchClues = frenchWords.count { text.contains(it) } >= 2
        if (lang in clearlyOther) return hasFrenchClues
        // Missing/unknown language is OK only when the surrounding metadata looks French.
        return hasFrenchClues
    }
}
