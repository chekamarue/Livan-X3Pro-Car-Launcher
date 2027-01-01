package app.x3pro.map

import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Valhalla port: OSRM step parse (type/modifier, voice cues, speed), the
 * maneuver pointer's advance rule, route progress, and polyline snapping.
 * Snap-to-route now drives off-route detection; this covers what this app
 * actually does.
 *
 * The JSON is built into local vals (not one deep nesting) so the response
 * shape stays readable and parenthesis-balanced by construction.
 */
class RouteStepTrackerTest {

    @Test
    fun `parses maneuvers from the live osrm leg shape`() {
        // Distilled from a real valhalla1.openstreetmap.de response: legs[0].steps[]
        // with maneuver.instruction / location [lon,lat] / step distance.
        val step1 = JSONObject().put("distance", 80.0).put(
            "maneuver",
            JSONObject().put("instruction", "Drive east.")
                .put("location", JSONArray().put(2.352183).put(48.856193)),
        )
        val step2 = JSONObject().put("distance", 77.0).put(
            "maneuver",
            JSONObject().put("instruction", "Turn right onto Rue de Lobau.")
                .put("location", JSONArray().put(2.353213).put(48.855949)),
        )
        val leg = JSONObject().put("steps", JSONArray().put(step1).put(step2))
        val routeObject = JSONObject()
            .put("geometry", "o`~d|AocqnC_r`@~unB")
            .put("distance", 6543.2)
            .put("duration", 721.5)
            .put("legs", JSONArray().put(leg))
        val response = JSONObject().put("routes", JSONArray().put(routeObject))

        val route = ValhallaRoute.parseRoute(response, Point.fromLngLat(2.2950, 48.8738))
        assertEquals(2, route.steps.size)
        assertEquals("Turn right onto Rue de Lobau.", route.steps[1].instruction)
        // GeoJSON order is [lon, lat] -- must not come back swapped.
        assertEquals(2.353213, route.steps[1].location.longitude(), 1e-6)
        assertEquals(48.855949, route.steps[1].location.latitude(), 1e-6)
        assertEquals(77.0, route.steps[1].distanceMeters, 1e-6)
    }

    @Test
    fun `steps without a usable instruction are skipped`() {
        val blankInstruction = JSONObject().put(
            "maneuver",
            JSONObject().put("instruction", "  ").put("location", JSONArray().put(2.0).put(48.0)),
        )
        val noLocation = JSONObject().put("maneuver", JSONObject().put("instruction", "No location"))
        val leg = JSONObject().put("steps", JSONArray().put(blankInstruction).put(noLocation))
        val routeObject = JSONObject()
            .put("geometry", "o`~d|AocqnC_r`@~unB")
            .put("legs", JSONArray().put(leg))
        val response = JSONObject().put("routes", JSONArray().put(routeObject))

        val route = ValhallaRoute.parseRoute(response, Point.fromLngLat(0.0, 0.0))
        assertEquals(0, route.steps.size)
    }

    @Test
    fun `pointer starts at the first real maneuver and stays until passed`() {
        val steps = listOf(
            stepAt(48.8566, 2.3522, "Drive east."),
            stepAt(48.855949, 2.353213, "Turn right onto Rue de Lobau."),
            stepAt(48.855849, 2.353158, "Turn left."),
        )
        // Departure point: nowhere near step 1 yet -> index 1.
        assertEquals(1, RouteStepTracker.nextIndex(steps, 48.8566, 2.3522, 0))
        // ~39 m short of the turn (outside the pass radius) -> stays on 1.
        assertEquals(1, RouteStepTracker.nextIndex(steps, 48.856300, 2.353213, 1))
        // Inside the 25 m pass radius of step 1 -> advances to 2.
        assertEquals(2, RouteStepTracker.nextIndex(steps, 48.855949, 2.353213, 1))
    }

    @Test
    fun `pointer never moves back`() {
        val steps = listOf(
            stepAt(48.8566, 2.3522, "Drive east."),
            stepAt(48.855949, 2.353213, "Turn right."),
            stepAt(48.855849, 2.353158, "Turn left."),
        )
        // At step 2 already, then a fix back near step 1: stays at 2.
        assertEquals(2, RouteStepTracker.nextIndex(steps, 48.855849, 2.353158, 2))
    }

    @Test
    fun `a rebuild mid-route catches up to the nearest upcoming maneuver`() {
        val steps = listOf(
            stepAt(48.8566, 2.3522, "Drive east."),
            stepAt(48.8550, 2.3530, "Turn right."),
            stepAt(48.8530, 2.3540, "Turn left."),
        )
        // Presentation recreated at the second maneuver: the pointer (from=1)
        // must jump to it because the next one is nearer than the stale one.
        assertEquals(2, RouteStepTracker.nextIndex(steps, 48.8530, 2.3540, 1))
    }

