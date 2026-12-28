package app.x3pro.map

import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point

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
)

object MapRouteStore {
    @Volatile
    var route: RoutePreview? = null
        private set

    fun set(preview: RoutePreview?) {
        route = preview
    }
}