package app.x3pro.map

import com.mapbox.geojson.Point
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stage-2 route preview: the Valhalla request body and the response parse are
 * the only parts with logic worth testing offline; the fetch itself is a
 * plain POST the car run verifies.
 */
class ValhallaRouteTest {

    @Test
    fun `request body has the osrm shape and both break locations`() {
        val body = JSONObject(
            ValhallaRoute.requestBody(
                Point.fromLngLat(2.3522, 48.8566),
                Point.fromLngLat(2.2950, 48.8738),
            ),
        )
        assertEquals("osrm", body.getString("format"))
        assertEquals("polyline6", body.getString("shape_format"))
        assertEquals("auto", body.getString("costing"))
        assertEquals(true, body.getBoolean("voice_instructions"))
        assertEquals(2, body.getInt("alternatives"))
        val locations = body.getJSONArray("locations")
        assertEquals(2, locations.length())
        assertEquals("break", locations.getJSONObject(0).getString("type"))
        assertEquals("break", locations.getJSONObject(1).getString("type"))
        assertEquals(2.3522, locations.getJSONObject(0).getDouble("lon"), 1e-9)
        assertEquals(48.8566, locations.getJSONObject(0).getDouble("lat"), 1e-9)
        assertEquals(2.2950, locations.getJSONObject(1).getDouble("lon"), 1e-9)
        assertEquals(48.8738, locations.getJSONObject(1).getDouble("lat"), 1e-9)
    }

    @Test
    fun `parses the first leg summary and polyline6 geometry`() {
        // Paris 2.3522/48.8566 -> 2.2950/48.8738 encoded with the MapLibre polyline6 spec.
        val response = JSONObject()
            .put("trip", org.json.JSONArray().put(
                JSONObject().put("legs", org.json.JSONArray().put(
                    JSONObject()
                        .put("shape", "o`~d|AocqnC_r`@~unB")
                        .put("summary", JSONObject().put("length", 6543.2).put("time", 721.5)),
                )),
            ))
        val route = ValhallaRoute.parseRoute(response, Point.fromLngLat(2.2950, 48.8738))
        assertEquals(6543.2, route.distanceMeters, 1e-6)
        assertEquals(721.5, route.durationSeconds, 1e-6)
        val coords = route.geometry.coordinates()
        assertEquals(2, coords.size)
        assertEquals(2.3522, coords[0].longitude(), 1e-5)
        assertEquals(48.8566, coords[0].latitude(), 1e-5)
        assertEquals(2.2950, coords[1].longitude(), 1e-5)
        assertEquals(48.8738, coords[1].latitude(), 1e-5)
    }

    @Test
    fun `parses the live OSRM routes shape`() {
        // Live valhalla1.openstreetmap.de response: routes[0].geometry/distance/duration.
        val response = JSONObject()
            .put("routes", org.json.JSONArray().put(
                JSONObject()
                    .put("geometry", "o`~d|AocqnC_r`@~unB")
                    .put("distance", 6543.2)
                    .put("duration", 721.5),
            ))
        val route = ValhallaRoute.parseRoute(response, Point.fromLngLat(2.2950, 48.8738))
        assertEquals(6543.2, route.distanceMeters, 1e-6)
        assertEquals(721.5, route.durationSeconds, 1e-6)
        assertEquals(2, route.geometry.coordinates().size)
        assertEquals(2.3522, route.geometry.coordinates()[0].longitude(), 1e-5)
    }

    @Test
    fun `parses every route, primary first`() {
        // Flat construction: JSONArray.put has no two-arg overload, and nested
        // inline chains here previously mis-resolved at compile time.
        val route1 = JSONObject()
            .put("geometry", "o`~d|AocqnC_r`@~unB")
            .put("distance", 100.0)
            .put("duration", 60.0)
        val route2 = JSONObject()
            .put("geometry", "o`~d|AocqnC_r`@~unB")
            .put("distance", 200.0)
            .put("duration", 90.0)
        val routesArr = org.json.JSONArray()
            .put(route1)
            .put(route2)
        val response = JSONObject().put("routes", routesArr)
        val routes = ValhallaRoute.parseRoutes(response, Point.fromLngLat(0.0, 0.0))
        assertEquals(2, routes.size)
        assertEquals(100.0, routes[0].distanceMeters, 1e-6)
        assertEquals(200.0, routes[1].distanceMeters, 1e-6)
    }

    @Test
    fun `throws when the live shape has no geometry`() {
        val response = JSONObject().put("routes", org.json.JSONArray().put(JSONObject()))
        assertTrue(runCatching { ValhallaRoute.parseRoute(response, Point.fromLngLat(0.0, 0.0)) }.isFailure)
    }

    @Test
    fun `throws when the server returns no route`() {
        val r = runCatching { ValhallaRoute.parseRoute(JSONObject(), Point.fromLngLat(0.0, 0.0)) }
        assertTrue(r.isFailure)
    }
}