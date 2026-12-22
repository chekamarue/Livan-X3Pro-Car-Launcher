package app.x3pro.widgets

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.preference.PreferenceManager

/** In-memory navigation hint taken from the live Maps/Waze notification. */
object NavHint {
    const val PREF_KEY = "car_nav_card"
    private val PACKAGES = setOf("com.google.android.apps.maps", "com.waze")

    data class Snapshot(
        val packageName: String,
        val appLabel: String,
        val title: String,
        val detail: String?,
    )

    @Volatile private var current: Snapshot? = null

    fun enabled(context: android.content.Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_KEY, false)

    fun snapshot(): Snapshot? = current
    fun clear() { current = null }
    fun update(snapshot: Snapshot?) { current = snapshot }

    fun fromStatusBar(sbn: StatusBarNotification?, appLabel: (String) -> String): Snapshot? {
        if (sbn == null) return null
        val pkg = sbn.packageName ?: return null
        if (pkg !in PACKAGES) return null
        val notification = sbn.notification ?: return null
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) == 0) return null
        val category = notification.category
        if (category != Notification.CATEGORY_NAVIGATION && category != Notification.CATEGORY_TRANSPORT) return null
        val extras = notification.extras ?: return null
        val title = firstText(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString(),
        ) ?: return null
        val detail = firstText(
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
        )
        return Snapshot(pkg, appLabel(pkg), title.trim(), detail?.trim()?.takeIf { it.isNotBlank() })
    }

    private fun firstText(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }
}