    @Test
    fun `dense maneuvers all within radius are skipped in one fix`() {
        val steps = listOf(
            stepAt(48.8566, 2.3522, "Drive east."),
            stepAt(48.855949, 2.353213, "Turn right."),
            stepAt(48.855940, 2.353210, "Immediately left."),
            stepAt(48.855930, 2.353200, "Then right again."),
        )
        // All three maneuvers are within 25 m of each other: one fix skips to the last.
        assertEquals(3, RouteStepTracker.nextIndex(steps, 48.855949, 2.353213, 1))
    }

    @Test
    fun `single step routes never index out of bounds`() {
        assertEquals(0, RouteStepTracker.nextIndex(listOf(stepAt(48.0, 2.0, "Drive.")), 48.0, 2.0, 0))
        assertEquals(0, RouteStepTracker.nextIndex(emptyList(), 48.0, 2.0, 5))
    }

    @Test
    fun `voice cues attach to the maneuver at the end of the segment`() {
        val cue1 = JSONObject()
            .put("announcement", "In 100 meters, Turn left onto Rue de la Cite.")
            .put("distanceAlongGeometry", 145.7)
        val cue2 = JSONObject()
            .put("announcement", "Turn left onto Rue de la Cite.")
            .put("distanceAlongGeometry", 41.6)
        val step1 = JSONObject().put("distance", 145.0)
            .put("maneuver", JSONObject().put("instruction", "Continue.").put("location", JSONArray().put(2.35).put(48.85)))
            .put("voiceInstructions", JSONArray().put(cue1).put(cue2))
        val step2 = JSONObject().put("distance", 60.0)
            .put("maneuver", JSONObject().put("instruction", "Turn left onto Rue de la Cite.").put("location", JSONArray().put(2.351).put(48.851)))
        val leg = JSONObject().put("steps", JSONArray().put(step1).put(step2))
        val routeObject = JSONObject()
            .put("geometry", "o`~d|AocqnC_r`@~unB")
            .put("legs", JSONArray().put(leg))
        val response = JSONObject().put("routes", JSONArray().put(routeObject))

        val route = ValhallaRoute.parseRoute(response, Point.fromLngLat(0.0, 0.0))
        assertEquals(2, route.steps.size)
        assertEquals(0, route.steps[0].voiceCues.size)
        assertEquals(2, route.steps[1].voiceCues.size)
        assertEquals(145.7, route.steps[1].voiceCues[0].leadMeters, 1e-6)
        assertEquals("Turn left onto Rue de la Cite.", route.steps[1].voiceCues[1].announcement)
    }

    @Test
    fun `remaining distance and time scale from the maneuver pointer`() {
        val steps = listOf(
            RouteStep("Drive east.", Point.fromLngLat(2.3522, 48.8566), 100.0),
            RouteStep("Turn right.", Point.fromLngLat(2.353213, 48.855949), 200.0),
            RouteStep("Arrive.", Point.fromLngLat(2.3540, 48.8540), 0.0),
        )
        val route = RoutePreview("X", Point.fromLngLat(2.3540, 48.8540), LineString.fromLngLats(listOf(
            Point.fromLngLat(2.3522, 48.8566), Point.fromLngLat(2.3540, 48.8540),
        )), 300.0, 600.0, steps)
        val atDepart = RouteProgress.remainingDistanceMeters(route, 0, Point.fromLngLat(2.3522, 48.8566))
        assertEquals(300.0, atDepart, 1e-6)
        assertEquals(600.0, RouteProgress.remainingSeconds(route, atDepart), 1e-6)
        assertEquals("12 min", RouteProgress.formatDuration(720.0))
        assertEquals("1 h 05 min", RouteProgress.formatDuration(3900.0))
        assertEquals("340 m", RouteProgress.formatDistance(340.0))
        assertEquals("12.3 km", RouteProgress.formatDistance(12_300.0))
    }

    @Test
    fun `snap finds the closest point on the polyline`() {
        val line = LineString.fromLngLats(listOf(
            Point.fromLngLat(2.0, 48.0), Point.fromLngLat(2.01, 48.0),
        ))
        val snap = RouteSnapper.snap(line, Point.fromLngLat(2.005, 48.001))!!
        assertEquals(111.0, snap.distanceMeters, 1.0)
        // 0.005 deg lon at lat 48 = 0.005 * 111_320 * cos(48 deg) = ~372.4 m along.
        assertEquals(372.4, snap.alongMeters, 1.0)
        assertEquals(2.005, snap.point.longitude(), 1e-6)
    }

    private fun stepAt(lat: Double, lon: Double, instruction: String) =
        RouteStep(instruction, Point.fromLngLat(lon, lat), 0.0)
}
