package app.x3pro.widgets

import android.app.Notification
import android.os.Bundle
import android.service.notification.StatusBarNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class NavHintTest {

    private fun sbn(
        pkg: String,
        title: String,
        text: String,
        category: String = Notification.CATEGORY_NAVIGATION,
        ongoing: Boolean = true,
    ): StatusBarNotification {
        val notification = Notification.Builder(mock(android.content.Context::class.java), "test").build().apply {
            flags = if (ongoing) Notification.FLAG_ONGOING_EVENT else 0
            this.category = category
            extras = Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE, title)
                putCharSequence(Notification.EXTRA_TEXT, text)
            }
        }
        return mock(StatusBarNotification::class.java).also {
            `when`(it.packageName).thenReturn(pkg)
            `when`(it.notification).thenReturn(notification)
        }
    }

    @Test
    fun parsesGoogleMapsEnglish() {
        val out = NavHint.fromStatusBar(
            sbn("com.google.android.apps.maps", "Turn right on Main Street", "2 min · 500 m"),
            appLabel = { "Google Maps" },
        )
        assertEquals("Google Maps", out?.appLabel)
        assertEquals("Turn right on Main Street", out?.title)
        assertEquals("2 min · 500 m", out?.detail)
    }

    @Test
    fun parsesWazeFrench() {
        val out = NavHint.fromStatusBar(
            sbn("com.waze", "Tournez à gauche", "Dans 300 m"),
            appLabel = { "Waze" },
        )
        assertEquals("Waze", out?.appLabel)
        assertEquals("Tournez à gauche", out?.title)
        assertEquals("Dans 300 m", out?.detail)
    }

    @Test
    fun parsesArabic() {
        val out = NavHint.fromStatusBar(
            sbn("com.google.android.apps.maps", "انعطف يمينًا", "بعد ٢٠٠ م"),
            appLabel = { "خرائط Google" },
        )
        assertEquals("خرائط Google", out?.appLabel)
        assertEquals("انعطف يمينًا", out?.title)
        assertEquals("بعد ٢٠٠ م", out?.detail)
    }

    @Test
    fun rejectsNonNavigationNotifications() {
        assertNull(
            NavHint.fromStatusBar(
                sbn("com.google.android.apps.maps", "Hello", "World", category = Notification.CATEGORY_MESSAGE),
                appLabel = { "Google Maps" },
            )
        )
        assertNull(
            NavHint.fromStatusBar(
                sbn("com.spotify.music", "Track", "Artist"),
                appLabel = { "Spotify" },
            )
        )
    }
}
