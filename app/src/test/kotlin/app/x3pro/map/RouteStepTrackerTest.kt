package app.x3pro.map

import com.mapbox.geojson.Point
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Stage-3 turn-by-turn scaffold: the Valhalla step parse and the maneuver
 * pointer's advance rule. Snap-to-route/off-route detection stays in the
 * reference SDK and is not ported; this covers what this app actually does.
 */
class RouteStepTrackerTest {

    @Test
    fun `parses maneuvers from the live osrm leg shape`() {
        // Distilled from a real valhalla1.openstreetmap.de response: legs[0].steps[]
        // with maneuver.instruction / location [lon,lat] / step distance.
        val response = JSONObject()
            .put("routes", JSONArray().put(
                JSONObject()
                    .put("geometry", "o`~d|AocqnC_r`@~unB")
                    .put("distance", 6543.2)
                    .put("duration", 721.5)
                    .put("legs", JSONArray().put(
                        JSONObject().put("steps", JSONArray()
                            .put(
                                JSONObject()
                                    .put("distance", 80.0)
                                    .put("maneuver", JSONObject()
                                        .put("instruction", "Drive east.")
                                        .put("location", JSONArray().put(2.352183).put(48.856193))),
                            )
                            .put(
                                JSONObject()
                                    .put("distance", 77.0)
                                    .put("maneuver", JSONObject()
                                        .put("instruction", "Turn right onto Rue de Lobau.")
                                        .put("location", JSONArray().put(2.353213).put(48.855949)))),
                    )),
            ))
        val route = ValhallaRoute.parseRoute(response, Point.fromLngLat(2.2950, 48.8738))
        assertEquals(2, route.steps.size)
        assertEquals("Turn right onto Rue de Lobau.", route.steps[1].instruction)
        // GeoJSON order is [lon, lat] -- must not come back swapped.
        assertEquals(2.353213, route.steps[1].location.longitude(), 1e-6)
        assertEquals(48.855949, route.steps[1].location.latitude(), 1e-6)
    }

    @Test
    fun `steps without a usable instruction are skipped`() {
        val steps = JSONArray()
            .put(JSONObject().put("maneuver", JSONObject().put("instruction", "  ").put("location", JSONArray().put(2.0).put(48.0))))
            .put(JSONObject().put("maneuver", JSONObject().put("instruction", "No location"))))
        val response = JSONObject()
            .put("routes", JSONArray().put(
                JSONObject().put("geometry", "o`~d|AocqnC_r`@~unB").put("legs", JSONArray().put(JSONObject().put("steps", steps)))))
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
        // ~40 m short of the turn (outside the pass radius) -> stays on 1.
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

    private fun stepAt(lat: Double, lon: Double, instruction: String) =
        RouteStep(instruction, Point.fromLngLat(lon, lat), 0.0)
}
