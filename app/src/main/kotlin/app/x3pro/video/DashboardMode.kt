package app.x3pro.video

import android.location.Location
import androidx.preference.PreferenceManager

/**
 * Pure driving/parked state for the car home.
 *
 * Rules for the optional mode-aware layout:
 * - driving once speed is above 15 km/h
 * - stay driving until speed has been below 8 km/h for 5 s
 * - parked when speed is ~0 for 30 s or the last fix is older than 60 s
 * - otherwise unknown, which keeps the full home layout
 */
object DashboardMode {
    const val PREF_KEY = "car_mode_aware"
    private const val DRIVING_ENTER_KMH = 15f
    private const val DRIVING_EXIT_KMH = 8f
    private const val DRIVING_HOLD_MS = 5_000L
    private const val PARKED_STILL_MS = 30_000L
    private const val FIX_STALE_MS = 60_000L

    enum class State { UNKNOWN, PARKED, DRIVING }

    data class Sample(
        val speedKmh: Float?,
        val fixTimeMs: Long?,
        val nowMs: Long,
        val wasDriving: Boolean = false,
        val belowDrivingSinceMs: Long? = null,
        val stillSinceMs: Long? = null,
    )

    data class Decision(
        val state: State,
        val belowDrivingSinceMs: Long?,
        val stillSinceMs: Long?,
    )

    fun enabled(context: android.content.Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_KEY, false)

    fun sample(location: Location?, nowMs: Long = System.currentTimeMillis(), wasDriving: Boolean = false, belowDrivingSinceMs: Long? = null, stillSinceMs: Long? = null): Sample =
        Sample(
            speedKmh = location?.takeIf { it.hasSpeed() }?.speed?.times(3.6f),
            fixTimeMs = location?.time,
            nowMs = nowMs,
            wasDriving = wasDriving,
            belowDrivingSinceMs = belowDrivingSinceMs,
            stillSinceMs = stillSinceMs,
        )

    fun decide(sample: Sample): Decision {
        val speed = sample.speedKmh
        val freshFix = sample.fixTimeMs?.let { sample.nowMs - it <= FIX_STALE_MS } == true
        val almostStill = speed != null && speed < 1.5f

        if (speed != null && speed > DRIVING_ENTER_KMH) {
            return Decision(State.DRIVING, belowDrivingSinceMs = null, stillSinceMs = null)
        }

        if (sample.wasDriving) {
            val belowSince = if (speed != null && speed < DRIVING_EXIT_KMH) {
                sample.belowDrivingSinceMs ?: sample.nowMs
            } else {
                null
            }
            if (belowSince == null || sample.nowMs - belowSince < DRIVING_HOLD_MS) {
                return Decision(State.DRIVING, belowDrivingSinceMs = belowSince, stillSinceMs = null)
            }
        }

        if (!freshFix) {
            return Decision(State.PARKED, belowDrivingSinceMs = null, stillSinceMs = null)
        }

        val stillSince = if (almostStill) sample.stillSinceMs ?: sample.nowMs else null
        if (stillSince != null && sample.nowMs - stillSince >= PARKED_STILL_MS) {
            return Decision(State.PARKED, belowDrivingSinceMs = null, stillSinceMs = stillSince)
        }

        return Decision(State.UNKNOWN, belowDrivingSinceMs = null, stillSinceMs = stillSince)
    }
}
