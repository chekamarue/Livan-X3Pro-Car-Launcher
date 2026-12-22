package app.x3pro.widgets

import android.app.Notification
import android.graphics.Bitmap
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.speech.tts.TextToSpeech
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.preference.PreferenceManager
import java.util.Locale

/**
 * Reading another app's currently-playing track needs the same "notification
 * access" permission any notification-reading app needs
 * (`MediaSessionManager.getActiveSessions` requires the caller to itself be
 * an enabled `NotificationListenerService`) -- there is no lighter-weight
 * API for it. This service does not otherwise use notification content:
 * it exists to hold that permission so [MediaSessionManager] will hand
 * back active sessions, which it then mirrors into [NowPlayingInfo] for the
 * car home screen's "Now playing" widget.
 *
 * Phase 3.1 rides the same permission: with the car notification feed opted
 * in (pref `car_notifications`, off by default), messaging-app rows are kept
 * in memory only for the car screen while it is parked (see
 * [NotificationFeed]); nothing is logged or bundled.
 */
class MediaListenerService : NotificationListenerService() {

    companion object {
        private const val FEED_MAX_ROWS = 8
        private const val PREF_STICKY_MEDIA_PACKAGE = "car_media_preferred_package"
        private const val MAX_ART_EDGE_PX = 384

        @Volatile
        private var feed: List<NotificationFeed.Row> = emptyList()

        @Volatile
        private var controller: MediaController? = null

        /** In-memory feed rows; empty unless the feature is on. */
        fun feedRows(): List<NotificationFeed.Row> = feed

        fun clearFeed() {
            feed = emptyList()
        }

        fun mediaPrevious() { runCatching { controller?.transportControls?.skipToPrevious() } }
        fun mediaNext() { runCatching { controller?.transportControls?.skipToNext() } }
        fun mediaToggle() {
            val c = controller ?: return
            runCatching {
                if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
                else c.transportControls.play()
            }
        }
    }

    private val logger by lazy { app.x3pro.diagnostics.DiagnosticLogger(this, "now-playing") }
    private var activeController: MediaController? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lastSpokenAt = 0L
    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: android.media.MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() {
            activeController = null
            controller = null
            NowPlayingInfo.clear()
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        pickController(controllers ?: emptyList())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        logger.log("listener connected")
        val manager = getSystemService(MediaSessionManager::class.java)
        val component = android.content.ComponentName(this, MediaListenerService::class.java)
        runCatching { manager.addOnActiveSessionsChangedListener(sessionsListener, component) }
            .onFailure { logger.log("addOnActiveSessionsChangedListener failed: $it") }
        runCatching { pickController(manager.getActiveSessions(component)) }
            .onFailure { logger.log("getActiveSessions failed: $it") }
        rebuildFeed()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // Must be removed too: the framework keeps the listener (and this
        // service instance) referenced until it is, so every reconnect cycle
        // used to stack another registration. Note the public API only has
        // the 1-arg overload (no ComponentName variant).
        runCatching {
            getSystemService(MediaSessionManager::class.java)
                .removeOnActiveSessionsChangedListener(sessionsListener)
        }
        activeController?.unregisterCallback(controllerCallback)
        activeController = null
        controller = null
        tts?.shutdown()
        tts = null
        ttsReady = false
        NowPlayingInfo.clear()
        clearFeed()
        NavHint.clear()
    }

