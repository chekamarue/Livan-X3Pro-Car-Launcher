package app.x3pro.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.mapbox.mapboxsdk.Mapbox
import com.mapbox.mapboxsdk.camera.CameraPosition
import com.mapbox.mapboxsdk.camera.CameraUpdateFactory
import com.mapbox.mapboxsdk.geometry.LatLng
import com.mapbox.mapboxsdk.geometry.LatLngBounds
import com.mapbox.mapboxsdk.maps.MapView
import com.mapbox.mapboxsdk.maps.MapboxMapOptions
import com.mapbox.mapboxsdk.maps.MapboxMap
import com.mapbox.mapboxsdk.maps.OnMapReadyCallback
import com.mapbox.mapboxsdk.maps.Style
import com.mapbox.mapboxsdk.style.layers.CircleLayer
import com.mapbox.mapboxsdk.style.layers.LineLayer
import com.mapbox.mapboxsdk.style.layers.PropertyFactory
import com.mapbox.mapboxsdk.style.layers.SymbolLayer
import com.mapbox.mapboxsdk.style.sources.GeoJsonSource
import com.mapbox.geojson.Feature
import com.mapbox.geojson.Point
import app.x3pro.diagnostics.DiagnosticLogger
import app.x3pro.video.CarScreenPresentation
import app.x3pro.video.LocationProvider
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MapLibre PROTOTYPE (WS-D): car VirtualDisplay map + live GPS follow and,
 * since stage 2, a Valhalla route preview (destination picked on the phone
 * side; see [MapRouteStore]). Stage 3 adds a banner-level turn-by-turn
 * pointer (next maneuver + distance). No geocoding UI in the car, no
 * snap-to-route/off-route detection. Uses the free OpenFreeMap vector style
 * (no API key). If this fails on the real head unit, keep it isolated: remove
 * map/ package + Mode.MAP + this dependency.
 *
 * MapLibre 10.3.7 still ships the legacy `com.mapbox.mapboxsdk.*`
 * package names (the `org.maplibre` rename landed in 11.x).
 */
