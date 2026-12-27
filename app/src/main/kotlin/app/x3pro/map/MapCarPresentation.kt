package app.x3pro.map

import android.os.Bundle
import android.view.Display
import android.view.ViewGroup
import android.widget.FrameLayout
import com.mapbox.mapboxsdk.Mapbox
import com.mapbox.mapboxsdk.annotations.MarkerOptions
import com.mapbox.mapboxsdk.camera.CameraPosition
import com.mapbox.mapboxsdk.camera.CameraUpdateFactory
import com.mapbox.mapboxsdk.geometry.LatLng
import com.mapbox.mapboxsdk.maps.MapView
import com.mapbox.mapboxsdk.maps.MapboxMap
import com.mapbox.mapboxsdk.maps.OnMapReadyCallback
import app.x3pro.video.CarScreenPresentation
import app.x3pro.video.LocationProvider

/**
 * MapLibre PROTOTYPE (WS-D): static map + GPS dot on the car VirtualDisplay.
 * No routing, no geocoding, no turn-by-turn. Uses the free OpenFreeMap
 * vector style (no API key). If this fails on the real head unit, the
 * whole map/ package + Mode.MAP + this dependency get deleted.
 *
 * MapLibre 10.3.7 still ships the legacy `com.mapbox.mapboxsdk.*`
 * package names (the `org.maplibre` rename landed in 11.x).
 */
class MapCarPresentation(
    context: android.content.Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private var mapView: MapView? = null
    private var map: MapboxMap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Mapbox.getInstance(context.applicationContext)
        mapView = MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            onCreate(savedInstanceState)
            // Presentation has no onResume hook; resume the GL view here.
            onResume()
            getMapAsync(object : OnMapReadyCallback {
                override fun onMapReady(mapboxMap: MapboxMap) {
                    map = mapboxMap
                    mapboxMap.setStyle("https://tiles.openfreemap.org/styles/liberty") {
                        val loc = LocationProvider.lastLocation(context)
                        if (loc != null) {
                            val target = LatLng(loc.latitude, loc.longitude)
                            mapboxMap.animateCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    CameraPosition.Builder().target(target).zoom(14.0).build()
                                )
                            )
                            mapboxMap.addMarker(MarkerOptions().position(target))
                        }
                    }
                }
            })
        }
        setContentView(FrameLayout(context).apply { addView(mapView!!) })
    }

    override fun onStop() {
        mapView?.onPause()
        mapView?.onStop()
        mapView?.onDestroy()
        mapView = null
        map = null
        super.onStop()
    }
}
