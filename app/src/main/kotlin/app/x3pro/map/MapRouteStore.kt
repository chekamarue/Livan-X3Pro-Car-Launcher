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
    /** Valhalla maneuver type ("turn", "arrive", "depart", ...) and modifier ("left", "slight right", ...). */
    val type: String = "",
    val modifier: String = "",
    /** Spoken cues for this maneuver (in order); each fires once within its lead distance. */
    val voiceCues: List<VoiceCue> = emptyList(),
    /** Speed limit of the road entered at this maneuver, when Valhalla reports one. */
    val speedLimitKmh: Int? = null,
)

/** A spoken cue: say [announcement] when the car is [leadMeters] from the maneuver. */
data class VoiceCue(val announcement: String, val leadMeters: Double)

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

/**
 * Route progress: remaining distance/time and ETA from the maneuver pointer
 * and the polyline snap. Step `distanceMeters` is the segment length from
 * that maneuver to the next, so remaining distance is the straight line to
 * the next maneuver plus the remaining segments. Pure math, unit-testable.
 */
object RouteProgress {
    fun remainingDistanceMeters(route: RoutePreview, fromIndex: Int, car: Point): Double {
        val idx = fromIndex.coerceIn(0, route.steps.lastIndex.coerceAtLeast(0))
        if (route.steps.isEmpty()) return RouteStepTracker.distanceMeters(car, route.destination)
        val toManeuver = RouteStepTracker.distanceMeters(car, route.steps[idx].location)
        val segments = route.steps.drop(idx).sumOf { it.distanceMeters }
        return toManeuver + segments
    }

    /** Linear scaling from the route's total duration -- good enough between reroutes. */
    fun remainingSeconds(route: RoutePreview, remainingMeters: Double): Double =
        if (route.distanceMeters > 0) route.durationSeconds * (remainingMeters / route.distanceMeters) else 0.0

    fun etaMillis(route: RoutePreview, remainingMeters: Double, nowMillis: Long): Long =
        nowMillis + (remainingSeconds(route, remainingMeters) * 1000).toLong()

    /** Glanceable duration: "12 min", "1 h 05 min". */
    fun formatDuration(seconds: Double): String {
        val mins = (seconds / 60).toInt().coerceAtLeast(0)
        return if (mins < 60) "$mins min"
        else "${mins / 60} h ${"%02d".format(mins % 60)} min"
    }

    /** Glanceable distance: "340 m", "12.3 km". */
    fun formatDistance(meters: Double): String =
        if (meters < 950) "${meters.toInt()} m" else String.format(java.util.Locale.US, "%.1f km", meters / 1000.0)
}

/**
 * Snaps a GPS fix onto the route polyline (closest point on any segment, in a
 * local equirectangular projection around the car). Drives off-route
 * detection and the traveled/remaining split.
 */
object RouteSnapper {
    data class Snap(val distanceMeters: Double, val alongMeters: Double, val point: Point)

    fun snap(geometry: LineString, car: Point): Snap? {
        val pts = geometry.coordinates()
        if (pts.size < 2) return null
        val cosLat = cos(Math.toRadians(car.latitude()))
        fun x(p: Point) = (p.longitude() - car.longitude()) * 111_320.0 * cosLat
        fun y(p: Point) = (p.latitude() - car.latitude()) * 110_540.0
        var bestDist = Double.MAX_VALUE
        var bestAlong = 0.0
        var bestPoint = pts.first()
        var along = 0.0
        for (i in 0 until pts.size - 1) {
            val ax = x(pts[i]); val ay = y(pts[i])
            val bx = x(pts[i + 1]); val by = y(pts[i + 1])
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + t * dx; val py = ay + t * dy
            val dist = sqrt(px * px + py * py)
            if (dist < bestDist) {
                bestDist = dist
                bestAlong = along + t * sqrt(len2)
                bestPoint = Point.fromLngLat(
                    pts[i].longitude() + (pts[i + 1].longitude() - pts[i].longitude()) * t,
                    pts[i].latitude() + (pts[i + 1].latitude() - pts[i].latitude()) * t,
                )
            }
            along += sqrt(len2)
        }
        return Snap(bestDist, bestAlong, bestPoint)
    }

    /** Sub-polyline from the route start to the snap point (traveled part). */
    fun traveledGeometry(geometry: LineString, snap: Snap): LineString? {
        val pts = geometry.coordinates()
        if (pts.size < 2) return null
        val out = mutableListOf<Point>()
        var along = 0.0
        for (i in 0 until pts.size - 1) {
            out += pts[i]
            val seg = distanceMeters(pts[i], pts[i + 1])
            if (along + seg >= snap.alongMeters) {
                out += snap.point
                return LineString.fromLngLats(out)
            }
            along += seg
        }
        return LineString.fromLngLats(pts)
    }

    private fun distanceMeters(a: Point, b: Point): Double = RouteStepTracker.distanceMeters(a, b)
}

/** Arrow glyph for a Valhalla maneuver type/modifier, shown before the banner text. */
object ManeuverGlyph {
    fun forStep(step: RouteStep): String = when (step.type) {
        "arrive" -> "⬤"
        "depart" -> "↑"
        "turn", "merge", "on ramp", "off ramp", "roundabout", "rotary" -> when (step.modifier) {
            "left" -> "↰"
            "right" -> "↱"
            "slight left" -> "↖"
            "slight right" -> "↗"
            "sharp left" -> "↩"
            "sharp right" -> "↪"
            "straight" -> "↑"
            else -> "→"
        }
        "continue", "keep" -> when (step.modifier) {
            "left" -> "↖"
            "right" -> "↗"
            else -> "↑"
        }
        else -> "→"
    }
}

/**
 * Last destinations the driver actually routed to, shown in the picker so a
 * repeat trip is one tap. Persisted (dedicated prefs file, like IPTV recents)
 * so it survives process death; the route itself deliberately does not.
 */
object DestinationHistory {
    private const val PREFS = "map_history"
    private const val KEY_PLACES = "recent"
    const val MAX = 5

    /** New pick first, exact-name duplicates dropped, capped at [MAX]. */
    fun trimmed(existing: List<Place>, picked: Place): List<Place> =
        (listOf(picked) + existing.filter { it.name != picked.name }).take(MAX)

    fun load(context: android.content.Context): List<Place> {
        val raw = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .getString(KEY_PLACES, "[]").orEmpty()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"))
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: android.content.Context, picked: Place) {
        val arr = org.json.JSONArray()
        trimmed(load(context), picked).forEach {
            arr.put(org.json.JSONObject().put("name", it.name).put("lat", it.latitude).put("lon", it.longitude))
        }
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putString(KEY_PLACES, arr.toString()).apply()
    }
}

object MapRouteStore {
    @Volatile
    var route: RoutePreview? = null
        private set

    /** Alternative routes for the same destination, in Valhalla's ranking order. */
    @Volatile
    var alternatives: List<RoutePreview> = emptyList()
        private set

    /** Bumped on every set/select so an open presentation resets its maneuver pointer. */
    @Volatile
    var generation: Int = 0
        private set

    fun set(preview: RoutePreview?) {
        route = preview
        alternatives = emptyList()
        generation++
    }

    fun setAlternatives(routes: List<RoutePreview>) {
        alternatives = routes
        route = routes.firstOrNull()
        generation++
    }

    fun select(index: Int) {
        val picked = alternatives.getOrNull(index) ?: return
        route = picked
        generation++
    }
}
