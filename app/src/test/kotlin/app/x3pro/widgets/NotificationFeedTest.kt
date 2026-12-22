package app.x3pro.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFeedTest {

    @Test
    fun `only messaging packages pass the privacy filter`() {
        assertTrue(NotificationFeed.isMessagingApp("com.whatsapp"))
        assertTrue(NotificationFeed.isMessagingApp("com.whatsapp.beta"))
        assertFalse(NotificationFeed.isMessagingApp("com.whatsappBusiness"))
        assertFalse(NotificationFeed.isMessagingApp("com.whatsappX"))
        assertFalse(NotificationFeed.isMessagingApp("com.google.android.youtube"))
        assertFalse(NotificationFeed.isMessagingApp(null))
    }

    @Test
    fun `parked when no fix or stale fix`() {
        assertTrue(NotificationFeed.isParked(lastLocationEpochMs = null, now = 1000L))
        assertTrue(NotificationFeed.isParked(lastLocationEpochMs = 0L, now = 61_000L))
        assertFalse(NotificationFeed.isParked(lastLocationEpochMs = 30_000L, now = 60_000L))
    }

    @Test
    fun `rows are filtered and sorted newest first`() {
        val rows = NotificationFeed.buildRows(
            items = listOf(
                NotificationFeed.Item("com.whatsapp", "Ali", "Salam", 200L),
                NotificationFeed.Item("com.google.android.youtube", "Video", "Up", 300L),
                NotificationFeed.Item("com.whatsapp", "", "  ", 400L),
                NotificationFeed.Item("com.whatsapp", "Sara", "Coucou", 100L),
            ),
            appLabel = { "App" },
            openable = { true },
        )
        assertEquals(listOf(200L, 100L), rows.map { it.postedAt })
        assertEquals(listOf("Salam", "Coucou"), rows.map { it.text })
    }

    @Test
    fun `stale fix counts as parked but a fresh one does not`() {
        // A fix older than maxAge means the car has been parked long enough
        // (phone moved away or turned off); anything fresher means driving.
        assertTrue(NotificationFeed.isParked(lastLocationEpochMs = 0L, now = 60_001L, maxAgeMs = 60_000L))
        assertFalse(NotificationFeed.isParked(lastLocationEpochMs = 0L, now = 60_000L, maxAgeMs = 60_000L))
    }

    @Test
    fun `read aloud picks new WhatsApp rows oldest first only`() {
        val rows = listOf(
            NotificationFeed.Row("com.whatsapp", "WhatsApp", "Newer", "Two", 30L),
            NotificationFeed.Row("org.telegram.messenger", "Telegram", "No", "Skip", 20L),
            NotificationFeed.Row("com.whatsapp", "WhatsApp", "Old", "Skip", 10L),
            NotificationFeed.Row("com.whatsapp.beta", "WhatsApp", "Older", "One", 25L),
        )
        assertEquals(
            listOf("Older: One", "Newer: Two"),
            NotificationFeed.readAloudTexts(rows, lastSpokenAt = 10L),
        )
    }

    private fun rows(n: Int) = (1..n).map {
        NotificationFeed.Row("com.whatsapp", "WhatsApp", "Title $it", "Text $it", it.toLong())
    }

    @Test
    fun `card hidden when no rows`() {
        val view = NotificationFeed.cardView(emptyList(), parked = true)
        assertFalse(view.visible)
        assertEquals(0, view.count)
        assertFalse(view.driving)
    }

    @Test
    fun `card shows up to three rows plus full unread count when parked`() {
        val view = NotificationFeed.cardView(rows(5), parked = true)
        assertTrue(view.visible)
        assertFalse(view.driving)
        assertEquals(5, view.count)
        assertEquals(3, view.rows.size)
        assertEquals("Title 1", view.rows.first().title)
    }

    @Test
    fun `card collapses to a driving pill with count and no content`() {
        val view = NotificationFeed.cardView(rows(4), parked = false)
        assertTrue(view.visible)
        assertTrue(view.driving)
        assertEquals(4, view.count)
        assertTrue(view.rows.isEmpty())
        assertEquals(0, NotificationFeed.cardView(rows(4), parked = true, maxRows = 0).rows.size)
    }
}