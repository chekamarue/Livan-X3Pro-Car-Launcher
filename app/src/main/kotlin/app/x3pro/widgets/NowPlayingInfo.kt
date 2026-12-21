package app.x3pro.widgets

/**
 * The phone's current media session, as last reported by
 * [MediaListenerService]. A plain volatile holder (same pattern as
 * `CarScreenInfo`/`ConnectionStateHolder`) rather than anything
 * Lifecycle-aware -- the car home screen just polls it on a timer.
 */
object NowPlayingInfo {
    @Volatile var title: String? = null
        private set
    @Volatile var artist: String? = null
        private set
    @Volatile var isPlaying: Boolean = false
        private set
    @Volatile var sourcePackage: String? = null
        private set
    @Volatile var sourceLabel: String? = null
        private set
    @Volatile var artwork: android.graphics.Bitmap? = null
        private set
    @Volatile var durationMs: Long? = null
        private set
    @Volatile var positionMs: Long? = null
        private set

    fun update(snapshot: MediaCenter.Snapshot) {
        title = snapshot.title
        artist = snapshot.artist
        isPlaying = snapshot.isPlaying
        sourcePackage = snapshot.sourcePackage
        sourceLabel = snapshot.sourceLabel
        artwork = snapshot.art
        durationMs = snapshot.durationMs
        positionMs = snapshot.positionMs
    }

    fun clear() {
        title = null
        artist = null
        isPlaying = false
        sourcePackage = null
        sourceLabel = null
        artwork = null
        durationMs = null
        positionMs = null
    }

    fun snapshot(): MediaCenter.Snapshot = MediaCenter.Snapshot(
        title = title,
        artist = artist,
        isPlaying = isPlaying,
        sourcePackage = sourcePackage,
        sourceLabel = sourceLabel,
        art = artwork,
        durationMs = durationMs,
        positionMs = positionMs,
        speed = if (isPlaying) 1f else 0f,
    )

    /** Null when nothing's playing/paused with known metadata. */
    fun summary(): String? = MediaCenter.fallbackTitle(snapshot())?.let { main ->
        val sub = MediaCenter.subtitle(snapshot())
        if (sub != null && sub != main) "$main — $sub" else main
    }

    // ===== Phase 3.1: notification-feed change signal (car screen re-renders) =====

    // Main-thread only: added by the car presentation (main), fired by
    // MediaListenerService callbacks (main), so no synchronization needed.
    private val feedListeners = mutableListOf<() -> Unit>()

    fun addFeedListener(l: () -> Unit) { feedListeners.add(l) }
    fun removeFeedListener(l: () -> Unit) { feedListeners.remove(l) }

    /** Called by the listener service after each feed rebuild. */
    fun notifyFeedChanged() = feedListeners.toList().forEach { it() }
}
