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
import com.mapbox.mapboxsdk.annotations.Marker
import com.mapbox.mapboxsdk.annotations.MarkerOptions
import com.mapbox.mapboxsdk.camera.CameraPosition
import com.mapbox.mapboxsdk.camera.CameraUpdateFactory
import com.mapbox.mapboxsdk.geometry.LatLng
import com.mapbox.mapboxsdk.location.LocationComponentActivationOptions
import com.mapbox.mapboxsdk.location.modes.CameraMode
import com.mapbox.mapboxsdk.location.modes.RenderMode
import com.mapbox.mapboxsdk.maps.MapView
import com.mapbox.mapboxsdk.maps.MapboxMap
import com.mapbox.mapboxsdk.maps.OnMapReadyCallback
import app.x3pro.video.CarScreenPresentation
import app.x3pro.video.LocationProvider

/**
 * MapLibre PROTOTYPE (WS-D): car VirtualDisplay map + live GPS follow.
 * No routing, no geocoding, no turn-by-turn yet. Uses the free OpenFreeMap
 * vector style (no API key). If this fails on the real head unit, keep it
 * isolated: remove map/ package + Mode.MAP + this dependency.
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
    private var marker: Marker? = null
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var started = false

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
                    mapboxMap.setStyle("https://tiles.openfreemap.org/styles/liberty") { style ->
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
        locationListener?.let { listener -> runCatching { locationManager?.removeUpdates(listener) } }
        locationListener = null
        locationManager = null
        started = false
        mapView?.onPause()
        mapView?.onStop()
        mapView?.onDestroy()
        mapView = null
        map = null
        marker = null
        super.onStop()
    }

    @SuppressLint("MissingPermission") // guarded by hasLocationPermission() before this is called
    private fun startLocationUpdates(status: TextView) {
        if (started) return
        started = true
        locationManager = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { loc ->
            status.text = context.getString(app.x3pro.R.string.car_map_following)
            updateLocation(loc, animate = true)
        }
        locationListener = listener
        val providers = runCatching { locationManager?.getProviders(true).orEmpty() }.getOrDefault(emptyList())
        providers.forEach { provider ->
            runCatching { locationManager?.requestLocationUpdates(provider, 1_000L, 1f, listener) }
        }
        if (providers.isEmpty()) status.text = context.getString(app.x3pro.R.string.car_map_location_off)
    }

    private fun updateLocation(loc: Location, animate: Boolean) {
        val target = LatLng(loc.latitude, loc.longitude)
        map?.locationComponent?.forceLocationUpdate(loc)
        marker = marker?.also { it.position = target } ?: map?.addMarker(MarkerOptions().position(target))
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(target)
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
}
