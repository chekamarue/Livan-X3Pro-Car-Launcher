package app.x3pro.map

import app.x3pro.net.HttpPost
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import org.json.JSONArray
import org.json.JSONObject

/**
 * Route preview (stage 2 + 3): asks the free Valhalla demo server for a driving
 * route from the car's last fix to the chosen destination, exactly like the
 * MapLibre reference SDK's Valhalla client -- POST, `format=osrm`,
 * `shape_format=polyline6`. No API key. Returns [RoutePreview] with the
 * decoded geometry, the route's total distance/duration, and the leg's
 * maneuvers as [RouteStep]s; throws on failure (non-2xx, no route, network)
 * so the caller can show the message.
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
            // The car UI is en/fr/ar; Valhalla localizes its instructions and
            // falls back to English for anything it doesn't know (verified).
            // AppLanguage.init sets the process default locale to the app's
            // chosen language, so this needs no context plumbed in.
            .put("language", java.util.Locale.getDefault().toLanguageTag())
            .put(
                "locations", JSONArray().apply {
                    put(JSONObject().put("lon", origin.longitude()).put("lat", origin.latitude()).put("type", "break"))
                    put(JSONObject().put("lon", destination.longitude()).put("lat", destination.latitude()).put("type", "break"))
                },
            )
            .toString()

    /**
     * Live Valhalla demo returns OSRM shape: `routes[0].geometry` (polyline6),
     * `distance` (m) / `duration` (s). Fall back to the legacy `trip` shape
     * (first leg `shape` + `summary`) if an endpoint variant ever serves it.
     * Both paths keep the leg's maneuvers as [RouteStep]s (stage 3, TBT).
     */
    internal fun parseRoute(json: JSONObject, destination: Point): RoutePreview {
        json.optJSONArray("routes")?.optJSONObject(0)?.let { route ->
            val geometry = route.optString("geometry")
            if (geometry.isNotEmpty()) return RoutePreview(
                name = "",
                destination = destination,
                geometry = LineString.fromPolyline(geometry, 6),
                distanceMeters = route.optDouble("distance", 0.0),
                durationSeconds = route.optDouble("duration", 0.0),
                steps = parseSteps(route.optJSONArray("legs")?.optJSONObject(0)),
            )
        }
        val leg = json.optJSONArray("trip")?.optJSONObject(0)?.optJSONArray("legs")?.optJSONObject(0)
            ?: throw IllegalStateException("no route returned")
        val geometry = leg.optString("shape")
        if (geometry.isEmpty()) throw IllegalStateException("no route geometry")
        val summary = leg.optJSONObject("summary") ?: JSONObject()
        return RoutePreview(
            name = "",
            destination = destination,
            geometry = LineString.fromPolyline(geometry, 6),
            distanceMeters = summary.optDouble("length", 0.0),
            durationSeconds = summary.optDouble("time", 0.0),
            steps = parseSteps(leg),
        )
    }

    /**
     * Valhalla's OSRM legs carry `steps[]` with `maneuver.instruction/type/
     * modifier/location` (verified live) — the same fields the reference SDK's
     * banner instructions are built from. Keep it tolerant: a step without a
     * usable instruction is skipped, an empty list just means no banner.
     */
    private fun parseSteps(leg: JSONObject?): List<RouteStep> {
        val steps = leg?.optJSONArray("steps") ?: return emptyList()
        return (0 until steps.length()).asSequence()
            .mapNotNull { steps.optJSONObject(it) }
            .mapNotNull { step ->
                val m = step.optJSONObject("maneuver") ?: return@mapNotNull null
                val text = m.optString("instruction").trim()
                val loc = m.optJSONArray("location") ?: return@mapNotNull null
                if (text.isEmpty() || loc.length() < 2) return@mapNotNull null
                RouteStep(
                    instruction = text,
                    // GeoJSON order is [lon, lat]; fromLngLat is (lon, lat).
                    location = Point.fromLngLat(loc.optDouble(0), loc.optDouble(1)),
                    distanceMeters = step.optDouble("distance", 0.0),
                )
            }
            .toList()
    }
}
