package app.x3pro.widgets

/**
 * The phone's current media session, as last reported by
 * [MediaListenerService]. A plain volatile holder (same pattern as
 * `CarScreenInfo`/`ConnectionStateHolder`) rather than anything
 * Lifecycle-aware -- the car home screen just polls it on a timer.
 */
object NowPlayingInfo {
    // One immutable snapshot per update, not eight separate volatile fields:
    // the car home's 3 s tick used to be able to read a new title with an
    // old artwork when the fields were written one by one.
    @Volatile private var current: MediaCenter.Snapshot = EMPTY
    @Volatile private var empty = true

    private val EMPTY = MediaCenter.Snapshot(
        title = null,
        artist = null,
        isPlaying = false,
        sourcePackage = null,
        sourceLabel = null,
        art = null,
        durationMs = null,
        positionMs = null,
        speed = 0f,
    )

    val title: String? get() = current.title
    val artist: String? get() = current.artist
    val isPlaying: Boolean get() = current.isPlaying
    val sourcePackage: String? get() = current.sourcePackage
    val sourceLabel: String? get() = current.sourceLabel
    val artwork: android.graphics.Bitmap? get() = current.art
    val durationMs: Long? get() = current.durationMs
    val positionMs: Long? get() = current.positionMs

    fun update(snapshot: MediaCenter.Snapshot) {
        current = snapshot
        empty = false
    }

    fun clear() {
        current = EMPTY
        empty = true
    }

    fun snapshot(): MediaCenter.Snapshot = current

    /** True while nothing is playing/paused with known metadata. */
    fun isEmpty(): Boolean = empty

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
