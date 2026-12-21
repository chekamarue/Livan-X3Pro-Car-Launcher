package app.x3pro.widgets

import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import kotlin.math.roundToInt

/**
 * Small pure-ish media-center helpers kept outside the transport stack.
 * Android-facing extraction is isolated here so the UI and tests can share the
 * same fallback rules.
 */
object MediaCenter {

    data class Snapshot(
        val title: String?,
        val artist: String?,
        val isPlaying: Boolean,
        val sourcePackage: String?,
        val sourceLabel: String?,
        val art: Bitmap?,
        val durationMs: Long?,
        val positionMs: Long?,
        val speed: Float,
    )

    data class Progress(
        val positionMs: Long,
        val durationMs: Long,
        val fraction: Float,
        val text: String,
    )

    fun extract(
        controller: MediaController,
        appLabel: (String) -> String,
        downscale: (Bitmap) -> Bitmap?,
        nowMs: Long = System.currentTimeMillis(),
    ): Snapshot {
        val metadata = controller.metadata
        val playback = controller.playbackState
        val pkg = controller.packageName
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val art = metadata
            ?.pickArtwork()
            ?.let(downscale)
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0L }
        val position = estimatePosition(playback, nowMs)?.takeIf { it >= 0L }
        return Snapshot(
            title = title?.takeIf { it.isNotBlank() },
            artist = artist?.takeIf { it.isNotBlank() },
            isPlaying = playback?.state == PlaybackState.STATE_PLAYING,
            sourcePackage = pkg,
            sourceLabel = pkg?.takeIf { it.isNotBlank() }?.let(appLabel),
            art = art,
            durationMs = duration,
            positionMs = position?.let { p -> if (duration != null) p.coerceAtMost(duration) else p },
            speed = playback?.playbackSpeed ?: 1f,
        )
    }

    fun chooseController(
        controllers: List<MediaController>,
        preferredPackage: String?,
    ): MediaController? {
        val preferred = preferredPackage?.takeIf { it.isNotBlank() }
        return controllers.firstOrNull { it.packageName == preferred && isUseful(it) }
            ?: controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.firstOrNull(::isUseful)
    }

    fun progress(snapshot: Snapshot): Progress? {
        val duration = snapshot.durationMs ?: return null
        val position = snapshot.positionMs ?: return null
        if (duration <= 0L || position < 0L) return null
        val clamped = position.coerceIn(0L, duration)
        val fraction = (clamped.toDouble() / duration.toDouble()).toFloat().coerceIn(0f, 1f)
        return Progress(
            positionMs = clamped,
            durationMs = duration,
            fraction = fraction,
            text = "${formatMillis(clamped)} / ${formatMillis(duration)}",
        )
    }

    fun subtitle(snapshot: Snapshot): String? = when {
        !snapshot.artist.isNullOrBlank() && !snapshot.sourceLabel.isNullOrBlank() ->
            "${snapshot.artist} · ${snapshot.sourceLabel}"
        !snapshot.artist.isNullOrBlank() -> snapshot.artist
        !snapshot.sourceLabel.isNullOrBlank() -> snapshot.sourceLabel
        else -> null
    }

    fun fallbackTitle(snapshot: Snapshot): String? = snapshot.title ?: snapshot.sourceLabel

    fun formatMillis(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%d:%02d".format(minutes, seconds)
    }

    internal fun estimatePosition(state: PlaybackState?, nowMs: Long): Long? {
        state ?: return null
        val base = state.position.takeIf { it >= 0L } ?: return null
        if (state.state != PlaybackState.STATE_PLAYING) return base
        val updatedAt = state.lastPositionUpdateTime.takeIf { it > 0L } ?: return base
        val elapsed = (nowMs - updatedAt).coerceAtLeast(0L)
        return base + (elapsed * state.playbackSpeed).roundToInt()
    }

    private fun isUseful(controller: MediaController): Boolean =
        controller.metadata != null || controller.playbackState?.state == PlaybackState.STATE_PLAYING

    private fun MediaMetadata.pickArtwork(): Bitmap? =
        getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
}
