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

    fun update(title: String?, artist: String?, isPlaying: Boolean) {
        this.title = title
        this.artist = artist
        this.isPlaying = isPlaying
    }

    fun clear() {
        title = null
        artist = null
        isPlaying = false
    }

    /** Null when nothing's playing/paused with known metadata. */
    fun summary(): String? {
        val t = title ?: return null
        return if (artist != null) "$t — $artist" else t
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
