package app.x3pro.map

import app.x3pro.net.HttpPost
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import org.json.JSONArray
import org.json.JSONObject

/**
 * Route preview (stage 2): asks the free Valhalla demo server for a driving
 * route from the car's last fix to the chosen destination, exactly like the
 * MapLibre reference SDK's Valhalla client -- POST, `format=osrm`,
 * `shape_format=polyline6`. No API key. Returns [RoutePreview] with the
 * decoded geometry and the route's total distance/duration; throws on
 * failure (non-2xx, no route, network) so the caller can show the message.
 */
internal object ValhallaRoute {
    const val URL = "https://valhalla1.openstreetmap.de/route"
    private const val MAX_BYTES = 2 * 1024 * 1024 // a 500 km route is ~1 MB of polyline; cap keeps a hostile endpoint bounded
    private const val CONNECT_MS = 8_000
    private const val READ_MS = 15_000

    fun fetch(origin: Point, destination: Point, name: String): RoutePreview {
        val body = requestBody(origin, destination)
        val json = JSONObject(HttpPost.text(URL, body, CONNECT_MS, READ_MS, MAX_BYTES))
        return parseRoute(json, destination).copy(name = name)
    }

    /** The exact Valhalla request body (mirrors the reference SDK's Valhalla client). */
    internal fun requestBody(origin: Point, destination: Point): String =
        JSONObject()
            .put("format", "osrm")
            .put("shape_format", "polyline6")
            .put("banner_instructions", false)
            .put("voice_instructions", false)
            .put("costing", "auto")
            .put("language", "en-US")
            .put(
                "locations", JSONArray().apply {
                    put(JSONObject().put("lon", origin.longitude()).put("lat", origin.latitude()).put("type", "break"))
                    put(JSONObject().put("lon", destination.longitude()).put("lat", destination.latitude()).put("type", "break"))
                },
            )
            .toString()

    /** Extracts the first trip's first leg; throws when the server returned no route. */
    internal fun parseRoute(json: JSONObject, destination: Point): RoutePreview {
        val route = json.optJSONArray("trip")?.optJSONObject(0)?.optJSONArray("legs")?.optJSONObject(0)
            ?: throw IllegalStateException("no route returned")
        val summary = route.optJSONObject("summary") ?: JSONObject()
        val geometry = route.optString("shape")
        if (geometry.isEmpty()) throw IllegalStateException("no route geometry")
        return RoutePreview(
            name = "",
            destination = destination,
            geometry = LineString.fromPolyline(geometry, 6),
            distanceMeters = summary.optDouble("length", 0.0),
            durationSeconds = summary.optDouble("time", 0.0),
        )
    }
}