package app.x3pro.map

import android.os.Bundle
import android.view.Display
import android.view.ViewGroup
import android.widget.FrameLayout
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.OnMapReadyCallback
import app.x3pro.video.CarScreenPresentation
import app.x3pro.video.LocationProvider

/**
 * MapLibre PROTOTYPE (WS-D): static map + GPS dot on the car VirtualDisplay.
 * No routing, no geocoding, no turn-by-turn. Uses the free OpenFreeMap
 * vector style (no API key). If this fails on the real head unit, the
 * whole map/ package + Mode.MAP + this dependency get deleted.
 */
class MapCarPresentation(
    context: android.content.Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private var mapView: MapView? = null
    private var map: MapLibreMap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(context.applicationContext)
        mapView = MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            onCreate(savedInstanceState)
            // Presentation has no onResume hook; resume the GL view here.
            onResume()
            getMapAsync(object : OnMapReadyCallback {
                override fun onMapReady(mapLibreMap: MapLibreMap) {
                    map = mapLibreMap
                    mapLibreMap.setStyle("https://tiles.openfreemap.org/styles/liberty") {
                        val loc = LocationProvider.lastLocation(context)
                        if (loc != null) {
                            val target = LatLng(loc.latitude, loc.longitude)
                            mapLibreMap.animateCamera(
                                org.maplibre.android.camera.CameraUpdateFactory
                                    .newCameraPosition(CameraPosition.Builder().target(target).zoom(14.0).build()),
                            )
                            mapLibreMap.addMarker(MarkerOptions().position(target))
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
