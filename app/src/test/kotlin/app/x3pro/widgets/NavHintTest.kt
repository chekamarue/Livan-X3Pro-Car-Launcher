package app.x3pro.widgets

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavHintTest {

    private fun raw(
        pkg: String,
        title: String,
        text: String,
        category: String = Notification.CATEGORY_NAVIGATION,
        ongoing: Boolean = true,
    ) = NavHint.Raw(
        packageName = pkg,
        ongoing = ongoing,
        category = category,
        title = title,
        text = text,
    )

    @Test
    fun parsesGoogleMapsEnglish() {
        val out = NavHint.fromRaw(
            raw("com.google.android.apps.maps", "Turn right on Main Street", "2 min · 500 m"),
            appLabel = { "Google Maps" },
        )
        assertEquals("Google Maps", out?.appLabel)
        assertEquals("Turn right on Main Street", out?.title)
        assertEquals("2 min · 500 m", out?.detail)
    }

    @Test
    fun parsesWazeFrench() {
        val out = NavHint.fromRaw(
            raw("com.waze", "Tournez à gauche", "Dans 300 m"),
            appLabel = { "Waze" },
        )
        assertEquals("Waze", out?.appLabel)
        assertEquals("Tournez à gauche", out?.title)
        assertEquals("Dans 300 m", out?.detail)
    }

    @Test
    fun parsesArabic() {
        val out = NavHint.fromRaw(
            raw("com.google.android.apps.maps", "انعطف يمينًا", "بعد ٢٠٠ م"),
            appLabel = { "خرائط Google" },
        )
        assertEquals("خرائط Google", out?.appLabel)
        assertEquals("انعطف يمينًا", out?.title)
        assertEquals("بعد ٢٠٠ م", out?.detail)
    }

    @Test
    fun rejectsNonNavigationNotifications() {
        assertNull(
            NavHint.fromRaw(
                raw("com.google.android.apps.maps", "Hello", "World", category = Notification.CATEGORY_MESSAGE),
                appLabel = { "Google Maps" },
            )
        )
        assertNull(
            NavHint.fromRaw(
                raw("com.spotify.music", "Track", "Artist"),
                appLabel = { "Spotify" },
            )
        )
        assertNull(
            NavHint.fromRaw(
                raw("com.waze", "Turn right", "200 m", ongoing = false),
                appLabel = { "Waze" },
            )
        )
    }
}