class MapCarPresentation(
    context: Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private var mapView: MapView? = null
    private var map: MapboxMap? = null
    private var locationSource: GeoJsonSource? = null
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var started = false
    private var initialFixDone = false
    private var styleReady = false
    private var stepIndex = 0
    @Volatile private var stopped = false
    private var tornDown = false
    private val watchdogHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var watchdog: Runnable? = null
    private val logger = DiagnosticLogger(context.applicationContext, "map")

    /**
     * True once a route preview (if any) is drawn and fitted. GPS follow then
     * only feeds the blue dot -- TRACKING_GPS would fight the fit camera, and
     * the fit is what the driver is looking at.
     */
    private val routeOnScreen = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logger.log("create display=${display.displayId}")
        Mapbox.getInstance(context.applicationContext)
        val status = TextView(context).apply {
            text = context.getString(app.x3pro.R.string.car_map_waiting_location)
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(android.graphics.Color.argb(150, 0, 0, 0))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        // MapLibre 10.3.7 renders with a GL surface. On this VirtualDisplay the
        // renderer can die a few seconds in (driver/dongle GPU quirks), which
        // takes the whole process down. Guard the risky calls and tear the map
        // down cleanly instead of letting it crash the car session.
        val safeMap: ((() -> Unit) -> Unit) = { block -> runCatching(block).onFailure { logger.log("maplibre call failed: ${it.javaClass.simpleName}") } }
        // Every MapLibre call goes through safeMap, including ones that fire
        // from the GPS listener every second: a dying GL renderer throws
        // (e.g. "no current context"), and an unguarded throw from the
        // LocationManager callback would take the presentation window down.
        // TextureView renderer, not the default GLSurfaceView: a SurfaceView
        // inside a Presentation on a VirtualDisplay doesn't reliably composite
        // (the black-map report), while the mirror/AA screens that do work are
        // TextureViews. foregroundLoadColor matching the style background
        // avoids a black rectangle while the first frames load.
        mapView = MapView(
            context,
            MapboxMapOptions()
                .textureMode(true)
                // Match the style's own background so the pre-first-frame
                // overlay isn't a black (dark) or white (light) rectangle.
                .foregroundLoadColor(
                    if (styleUrl().endsWith("liberty")) android.graphics.Color.rgb(248, 244, 240)
                    else android.graphics.Color.rgb(12, 12, 12),
                ),
        ).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            onCreate(savedInstanceState)
            getMapAsync(object : OnMapReadyCallback {
                override fun onMapReady(mapboxMap: MapboxMap) {
                    if (stopped) return
                    safeMap {
                        map = mapboxMap
                        logger.log("map ready; loading style")
                        // MapLibre 10.3.7's setStyle has no failure callback: if
                        // tiles.openfreemap.org is unreachable the UI would sit on
                        // "waiting" forever. A watchdog surfaces it instead.
                        val w = Runnable {
                            if (!stopped && !styleReady) {
                                status.text = context.getString(app.x3pro.R.string.car_map_style_failed)
                                logger.log("style load timed out")
                            }
                        }
                        watchdog = w
                        watchdogHandler.postDelayed(w, 15_000L)
                        mapboxMap.setStyle(styleUrl()) { style ->
                            if (stopped) return@setStyle
                            styleReady = true
                            watchdog?.let { watchdogHandler.removeCallbacks(it) }
                            logger.log("style loaded")
                            runCatching {
                                if (!hasLocationPermission()) {
                                    status.text = context.getString(app.x3pro.R.string.car_map_location_permission)
                                    logger.log("location permission missing")
                                    return@setStyle
                                }
                                if (style.getSource(LOCATION_SOURCE_ID) == null) addLocationDot(style)
                                LocationProvider.lastLocation(context)?.let { updateLocation(it, animate = false) }
                                showRouteOn(mapboxMap, style, status)
                                startLocationUpdates(status)
                            }.onFailure { logger.log("style init failed: ${it.javaClass.simpleName}: ${it.message}") }
                        }
                    }
                }
            })
        }
        setContentView(FrameLayout(context).apply {
            addView(mapView!!)
            addView(status, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ).apply { leftMargin = dp(12); topMargin = dp(12) })
        })
    }

    override fun onStart() {
        super.onStart()
        runCatching { mapView?.onStart(); mapView?.onResume() }
        logger.log("start")
    }

    override fun onStop() {
        teardown()
        super.onStop()
    }

    /**
     * Fallback teardown for a Presentation dismissed without onStop firing
     * (window removed while the display was going away): without this, the
     * GPS listener, the MapView and its GL thread outlive the window and a
     * later create stacks a second live MapLibre instance on the same
     * VirtualDisplay. Idempotent -- [onStop] and this both run the same path.
     */
    override fun dismiss() {
        teardown()
        super.dismiss()
    }

    private fun teardown() {
        if (tornDown) return
        tornDown = true
        stopped = true
        watchdog?.let { watchdogHandler.removeCallbacks(it) }
        watchdog = null
        logger.log("stop")
        // Stop the listener before destroying MapLibre so no GPS callback can
        // touch the renderer while the car presentation is being dismissed.
        stopLocationUpdates()
        runCatching {
            mapView?.onPause()
            mapView?.onStop()
            mapView?.onDestroy()
        }.onFailure { logger.log("map teardown failed: ${it.javaClass.simpleName}") }
        mapView = null
        map = null
        locationSource = null
    }

    private fun stopLocationUpdates() {
        locationListener?.let { listener ->
            runCatching { locationManager?.removeUpdates(listener) }
        }
        locationListener = null
        locationManager = null
        started = false
    }

    /** Liberty by day, dark by night -- follows the app theme's palette, no new detection. */
    private fun styleUrl(): String {
        val light = app.x3pro.ui.theme.ThemeColors.forTheme(context, app.x3pro.ui.theme.AppTheme.current(context)).isLight
        return if (light) "https://tiles.openfreemap.org/styles/liberty" else "https://tiles.openfreemap.org/styles/dark"
    }

    /** A simple style layer avoids LocationComponent's renderer/camera lifecycle on VirtualDisplay. */
    private fun addLocationDot(style: Style) {
        val source = GeoJsonSource(LOCATION_SOURCE_ID)
        style.addSource(source)
        style.addLayer(
            CircleLayer(LOCATION_LAYER_ID, LOCATION_SOURCE_ID).withProperties(
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleColor("#4C9EEB"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f),
            ),
        )
        locationSource = source
    }

    /**
     * Draws the picked destination's route (if the phone side picked one) and
     * fits the camera to it. Follow mode is suppressed while the route shows,
     * because the two fight over the camera; [startLocationUpdates] keeps
     * feeding the blue dot without moving the camera.
     */
    private fun showRouteOn(mapboxMap: MapboxMap, style: Style, status: TextView) {
        val route = MapRouteStore.route ?: return
        // Style callbacks can fire more than once; re-adding a source/layer
        // id throws and would otherwise leave the route half-drawn.
        if (style.getSource(ROUTE_SOURCE_ID) != null) {
            style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE_ID)?.setGeoJson(route.geometry)
        } else {
            style.addSource(GeoJsonSource(ROUTE_SOURCE_ID, route.geometry))
            style.addLayer(
                LineLayer(ROUTE_LAYER_ID, ROUTE_SOURCE_ID)
                    .withProperties(
                        PropertyFactory.lineColor("#4C9EEB"),
                        PropertyFactory.lineWidth(6f),
                    ),
            )
        }
        if (style.getSource(ROUTE_DEST_SOURCE_ID) != null) {
            style.getSourceAs<GeoJsonSource>(ROUTE_DEST_SOURCE_ID)?.setGeoJson(Feature.fromGeometry(route.destination))
        } else {
            style.addSource(GeoJsonSource(ROUTE_DEST_SOURCE_ID, Feature.fromGeometry(route.destination)))
            style.addLayer(
                SymbolLayer(ROUTE_DEST_LAYER_ID, ROUTE_DEST_SOURCE_ID)
                    .withProperties(
                        PropertyFactory.textField(route.name.ifBlank { context.getString(app.x3pro.R.string.car_map_destination) }),
                        PropertyFactory.textColor(android.graphics.Color.WHITE),
                        PropertyFactory.textSize(13f),
                        PropertyFactory.textAllowOverlap(true),
                        PropertyFactory.textOptional(true),
                    ),
            )
        }
        // Fit both ends of the route into view (the car navbar is below the
        // map, not over it, so no bottom inset is needed).
        val points = runCatching { route.geometry.coordinates() }.getOrNull().orEmpty()
        val bounds = if (points.size >= 2) {
            runCatching { LatLngBounds.Builder().includes(points.map { LatLng(it.latitude(), it.longitude()) }).build() }.getOrNull()
        } else null
        if (bounds == null) return
        routeOnScreen.set(true)
        runCatching { mapboxMap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, dp(48))) }
        status.text = context.getString(app.x3pro.R.string.car_map_following)
    }

    @SuppressLint("MissingPermission") // guarded by hasLocationPermission() before this is called
    private fun startLocationUpdates(status: TextView) {
        if (started) return
        started = true
        locationManager = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { loc ->
            if (stopped) return@LocationListener
            // Drop stale/cached fixes: only live GPS moves the dot/camera.
            if (loc.time < System.currentTimeMillis() - 60_000L) return@LocationListener
            // Turn-by-turn banner: advance the maneuver pointer, then show the
            // next instruction with its distance. Falls back to the plain
            // "Following GPS" text when there is no route with steps.
            val route = MapRouteStore.route
            if (route != null && route.steps.size >= 2) {
                stepIndex = RouteStepTracker.nextIndex(route.steps, loc.latitude, loc.longitude, stepIndex)
                val step = route.steps[stepIndex]
                status.text = context.getString(
                    app.x3pro.R.string.car_map_next_maneuver,
                    formatDistance(RouteStepTracker.distanceMeters(Point.fromLngLat(loc.longitude, loc.latitude), step.location)),
                    step.instruction,
                )
            } else {
                status.text = context.getString(app.x3pro.R.string.car_map_following)
            }
            // Never let a renderer error reach the LocationManager callback --
            // an uncaught throw here (GL context lost, MapView destroyed mid
            // update) takes the whole car presentation window down.
            runCatching { updateLocation(loc, animate = !routeOnScreen.get()) }
                .onFailure { logger.log("map update failed: ${it.javaClass.simpleName}") }
        }
        locationListener = listener
        val providers = runCatching { locationManager?.getProviders(true).orEmpty() }.getOrDefault(emptyList())
        var subscribed = false
        providers.forEach { provider ->
            subscribed = runCatching { locationManager?.requestLocationUpdates(provider, 1_000L, 1f, listener) }.isSuccess || subscribed
        }
        if (!subscribed) {
            started = false
            status.text = context.getString(app.x3pro.R.string.car_map_location_off)
        }
    }

    private fun updateLocation(loc: Location, animate: Boolean) {
        if (stopped) return
        locationSource?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(loc.longitude, loc.latitude)))
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(LatLng(loc.latitude, loc.longitude))
                .zoom(17.0)
                .tilt(45.0)
                .bearing(loc.bearing.toDouble())
                .build(),
        )
        // animate=false: first fix centers the map; later fixes (route fitted)
        // update only the dot so they never steal the route-fit camera.
        when {
            animate -> map?.animateCamera(update, 700)
            !initialFixDone -> { initialFixDone = true; map?.moveCamera(update) }
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Glanceable distance for the banner; metric (every app locale is metric). */
    private fun formatDistance(meters: Double): String =
        if (meters < 950) "${meters.toInt()} m" else String.format(java.util.Locale.US, "%.1f km", meters / 1000.0)

    private fun dp(value: Int): Int = app.x3pro.ui.dp(context, value)

    private companion object {
        const val LOCATION_SOURCE_ID = "x3pro-location"
        const val LOCATION_LAYER_ID = "x3pro-location-dot"
        const val ROUTE_SOURCE_ID = "x3pro-route"
        const val ROUTE_LAYER_ID = "x3pro-route-line"
        const val ROUTE_DEST_SOURCE_ID = "x3pro-route-dest"
        const val ROUTE_DEST_LAYER_ID = "x3pro-route-dest-label"
    }
}
