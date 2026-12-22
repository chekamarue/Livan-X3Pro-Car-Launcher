package app.x3pro.video

import app.x3pro.connection.ConnectionPhase
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure-JVM checks for home tile state badges (v1.4.1). */
class TileBadgesTest {

    @Test
    fun androidAutoPrefersRunningOverLinkConnected() {
        assertEquals(
            TileBadges.Kind.RUNNING,
            TileBadges.kind("android_auto", aaRunning = true, ConnectionPhase.STREAMING, false, false),
        )
        assertEquals(
            TileBadges.Kind.CONNECTED,
            TileBadges.kind("android_auto", aaRunning = false, ConnectionPhase.STREAMING, false, false),
        )
        assertEquals(
            TileBadges.Kind.NONE,
            TileBadges.kind("android_auto", aaRunning = false, ConnectionPhase.DISCONNECTED, false, false),
        )
    }

    @Test
    fun phoneScreenTracksMirrorAndYoutubeTracksSignIn() {
        assertEquals(
            TileBadges.Kind.MIRRORING,
            TileBadges.kind("phone_screen", false, ConnectionPhase.ATTACHED, mirrorActive = true, false),
        )
        assertEquals(
            TileBadges.Kind.NONE,
            TileBadges.kind("phone_screen", false, ConnectionPhase.ATTACHED, mirrorActive = false, false),
        )
        assertEquals(
            TileBadges.Kind.SIGNED_IN,
            TileBadges.kind("youtube", false, ConnectionPhase.DISCONNECTED, false, youtubeSignedIn = true),
        )
        assertEquals(
            TileBadges.Kind.NONE,
            TileBadges.kind("youtube", false, ConnectionPhase.DISCONNECTED, false, youtubeSignedIn = false),
        )
    }

    @Test
    fun otherTilesNeverShowBadges() {
        listOf("contacts", "radio", "quran").forEach { id ->
            assertEquals(
                TileBadges.Kind.NONE,
                TileBadges.kind(id, true, ConnectionPhase.STREAMING, true, true),
            )
        }
        assertEquals(null, TileBadges.labelRes(TileBadges.Kind.NONE))
    }
}
