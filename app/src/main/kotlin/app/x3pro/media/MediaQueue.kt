package app.x3pro.media

import android.content.Context
import app.x3pro.video.PodcastPlayerHolder
import app.x3pro.video.YouTubeMusicHolder

/**
 * Media queue (v1.18.0): one place that answers "what is playing, what is
 * next, and can you skip it" across YouTube Music and podcasts, plus a
 * remembered up-next list the dashboard capsule shows.
 *
 * Deliberately a thin coordinator, not a player: both holders already own
 * their own transport, so this only routes commands to whichever one is
 * active. The persisted queue is just a title list -- playback itself always
 * happens in the owning app.
 */
object MediaQueue {

    enum class Source { YOUTUBE_MUSIC, PODCAST }

    data class NowPlaying(val source: Source?, val title: String, val subtitle: String, val playing: Boolean)

    private const val PREFS = "media_queue"
    private const val KEY_UP_NEXT = "up_next"
    private const val MAX_UP_NEXT = 20

    /** Titles queued for later, most recent last. */
    var upNext: List<String> = emptyList()
        private set

    fun nowPlaying(): NowPlaying {
        PodcastPlayerHolder.title?.takeIf { it.isNotBlank() }?.let {
            return NowPlaying(
                Source.PODCAST,
                it,
                PodcastPlayerHolder.podcastTitle.orEmpty(),
                PodcastPlayerHolder.isPlaying,
            )
        }
        if (YouTubeMusicHolder.isActive()) {
            return NowPlaying(
                Source.YOUTUBE_MUSIC,
                YouTubeMusicHolder.title.orEmpty().ifBlank { "YouTube Music" },
                YouTubeMusicHolder.artist.orEmpty(),
                YouTubeMusicHolder.isPlaying,
            )
        }
        return NowPlaying(null, "", "", false)
    }

    fun togglePlayPause() {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.togglePlayPause()
        else if (YouTubeMusicHolder.isActive()) YouTubeMusicHolder.togglePlayPause()
    }

    fun next() {
        if (PodcastPlayerHolder.isActive) {
            PodcastPlayerHolder.step(1)
        } else if (YouTubeMusicHolder.isActive()) {
            YouTubeMusicHolder.nextTrack()
        } else {
            // Nothing playing: start the oldest queued item is not possible
            // without owning playback, so just drop it from the list.
            upNext.firstOrNull()?.let { drop(it) }
        }
    }

    fun previous() {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.step(-1)
        else if (YouTubeMusicHolder.isActive()) YouTubeMusicHolder.prevTrack()
    }

    fun enqueue(title: String, context: Context?) {
        val t = title.trim()
        if (t.isEmpty() || upNext.contains(t)) return
        upNext = (upNext + t).takeLast(MAX_UP_NEXT)
        context?.let { save(it) }
    }

    fun drop(title: String) {
        upNext = upNext.filterNot { it == title }
    }

    fun clear(context: Context?) {
        upNext = emptyList()
        context?.let { it.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_UP_NEXT).apply() }
    }

    /** One-line summary for the dashboard: "Title · +3 next". */
    fun summary(): String {
        val np = nowPlaying()
        val base = np.title.ifBlank { return "" }
        val sub = np.subtitle.takeIf { it.isNotBlank() && it != np.title }
        val head = if (sub != null) "$base · $sub" else base
        return if (upNext.isEmpty()) head else "$head  (+${upNext.size})"
    }

    /** Restores the remembered list; call once per session start. */
    fun restore(context: Context, persist: Boolean) {
        upNext = if (!persist) emptyList()
        else context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_UP_NEXT, "").orEmpty()
            .split('\n').filter { it.isNotBlank() }.takeLast(MAX_UP_NEXT)
    }

    private fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_UP_NEXT, upNext.joinToString("\n")).apply()
    }
}
