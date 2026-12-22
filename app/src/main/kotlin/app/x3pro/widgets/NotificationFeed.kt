package app.x3pro.widgets

import app.x3pro.R

/**
 * Phase 3.1 of docs/INTERN_ROADMAP.md: the car's notification feed.
 *
 * Privacy: this reads only what the app is already entitled to through the
 * notification-listener permission the user explicitly granted for now
 * playing (see [MediaListenerService]). Content is filtered to messaging apps
 * only (see [isMessagingApp]), shown only when the user turned the feature on
 * in settings (off by default) and while the car is stationary (see
 * [isParked]). Nothing here is ever written to disk or sent to the diagnostic
 * bundle.
 */
object NotificationFeed {

    /** Pref key: the user explicitly opted in (default off). */
    const val PREF_KEY = "car_notifications"

    /** Pref key: speak new WhatsApp messages while parked (default off). */
    const val READ_ALOUD_PREF_KEY = "car_read_aloud"

    /** One notification row as the car screen shows it. */
    data class Row(
        val pkg: String,
        val appLabel: String,
        val title: String,
        val text: String,
        val postedAt: Long,
        /** Opens the source app when tapped (null when it can't be resolved). */
        val canOpen: Boolean = false,
    )

    /**
     * Messaging apps whose notifications are allowed through. Deliberately a
     * short list: everything else stays out of the car screen even with the
     * feature on. WhatsApp is here so Phase 3.2 read-aloud has a source.
     */
    private val MESSAGING_PACKAGES = setOf(
        "com.whatsapp",
        "org.thoughtcrime.securesms",
        "com.facebook.orca",
        "org.telegram.messenger",
        "com.facebook.mlite",
    )

    /** True when [pkg] is on the messaging list above (or a sub-package of it). */
    fun isMessagingApp(pkg: String?): Boolean {
        val p = pkg ?: return false
        return MESSAGING_PACKAGES.any { p == it || p.startsWith("$it.") }
    }

    /**
     * Parked-only gate for the car side. The phone is the moving party:
     * a fresh GPS fix above walking speed means driving; no location or a
     * stale one means parked. The car itself has no motion sensors, so GPS
     * is the only signal available.
     */
    fun isParked(
        lastLocationEpochMs: Long?,
        now: Long = System.currentTimeMillis(),
        maxAgeMs: Long = 60_000L,
    ): Boolean {
        val t = lastLocationEpochMs ?: return true
        return now - t > maxAgeMs
    }

    /**
     * Builds the feed rows from a notification-listener snapshot. Pure: the
     * caller passes the rows in, so the privacy filter is unit-testable
     * without any Android classes.
     */
    fun buildRows(
        items: List<Item>,
        appLabel: (String) -> String,
        openable: (String) -> Boolean,
    ): List<Row> = items.asSequence()
        .filter { isMessagingApp(it.pkg) }
        .filter { it.title.isNotBlank() || it.text.isNotBlank() }
        .sortedByDescending { it.postedAt }
        .map {
            Row(
                pkg = it.pkg,
                appLabel = appLabel(it.pkg),
                title = it.title,
                text = it.text,
                postedAt = it.postedAt,
                canOpen = openable(it.pkg),
            )
        }
        .toList()

    /**
     * How the car notification card renders right now (v1.4.1). Empty feed =
     * no card at all; driving = compact "N messages" pill only (content stays
     * off the screen); parked = up to [maxRows] rows plus the unread count.
     */
    data class CardView(
        val visible: Boolean,
        val driving: Boolean,
        val count: Int,
        val rows: List<Row>,
    )

    fun cardView(rows: List<Row>, parked: Boolean, maxRows: Int = 3): CardView = when {
        rows.isEmpty() -> CardView(visible = false, driving = false, count = 0, rows = emptyList())
        !parked -> CardView(visible = true, driving = true, count = rows.size, rows = emptyList())
        else -> CardView(
            visible = true,
            driving = false,
            count = rows.size,
            rows = rows.take(maxRows.coerceAtLeast(0)),
        )
    }

    /** New WhatsApp texts to speak, oldest first, after [lastSpokenAt]. */
    fun readAloudTexts(rows: List<Row>, lastSpokenAt: Long): List<String> = rows.asSequence()
        .filter { it.pkg == "com.whatsapp" || it.pkg.startsWith("com.whatsapp.") }
        .filter { it.postedAt > lastSpokenAt }
        .sortedBy { it.postedAt }
        .map { listOf(it.title, it.text).filter { part -> part.isNotBlank() }.joinToString(": ") }
        .filter { it.isNotBlank() }
        .toList()

    /** A notification row as handed in by the listener (a raw StatusBarNotification is never stored). */
    data class Item(val pkg: String, val title: String, val text: String, val postedAt: Long)
}