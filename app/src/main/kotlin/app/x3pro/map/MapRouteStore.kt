package app.x3pro.map

import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The route preview shown on the car map (stage 2). Destination chosen on the
 * phone side; the car presentation rebuilds (session restarts, map tile
 * reopened) and must keep showing the same route, so the destination and its
 * decoded geometry live here process-wide instead of in the presentation.
 *
 * The route lives until a new destination is picked; it survives session
 * restarts on purpose, so reopening the map tile after a reconnect shows the
 * same preview.
 */
data class RoutePreview(
    val name: String,
    val destination: Point,
    val geometry: LineString,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val steps: List<RouteStep> = emptyList(),
)

/** One Valhalla maneuver: the text shown on the car banner and where it happens. */
data class RouteStep(
    val instruction: String,
    val location: Point,
    val distanceMeters: Double,
)

/**
 * Turn-by-turn scaffold (stage 3): which maneuver is next. Pure math so it is
 * unit-testable. The reference SDK snaps the car to the route line and
 * interpolates progress; this pointer advances once a maneuver is passed and
 * never moves back.
 */
object RouteStepTracker {
    const val PASSED_RADIUS_METERS = 25.0

    fun nextIndex(steps: List<RouteStep>, lat: Double, lon: Double, from: Int): Int {
        if (steps.size < 2) return 0
        var i = from.coerceIn(1, steps.size - 1)
        val here = Point.fromLngLat(lon, lat)
        while (i < steps.size - 1 && passed(steps[i], steps[i + 1], here)) i++
        return i
    }

    /**
     * A maneuver is passed once the car is within the pass radius, or once the
     * next one is nearer -- the latter lets a presentation rebuilt mid-route
     * (reconnect, tile reopened) catch up instead of showing a stale turn.
     * shortcut: the nearer-next test misjudges hairpin/U-shaped routes, swap
     * for route-snapping when off-route detection gets ported.
     */
    internal fun passed(current: RouteStep, next: RouteStep, here: Point): Boolean =
        distanceMeters(current.location, here) < PASSED_RADIUS_METERS ||
            distanceMeters(next.location, here) < distanceMeters(current.location, here)

    /** Haversine; ~1% precision is plenty for a 25 m pass radius. */
    internal fun distanceMeters(a: Point, b: Point): Double {
        val dLat = Math.toRadians(b.latitude() - a.latitude())
        val dLon = Math.toRadians(b.longitude() - a.longitude())
        val s = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.latitude())) * cos(Math.toRadians(b.latitude())) * sin(dLon / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(s))
    }
}

object MapRouteStore {
    @Volatile
    var route: RoutePreview? = null
        private set

    fun set(preview: RoutePreview?) {
        route = preview
    }
}