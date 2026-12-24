package app.x3pro.prayer

import android.content.Context
import androidx.preference.PreferenceManager
import java.util.Calendar
import java.util.TimeZone

/**
 * Prayer-times preferences + today lookup. Uses the last known GPS
 * position (same source as the weather/clock widgets) and the device
 * timezone; off by default until the user opts in from Settings.
 */
object PrayerPrefs {
    const val ENABLED_KEY = "prayer_enabled"
    const val METHOD_KEY = "prayer_method"
    const val ASR_FACTOR_KEY = "prayer_asr_factor" // 1 = Shafi, 2 = Hanafi

    fun enabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(ENABLED_KEY, false)

    fun methodKey(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getString(METHOD_KEY, "mwl") ?: "mwl"

    fun asrFactor(context: Context): Int =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getInt(ASR_FACTOR_KEY, 1).coerceIn(1, 2)

    /** Today's times for [lat]/[lon], or null when no position is available. */
    fun today(context: Context, lat: Double, lon: Double): PrayerResult {
        val now = Calendar.getInstance()
        val tz = TimeZone.getDefault()
        val offsetHours = tz.getOffset(now.timeInMillis).toDouble() / 3_600_000.0
        return PrayerTimes.compute(
            now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH),
            lat, lon, 0.0, offsetHours,
            PrayerMethods.params(methodKey(context)), asrFactor(context),
        )
    }
}
