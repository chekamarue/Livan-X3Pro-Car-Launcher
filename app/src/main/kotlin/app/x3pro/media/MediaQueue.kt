package app.x3pro.media

import app.x3pro.video.PodcastPlayerHolder
import app.x3pro.video.YouTubeMusicHolder

/**
 * Media transport (v1.18.0): one place that routes play/pause/next/previous
 * to whichever background source is showing -- podcasts or YouTube Music.
 *
 * Deliberately a thin coordinator, not a player: both holders already own
 * their own transport, so this only picks the right one.
 */
object MediaQueue {

    fun togglePlayPause() {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.togglePlayPause()
        else if (YouTubeMusicHolder.isActive()) YouTubeMusicHolder.togglePlayPause()
    }

    fun next() {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.step(1)
        else if (YouTubeMusicHolder.isActive()) YouTubeMusicHolder.nextTrack()
    }

    fun previous() {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.step(-1)
        else if (YouTubeMusicHolder.isActive()) YouTubeMusicHolder.prevTrack()
    }
}
