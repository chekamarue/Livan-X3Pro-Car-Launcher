package app.x3pro.widgets

import android.media.session.MediaController
import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.Mockito

class MediaCenterTest {

    @Test
    fun `subtitle prefers artist plus source`() {
        val snapshot = MediaCenter.Snapshot(
            title = "Track",
            artist = "Artist",
            isPlaying = true,
            sourcePackage = "pkg",
            sourceLabel = "Spotify",
            art = null,
            durationMs = 200_000L,
            positionMs = 90_000L,
            speed = 1f,
        )
        assertEquals("Artist · Spotify", MediaCenter.subtitle(snapshot))
    }

    @Test
    fun `subtitle falls back to source when artist missing`() {
        val snapshot = MediaCenter.Snapshot(
            title = null,
            artist = null,
            isPlaying = false,
            sourcePackage = "pkg",
            sourceLabel = "YouTube Music",
            art = null,
            durationMs = null,
            positionMs = null,
            speed = 1f,
        )
        assertEquals("YouTube Music", MediaCenter.subtitle(snapshot))
        assertEquals("YouTube Music", MediaCenter.fallbackTitle(snapshot))
    }

    @Test
    fun `progress is formatted and clamped`() {
        val snapshot = MediaCenter.Snapshot(
            title = "Track",
            artist = "Artist",
            isPlaying = true,
            sourcePackage = "pkg",
            sourceLabel = "Spotify",
            art = null,
            durationMs = 185_000L,
            positionMs = 500_000L,
            speed = 1f,
        )
        val progress = MediaCenter.progress(snapshot)!!
        assertEquals(185_000L, progress.positionMs)
        assertEquals(185_000L, progress.durationMs)
        assertEquals("3:05 / 3:05", progress.text)
    }

    @Test
    fun `progress missing without duration`() {
        val snapshot = MediaCenter.Snapshot(
            title = "Track",
            artist = null,
            isPlaying = false,
            sourcePackage = null,
            sourceLabel = null,
            art = null,
            durationMs = null,
            positionMs = 20_000L,
            speed = 1f,
        )
        assertNull(MediaCenter.progress(snapshot))
    }

    @Test
    fun `estimate position advances only while playing`() {
        val playing = Mockito.mock(PlaybackState::class.java)
        val paused = Mockito.mock(PlaybackState::class.java)
        Mockito.`when`(playing.state).thenReturn(PlaybackState.STATE_PLAYING)
        Mockito.`when`(playing.position).thenReturn(10_000L)
        Mockito.`when`(playing.lastPositionUpdateTime).thenReturn(1_000L)
        Mockito.`when`(playing.playbackSpeed).thenReturn(1f)
        Mockito.`when`(paused.state).thenReturn(PlaybackState.STATE_PAUSED)
        Mockito.`when`(paused.position).thenReturn(10_000L)
        Mockito.`when`(paused.lastPositionUpdateTime).thenReturn(1_000L)
        Mockito.`when`(paused.playbackSpeed).thenReturn(1f)
        assertEquals(14_000L, MediaCenter.estimatePosition(playing, nowMs = 5_000L))
        assertEquals(10_000L, MediaCenter.estimatePosition(paused, nowMs = 5_000L))
    }

    @Test
    fun `choose controller prefers sticky package when still useful`() {
        val preferred = Mockito.mock(MediaController::class.java)
        val playing = Mockito.mock(MediaController::class.java)
        val playingState = Mockito.mock(PlaybackState::class.java)
        Mockito.`when`(preferred.packageName).thenReturn("preferred.pkg")
        Mockito.`when`(preferred.metadata).thenReturn(Mockito.mock(android.media.MediaMetadata::class.java))
        Mockito.`when`(preferred.playbackState).thenReturn(null)
        Mockito.`when`(playing.packageName).thenReturn("other.pkg")
        Mockito.`when`(playingState.state).thenReturn(PlaybackState.STATE_PLAYING)
        Mockito.`when`(playing.playbackState).thenReturn(playingState)
        val chosen = MediaCenter.chooseController(listOf(playing, preferred), preferredPackage = "preferred.pkg")
        assertEquals(preferred, chosen)
    }

    @Test
    fun `choose controller falls back to active playing session`() {
        val paused = Mockito.mock(MediaController::class.java)
        val playing = Mockito.mock(MediaController::class.java)
        val playingState = Mockito.mock(PlaybackState::class.java)
        Mockito.`when`(paused.packageName).thenReturn("paused.pkg")
        Mockito.`when`(paused.metadata).thenReturn(null)
        Mockito.`when`(paused.playbackState).thenReturn(null)
        Mockito.`when`(playing.packageName).thenReturn("playing.pkg")
        Mockito.`when`(playing.metadata).thenReturn(null)
        Mockito.`when`(playingState.state).thenReturn(PlaybackState.STATE_PLAYING)
        Mockito.`when`(playing.playbackState).thenReturn(playingState)
        val chosen = MediaCenter.chooseController(listOf(paused, playing), preferredPackage = null)
        assertEquals(playing, chosen)
    }
}
