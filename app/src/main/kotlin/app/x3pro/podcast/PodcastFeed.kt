package app.x3pro.podcast

/** One podcast episode: title + the audio enclosure to stream. */
data class Episode(
    val title: String,
    val description: String,
    val audioUrl: String,
    val mimeType: String,
    val published: String,
    val duration: String,
) {
    val subtitle: String
        get() = listOfNotNull(published.ifBlank { null }, duration.ifBlank { null }).joinToString(" · ")
}

/** A parsed RSS podcast feed: channel metadata + episodes, newest first as published. */
data class PodcastFeed(
    val title: String,
    val description: String,
    val imageUrl: String,
    val episodes: List<Episode>,
    val language: String = "",
)
