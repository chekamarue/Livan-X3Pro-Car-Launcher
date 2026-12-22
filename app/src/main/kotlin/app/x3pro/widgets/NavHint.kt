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

    data class Raw(
        val packageName: String,
        val ongoing: Boolean,
        val category: String?,
        val title: String?,
        val titleBig: String? = null,
        val text: String? = null,
        val bigText: String? = null,
        val subText: String? = null,
    )

    @Volatile private var current: Snapshot? = null

    fun enabled(context: android.content.Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_KEY, false)

    fun snapshot(): Snapshot? = current
    fun clear() { current = null }
    fun update(snapshot: Snapshot?) { current = snapshot }

    fun fromStatusBar(sbn: StatusBarNotification?, appLabel: (String) -> String): Snapshot? {
        if (sbn == null) return null
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null
        return fromRaw(
            Raw(
                packageName = sbn.packageName ?: return null,
                ongoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0,
                category = notification.category,
                title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                titleBig = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString(),
                text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            ),
            appLabel,
        )
    }

    internal fun fromRaw(raw: Raw, appLabel: (String) -> String): Snapshot? {
        if (raw.packageName !in PACKAGES) return null
        if (!raw.ongoing) return null
        if (raw.category != Notification.CATEGORY_NAVIGATION && raw.category != Notification.CATEGORY_TRANSPORT) return null
        val title = firstText(raw.title, raw.titleBig) ?: return null
        val detail = firstText(raw.text, raw.bigText, raw.subText)
        return Snapshot(raw.packageName, appLabel(raw.packageName), title.trim(), detail?.trim()?.takeIf { it.isNotBlank() })
    }

    private fun firstText(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }
}
