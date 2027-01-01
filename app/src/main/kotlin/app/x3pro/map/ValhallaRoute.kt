package app.x3pro.map

import app.x3pro.net.HttpPost
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import org.json.JSONArray
import org.json.JSONObject

/**
 * Route preview: asks the free Valhalla demo server for driving routes from
 * the car's last fix to the chosen destination, exactly like the MapLibre
 * reference SDK's Valhalla client -- POST, `format=osrm`,
 * `shape_format=polyline6`. No API key. Returns [RoutePreview]s (primary
 * first, then alternatives) with decoded geometry, distance/duration, leg
 * maneuvers as [RouteStep]s and voice cues; throws on failure (non-2xx, no
 * route, network) so the caller can show the message.
 */
internal object ValhallaRoute {
    const val URL = "https://valhalla1.openstreetmap.de/route"
    private const val MAX_BYTES = 2 * 1024 * 1024 // a 500 km route is ~1 MB of polyline; cap keeps a hostile endpoint bounded
    private const val CONNECT_MS = 8_000
    private const val READ_MS = 15_000

    fun fetch(origin: Point, destination: Point, name: String): List<RoutePreview> {
        val body = requestBody(origin, destination)
        val json = JSONObject(HttpPost.text(URL, body, CONNECT_MS, READ_MS, MAX_BYTES))
        val routes = parseRoutes(json, destination).map { it.copy(name = name) }
        if (routes.isEmpty()) throw IllegalStateException("no route returned")
        return routes
    }

    /** The exact Valhalla request body (mirrors the reference SDK's Valhalla client). */
    internal fun requestBody(origin: Point, destination: Point): String =
        JSONObject()
            .put("format", "osrm")
            .put("shape_format", "polyline6")
            .put("banner_instructions", false)
            .put("voice_instructions", true)
            .put("costing", "auto")
            // Alternatives need a genuinely different path; asking for 2 is
            // harmless when the demo returns only one.
            .put("alternatives", 2)
            .put("use_timed_penalty", true)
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
     * Live Valhalla demo returns OSRM shape: `routes[]` with `geometry`
     * (polyline6), `distance` (m) / `duration` (s), and `legs[0].steps[]`.
     * Fall back to the legacy `trip` shape (first leg `shape` + `summary`)
     * if an endpoint variant ever serves it. Both paths keep the leg's
     * maneuvers as [RouteStep]s (stage 3, TBT).
     */
    internal fun parseRoutes(json: JSONObject, destination: Point): List<RoutePreview> {
        val routes = json.optJSONArray("routes") ?: return parseLegacy(json, destination)
        return (0 until routes.length()).mapNotNull { i ->
            val route = routes.optJSONObject(i) ?: return@mapNotNull null
            val geometry = route.optString("geometry")
            if (geometry.isEmpty()) return@mapNotNull null
            RoutePreview(
                name = "",
                destination = destination,
                geometry = LineString.fromPolyline(geometry, 6),
                distanceMeters = route.optDouble("distance", 0.0),
                durationSeconds = route.optDouble("duration", 0.0),
                steps = parseSteps(route.optJSONArray("legs")?.optJSONObject(0)),
            )
        }
    }

    internal fun parseRoute(json: JSONObject, destination: Point): RoutePreview =
        parseRoutes(json, destination).firstOrNull() ?: throw IllegalStateException("no route returned")

    private fun parseLegacy(json: JSONObject, destination: Point): List<RoutePreview> {
        val leg = json.optJSONArray("trip")?.optJSONObject(0)?.optJSONArray("legs")?.optJSONObject(0)
            ?: return emptyList()
        val geometry = leg.optString("shape")
        if (geometry.isEmpty()) return emptyList()
        val summary = leg.optJSONObject("summary") ?: JSONObject()
        return listOf(
            RoutePreview(
                name = "",
                destination = destination,
                geometry = LineString.fromPolyline(geometry, 6),
                distanceMeters = summary.optDouble("length", 0.0),
                durationSeconds = summary.optDouble("time", 0.0),
                steps = parseSteps(leg),
            ),
        )
    }

    /**
     * Valhalla's OSRM legs carry `steps[]` with `maneuver.instruction/type/
     * modifier/location`, a `voiceInstructions` array (announcements for the
     * maneuver at the end of this segment, with `distanceAlongGeometry`) and
     * `intersections[]` (legacy endpoints add `speed`). Keep it tolerant: a
     * step without a usable instruction is skipped, an empty list just
     * means no banner.
     */
    private fun parseSteps(leg: JSONObject?): List<RouteStep> {
        val steps = leg?.optJSONArray("steps") ?: return emptyList()
        val raw = (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }
        val base = mutableListOf<RouteStep>()
        // raw index -> base index, so voice cues survive skipped steps.
        val baseIndexByRaw = mutableMapOf<Int, Int>()
        raw.forEachIndexed { rawIdx, step ->
            val m = step.optJSONObject("maneuver") ?: return@forEachIndexed
            val text = m.optString("instruction").trim()
            val loc = m.optJSONArray("location") ?: return@forEachIndexed
            if (text.isEmpty() || loc.length() < 2) return@forEachIndexed
            baseIndexByRaw[rawIdx] = base.size
            base += RouteStep(
                instruction = text,
                // GeoJSON order is [lon, lat]; fromLngLat is (lon, lat).
                location = Point.fromLngLat(loc.optDouble(0), loc.optDouble(1)),
                distanceMeters = step.optDouble("distance", 0.0),
                type = m.optString("type"),
                modifier = m.optString("modifier"),
                speedLimitKmh = parseSpeedLimit(step),
            )
        }
        // Voice announcements in step i describe the maneuver at the end of
        // the segment -- i.e. raw step i+1 (verified live: the first cue of
        // step 0 is the depart instruction for that maneuver, same target as
        // the rest). Attach cues in order so the presentation can fire each
        // once, within its distanceAlongGeometry of the maneuver.
        val cuesByTarget = mutableMapOf<Int, MutableList<VoiceCue>>()
        for (i in raw.indices) {
            val cues = raw[i].optJSONArray("voiceInstructions") ?: continue
            val rawTarget = i + 1
            for (j in 0 until cues.length()) {
                val cue = cues.optJSONObject(j) ?: continue
                val announcement = cue.optString("announcement").trim()
                if (announcement.isEmpty()) continue
                val target = baseIndexByRaw[rawTarget] ?: continue
                cuesByTarget.getOrPut(target) { mutableListOf() }
                    .add(VoiceCue(announcement, cue.optDouble("distanceAlongGeometry", 50.0)))
            }
        }
        return base.mapIndexed { i, step ->
            val cues = cuesByTarget[i] ?: return@mapIndexed step
            step.copy(voiceCues = cues)
        }
    }

    /** Legacy intersection speed (mph in native Valhalla); OSRM omits it, so this is usually null. */
    private fun parseSpeedLimit(step: JSONObject): Int? {
        val intersections = step.optJSONArray("intersections") ?: return null
        for (i in 0 until intersections.length()) {
            val speed = intersections.optJSONObject(i)?.optDouble("speed", -1.0) ?: -1.0
            if (speed > 0) return (speed * 1.60934).toInt()
        }
        return null
    }
}
