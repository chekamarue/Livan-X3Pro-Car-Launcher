package app.x3pro.diagnostics

import android.content.Context
import android.location.Location

/**
 * Records one drive: distance/duration/average and max speed between when
 * the phone was attached and when the session ended, accumulated from the
 * GPS fixes [app.x3pro.link.CarFeatures] already collects (no second
 * listener). A trip ends when the session ends; the totals stay visible on
 * the car home screen and in the log until the next session starts.
 */
object TripLogger {

    /** Distance in metres, duration in ms, avg/max speed in km/h. Zero when no trip ran. */
    data class Trip(
        val distanceM: Long = 0,
        val durationMs: Long = 0,
        val avgKmh: Float = 0f,
        val maxKmh: Float = 0f,
    ) {
        val hasData: Boolean get() = distanceM > 0 || durationMs > 0
    }

    @Volatile private var distanceM = 0L
    @Volatile private var maxKmh = 0f
    @Volatile private var startedAt = 0L
    @Volatile private var endedAt = 0L
    private var lastFix: Location? = null

    /** Accumulates [loc] into the current trip. Call once per GPS fix while a session runs. */
    @Synchronized
    fun onLocation(loc: Location) {
        if (loc.hasAccuracy() && loc.accuracy > 50) return // junk fix
        val prev = lastFix
        lastFix = loc
        if (prev != null && prev.distanceTo(loc) < 1000 && loc.time > prev.time) {
            distanceM += prev.distanceTo(loc).toLong()
        }
        // Location.speed is m/s; treat stationary noise as zero.
        val kmh = if (loc.hasSpeed()) loc.speed * 3.6f else 0f
        if (kmh < 1.5f) return
        if (kmh > maxKmh) maxKmh = kmh
    }

    /** Starts a fresh trip. Call when a car session starts. */
    @Synchronized
    fun start(context: Context) {
        distanceM = 0
        maxKmh = 0f
        startedAt = System.currentTimeMillis()
        endedAt = 0
        lastFix = null
        DiagnosticLogger(context, "trip").log("trip started")
    }

    /** Ends the trip (if one is running) and logs the totals. Call when the session ends. */
    @Synchronized
    fun end(context: Context): Trip {
        if (startedAt == 0L) return summary()
        endedAt = System.currentTimeMillis()
        val trip = summary()
        DiagnosticLogger(context, "trip").log(
            "trip ended: ${"%.1f".format(trip.distanceM / 1000.0)} km in ${trip.durationMs / 60000} min, " +
                "avg ${"%.0f".format(trip.avgKmh)} km/h, max ${"%.0f".format(trip.maxKmh)} km/h"
        )
        // Reset so a second end() (session end + app teardown) can't log the
        // same trip again, and summary() no longer reports it as current.
        startedAt = 0L
        endedAt = 0L
        return trip
    }

    @Synchronized
    fun summary(): Trip {
        val end = if (endedAt > 0) endedAt else System.currentTimeMillis()
        val duration = if (startedAt > 0) end - startedAt else 0L
        val hours = duration / 3_600_000.0
        val avgKmh = if (hours > 0) (distanceM / 1000.0) / hours else 0f
        return Trip(distanceM, duration, avgKmh.toFloat(), maxKmh)
    }
}