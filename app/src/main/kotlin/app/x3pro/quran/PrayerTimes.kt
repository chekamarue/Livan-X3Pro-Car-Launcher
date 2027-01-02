package app.x3pro.quran

import android.content.Context
import androidx.preference.PreferenceManager
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Prayer times (v1.18.0), dashboard widget + Settings choice of method.
 *
 * Standard astronomical formulas (sun declination + hour angle), no network
 * and no dependency. All times are computed for the device's time zone from
 * the caller's lat/lon/clock; a location is required -- without a GPS fix the
 * widget simply hides its row.
 */
enum class PrayerMethod(val value: String, val fajrAngle: Double, val ishaAngle: Double, val ishaMinutes: Int) {
    /** Muslim World League: 18° / 17°. Default. */
    MWL("mwl", 18.0, 17.0, 0),

    /** Egyptian General Authority: 19.5° / 17.5°. */
    EGYPTIAN("egyptian", 19.5, 17.5, 0),

    /** University of Islamic Sciences, Karachi: 18° / 18°. */
    KARACHI("karachi", 18.0, 18.0, 0),

    /** ISNA: 15° / 15°. */
    ISNA("isna", 15.0, 15.0, 0),

    /** Umm al-Qura: 18.5°, Isha 90 min after Maghrib. */
    UMM_AL_QURA("umm_al_qura", 18.5, 0.0, 90),
    ;

    companion object {
        const val PREF_KEY = "prayer_method"

        fun current(context: Context): PrayerMethod =
            PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_KEY, null)
                ?.let { v -> entries.firstOrNull { it.value == v } }
                ?: MWL
    }
}

/** One prayer and its wall-clock time (epoch ms, device time zone). */
data class Prayer(val name: PrayerName, val atMillis: Long)

enum class PrayerName { FAJR, DHUHR, ASR, MAGHRIB, ISHA }

data class PrayerTimes(val prayers: List<Prayer>) {
    /**
     * The next prayer strictly after [now] as an absolute time. When today's
     * list is done, the first prayer is returned shifted to the next day, so
     * callers can format it without doing wrap-around themselves.
     */
    fun next(now: Long): Prayer? = prayers.firstOrNull { it.atMillis > now }
        ?: prayers.firstOrNull()?.let { it.copy(atMillis = it.atMillis + DAY_MS) }

    /** Minutes remaining until [next], or null when the list is empty. */
    fun minutesToNext(now: Long): Int? {
        val n = next(now) ?: return null
        return ((n.atMillis - now + 59_999) / 60_000).toInt()
    }

    companion object {
        const val DAY_MS = 86_400_000L
    }
}

/**
 * Computes today's prayer times for [lat]/[lon]. Times are in the caller's
 * system time zone (the device is in the driver's country).
 */
object PrayerCalc {

    fun forDay(lat: Double, lon: Double, method: PrayerMethod, day: Calendar = Calendar.getInstance()): PrayerTimes {
        val cal = day.clone() as Calendar
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val tzOffsetHours = cal.timeZone.getOffset(cal.timeInMillis) / 3_600_000.0

        val g = (357.529 + 0.98560028 * dayOfYear) % 360.0                // mean anomaly
        val q = (280.459 + 0.98564736 * dayOfYear) % 360.0                // mean longitude
        val l = (q + 1.915 * sin(Math.toRadians(g)) + 0.020 * sin(Math.toRadians(2 * g)) + 360.0) % 360.0
        val decl = asin(sin(Math.toRadians(23.439)) * sin(Math.toRadians(l)))
        // Right ascension needs the cos(obliquity) factor; without it the
        // equation of time comes out ~52 min too negative (wrong solar noon).
        val ra = atan2(cos(Math.toRadians(23.439)) * sin(Math.toRadians(l)), cos(Math.toRadians(l)))
        // Signed: the equation of time swings about +/-15 min, so wrapping at
        // 24 h would throw the transit half an hour off around the extremes.
        val eqt = normalizeSignedHours(q / 15.0 - Math.toDegrees(ra) / 15.0)

        // Solar transit (Dhuhr) in UTC hours, then to local fractional hours.
        val transitUtc = 12.0 - lon / 15.0 - eqt
        // Kept in UTC: an hour angle is UTC hours after 00:00 UTC, whereas the
        // device-timezone calendar hands back *local* midnight.
        val transitLocal = transitUtc + tzOffsetHours

        fun hoursToMillis(h: Double): Long {
            // cal.timeInMillis is local midnight (tzOffsetHours before 00:00
            // UTC), so anchor both clocks on the same instant instead.
            val localMidnight = cal.timeInMillis
            val utcMidnight = localMidnight - (tzOffsetHours * 3_600_000.0).toLong()
            return utcMidnight + (h * 3_600_000.0).toLong()
        }

        fun timeForAngle(angleDeg: Double): Double {
            // Hour angle for a given depression angle; NaN => sun never reaches it.
            val d = Math.toRadians(decl)
            val phi = Math.toRadians(lat)
            val cosH = (sin(Math.toRadians(-angleDeg)) - sin(phi) * sin(d)) / (cos(phi) * cos(d))
            if (cosH > 1.0 || cosH < -1.0) return Double.NaN
            val h = Math.toDegrees(acos(cosH)) / 15.0
            return h
        }

        val fajrH = transitLocal - timeForAngle(method.fajrAngle)
        val sunriseH = transitLocal - timeForAngle(0.833)
        val dhuhrH = transitLocal + 1.0 / 60.0 // a minute after transit
        // Asr: shadow length = shadow factor + tan(|lat - decl|)
        val shadowFactor = 1.0
        val asrAngle = -Math.toDegrees(
            atan2(
                1.0,
                shadowFactor + tan(Math.toRadians(abs(lat - Math.toDegrees(decl)))),
            ),
        )
        val asrH = transitLocal + timeForAngle(asrAngle)
        val maghribH = transitLocal + timeForAngle(0.833)
        val ishaH = if (method.ishaMinutes > 0) maghribH + method.ishaMinutes / 60.0 else transitLocal + timeForAngle(method.ishaAngle)

        val list = listOf(
            PrayerName.FAJR to fajrH,
            PrayerName.DHUHR to dhuhrH,
            PrayerName.ASR to asrH,
            PrayerName.MAGHRIB to maghribH,
            PrayerName.ISHA to ishaH,
        ).filter { !it.second.isNaN() }
            .map { (name, h) -> Prayer(name, hoursToMillis(h)) }

        return PrayerTimes(list)
    }

    /** Normalizes to [0,24). */
    private fun normalizeHours(h: Double): Double {
        var v = h % 24.0
        if (v < 0) v += 24.0
        return v
    }

    /** Normalizes to [-12,12): equation of time is a small signed offset. */
    private fun normalizeSignedHours(h: Double): Double {
        var v = h % 24.0
        if (v >= 12.0) v -= 24.0
        if (v < -12.0) v += 24.0
        return v
    }
}

/** Display name resource for the dashboard card. */
fun prayerNameRes(name: PrayerName): Int = when (name) {
    PrayerName.FAJR -> app.x3pro.R.string.prayer_fajr
    PrayerName.DHUHR -> app.x3pro.R.string.prayer_dhuhr
    PrayerName.ASR -> app.x3pro.R.string.prayer_asr
    PrayerName.MAGHRIB -> app.x3pro.R.string.prayer_maghrib
    PrayerName.ISHA -> app.x3pro.R.string.prayer_isha
}
