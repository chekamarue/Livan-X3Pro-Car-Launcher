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
import com.mapbox.mapboxsdk.location.LocationComponentActivationOptions
import com.mapbox.mapboxsdk.location.modes.CameraMode
import com.mapbox.mapboxsdk.location.modes.RenderMode
import com.mapbox.mapboxsdk.maps.MapView
import com.mapbox.mapboxsdk.maps.MapboxMap
import com.mapbox.mapboxsdk.maps.OnMapReadyCallback
import com.mapbox.mapboxsdk.maps.Style
import com.mapbox.mapboxsdk.style.layers.LineLayer
import com.mapbox.mapboxsdk.style.layers.PropertyFactory
import com.mapbox.mapboxsdk.style.layers.SymbolLayer
import com.mapbox.mapboxsdk.style.sources.GeoJsonSource
import com.mapbox.geojson.Feature
import app.x3pro.video.CarScreenPresentation
import app.x3pro.video.LocationProvider
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MapLibre PROTOTYPE (WS-D): car VirtualDisplay map + live GPS follow and,
 * since stage 2, a Valhalla route preview (destination picked on the phone
 * side; see [MapRouteStore]). No geocoding UI in the car, no turn-by-turn
 * yet. Uses the free OpenFreeMap vector style (no API key). If this fails on
 * the real head unit, keep it isolated: remove map/ package + Mode.MAP +
 * this dependency.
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
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var started = false

    /**
     * True once a route preview (if any) is drawn and fitted. GPS follow then
     * only feeds the blue dot -- TRACKING_GPS would fight the fit camera, and
     * the fit is what the driver is looking at.
     */
    private val routeOnScreen = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Mapbox.getInstance(context.applicationContext)
        val status = TextView(context).apply {
            text = context.getString(app.x3pro.R.string.car_map_waiting_location)
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(android.graphics.Color.argb(150, 0, 0, 0))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        mapView = MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            onCreate(savedInstanceState)
            onStart()
            onResume()
            getMapAsync(object : OnMapReadyCallback {
                override fun onMapReady(mapboxMap: MapboxMap) {
                    map = mapboxMap
                    mapboxMap.setStyle(styleUrl()) { style ->
                        if (!hasLocationPermission()) {
                            status.text = context.getString(app.x3pro.R.string.car_map_location_permission)
                            return@setStyle
                        }
                        runCatching {
                            mapboxMap.locationComponent.activateLocationComponent(
                                LocationComponentActivationOptions.builder(context, style).build(),
                            )
                            mapboxMap.locationComponent.isLocationComponentEnabled = true
                            mapboxMap.locationComponent.renderMode = RenderMode.GPS
                            mapboxMap.locationComponent.cameraMode = CameraMode.TRACKING_GPS
                            mapboxMap.locationComponent.zoomWhileTracking(17.0)
                            mapboxMap.locationComponent.tiltWhileTracking(45.0)
                        }
                        val last = LocationProvider.lastLocation(context)
                        if (last != null) updateLocation(last, animate = false)
                        showRouteOn(mapboxMap, style, status)
                        startLocationUpdates(status)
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

    override fun onStop() {
        // Stop the listener FIRST: when the car link drops the presentation
        // window can be torn down without onStop ever running, and the GPS
        // callback must never touch a dead MapView afterwards.
        stopLocationUpdates()
        runCatching {
            mapView?.onPause()
            mapView?.onStop()
            mapView?.onDestroy()
        }
        mapView = null
        map = null
        super.onStop()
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

    /**
     * Draws the picked destination's route (if the phone side picked one) and
     * fits the camera to it. Follow mode is suppressed while the route shows,
     * because the two fight over the camera; [startLocationUpdates] keeps
     * feeding the blue dot without moving the camera.
     */
    private fun showRouteOn(mapboxMap: MapboxMap, style: Style, status: TextView) {
        val route = MapRouteStore.route ?: return
        runCatching {
            style.addSource(GeoJsonSource(ROUTE_SOURCE_ID, route.geometry))
            style.addLayer(
                LineLayer(ROUTE_LAYER_ID, ROUTE_SOURCE_ID)
                    .withProperties(
                        PropertyFactory.lineColor("#4C9EEB"),
                        PropertyFactory.lineWidth(6f),
                    ),
            )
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
        runCatching { mapboxMap.locationComponent.cameraMode = CameraMode.NONE }
        runCatching { mapboxMap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, dp(48))) }
        status.text = context.getString(app.x3pro.R.string.car_map_following)
    }

    @SuppressLint("MissingPermission") // guarded by hasLocationPermission() before this is called
    private fun startLocationUpdates(status: TextView) {
        if (started) return
        started = true
        locationManager = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { loc ->
            status.text = context.getString(app.x3pro.R.string.car_map_following)
            if (routeOnScreen.get()) {
                // Keep the blue dot current but leave the fitted route camera alone.
                map?.locationComponent?.forceLocationUpdate(loc)
            } else {
                updateLocation(loc, animate = true)
            }
        }
        locationListener = listener
        val providers = runCatching { locationManager?.getProviders(true).orEmpty() }.getOrDefault(emptyList())
        providers.forEach { provider ->
            runCatching { locationManager?.requestLocationUpdates(provider, 1_000L, 1f, listener) }
        }
        if (providers.isEmpty()) status.text = context.getString(app.x3pro.R.string.car_map_location_off)
    }

    private fun updateLocation(loc: Location, animate: Boolean) {
        // No custom marker here: the LocationComponent (RenderMode.GPS +
        // TRACKING_GPS) draws the blue dot itself and drives the camera.
        // forceLocationUpdate() feeds it the fix; a second marker on top
        // only duplicated the dot and fought its tracking (the "blinking").
        map?.locationComponent?.forceLocationUpdate(loc)
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(LatLng(loc.latitude, loc.longitude))
                .zoom(17.0)
                .tilt(45.0)
                .bearing(loc.bearing.toDouble())
                .build(),
        )
        if (animate) map?.animateCamera(update, 700) else map?.moveCamera(update)
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun dp(value: Int): Int = app.x3pro.ui.dp(context, value)

    private companion object {
        const val ROUTE_SOURCE_ID = "x3pro-route"
        const val ROUTE_LAYER_ID = "x3pro-route-line"
        const val ROUTE_DEST_SOURCE_ID = "x3pro-route-dest"
        const val ROUTE_DEST_LAYER_ID = "x3pro-route-dest-label"
    }
}