    // Notification content itself is irrelevant here; only the permission matters
    // for the now-playing widget. The messaging-feed rows (Phase 3.1) are the
    // one exception: filtered, in-memory only, parked-only.
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        rebuildNavHint(sbn)
        if (feedEnabled()) rebuildFeed()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && NavHint.snapshot()?.packageName == sbn.packageName) {
            NavHint.clear()
            NowPlayingInfo.notifyFeedChanged()
        }
        if (feedEnabled()) rebuildFeed()
    }

    // ===== Phase 3.1 car notification feed (in-memory, parked-only) =====

    /** True when the user turned the car notification feed on (pref, default off). */
    private fun feedEnabled(): Boolean =
        PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(NotificationFeed.PREF_KEY, false)

    private fun rebuildNavHint(sbn: StatusBarNotification?) {
        if (!NavHint.enabled(this)) return
        NavHint.update(NavHint.fromStatusBar(sbn, ::appLabel))
        NowPlayingInfo.notifyFeedChanged()
    }

    private fun readAloudEnabled(): Boolean =
        PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(NotificationFeed.READ_ALOUD_PREF_KEY, false)

    private fun preferredMediaPackage(): String? =
        PreferenceManager.getDefaultSharedPreferences(this)
            .getString(PREF_STICKY_MEDIA_PACKAGE, null)
            ?.takeIf { it.isNotBlank() }

    private fun rememberPreferredMediaPackage(packageName: String?) {
        PreferenceManager.getDefaultSharedPreferences(this)
            .edit()
            .putString(PREF_STICKY_MEDIA_PACKAGE, packageName)
            .apply()
    }

    private fun rebuildFeed() {
        val active = try {
            activeNotifications?.toList() ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
        val items = active.mapNotNull { sbn ->
            val pkg = sbn.packageName ?: return@mapNotNull null
            if (!NotificationFeed.isMessagingApp(pkg)) return@mapNotNull null
            val extras = sbn.notification?.extras ?: return@mapNotNull null
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (
                extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                    ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                    ?: ""
                )
            NotificationFeed.Item(pkg, title, text, sbn.postTime)
        }
        val labelResolver: (String) -> String = { pkg ->
            runCatching { packageManager.getApplicationInfo(pkg, 0).let { packageManager.getApplicationLabel(it).toString() } }
                .getOrDefault(pkg)
        }
        val openable: (String) -> Boolean = { pkg ->
            runCatching { packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
        }
        feed = NotificationFeed.buildRows(items, labelResolver, openable).take(FEED_MAX_ROWS)
        speakNewMessagesIfAllowed(feed)
        NowPlayingInfo.notifyFeedChanged()
    }

    private fun speakNewMessagesIfAllowed(rows: List<NotificationFeed.Row>) {
        if (!readAloudEnabled()) return
        if (!NotificationFeed.isParked(app.x3pro.video.LocationProvider.lastLocation(this)?.time)) return
        val texts = NotificationFeed.readAloudTexts(rows, lastSpokenAt)
        if (texts.isEmpty()) return
        if (tts == null) {
            tts = TextToSpeech(this) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) tts?.language = Locale.getDefault()
            }
        }
        if (!ttsReady) return
        lastSpokenAt = rows.asSequence()
            .filter { it.pkg == "com.whatsapp" || it.pkg.startsWith("com.whatsapp.") }
            .filter { it.postedAt > lastSpokenAt }
            .maxOf { it.postedAt }
        texts.take(3).forEach { text ->
            tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "x3pro-${System.nanoTime()}")
        }
    }

    private fun pickController(controllers: List<MediaController>) {
        val next = MediaCenter.chooseController(controllers, preferredMediaPackage())
        rememberPreferredMediaPackage(next?.packageName)
        if (next === activeController) { publish(); return }
        activeController?.unregisterCallback(controllerCallback)
        activeController = next
        controller = next
        next?.registerCallback(controllerCallback)
        logger.log("active media session -> ${next?.packageName ?: "none"}")
        publish()
    }

    private fun publish() {
        val c = activeController
        if (c == null) {
            NowPlayingInfo.clear()
            return
        }
        val snapshot = MediaCenter.extract(
            controller = c,
            appLabel = ::appLabel,
            downscale = ::downscaleArtwork,
        )
        if (snapshot.title == null && snapshot.artist == null && snapshot.sourceLabel == null) {
            NowPlayingInfo.clear()
            return
        }
        NowPlayingInfo.update(snapshot)
    }

    private fun appLabel(packageName: String): String =
        runCatching {
            packageManager.getApplicationInfo(packageName, 0)
                .let { packageManager.getApplicationLabel(it).toString() }
        }.getOrDefault(packageName)

    private fun downscaleArtwork(bitmap: Bitmap): Bitmap? {
        val maxEdge = maxOf(bitmap.width, bitmap.height)
        if (maxEdge <= MAX_ART_EDGE_PX) return bitmap
        val scale = MAX_ART_EDGE_PX.toFloat() / maxEdge.toFloat()
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return runCatching { Bitmap.createScaledBitmap(bitmap, width, height, true) }.getOrNull()
    }
}
