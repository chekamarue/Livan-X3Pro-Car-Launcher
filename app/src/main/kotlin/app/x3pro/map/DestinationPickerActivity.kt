package app.x3pro.map

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.x3pro.R
import app.x3pro.net.HttpGet
import app.x3pro.ui.IconArrowBack
import app.x3pro.ui.theme.X3ProTheme
import com.mapbox.geojson.Point
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Phone-side destination entry for the car map (stage 2): search a place via
 * the free Nominatim demo endpoint (no key, rate-limited), pick a result, and
 * the route to it is fetched and stored for the car presentation. Location
 * permission is requested so the route origin (last GPS fix) is available.
 */
class DestinationPickerActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    private var query by mutableStateOf("")
    private var results by mutableStateOf(emptyList<Place>())
    private var alternatives by mutableStateOf(emptyList<RoutePreview>())
    private var history by mutableStateOf(emptyList<Place>())
    private var loading by mutableStateOf(false)
    private var routing by mutableStateOf(false)
    private var message by mutableStateOf("")
    // Only the latest search/pick may touch state; stale threads are dropped.
    private val searchGeneration = AtomicInteger(0)
    private val pickGeneration = AtomicInteger(0)

    override fun onDestroy() {
        // Invalidate in-flight search/route threads so they cannot touch state
        // (or finish() a destroyed activity) after teardown.
        searchGeneration.incrementAndGet()
        pickGeneration.incrementAndGet()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        history = DestinationHistory.load(this)
        // Voice "navigate to X" (v1.18.0) opens the picker with the text ready.
        intent.getStringExtra(EXTRA_QUERY)?.takeIf { it.isNotBlank() }?.let { q ->
            query = q.take(160)
        }
        val granted = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(
                arrayOf(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
                9,
            )
        }
        setContent { X3ProTheme { DestinationPickerScreen(::search, ::pick, ::chooseAlternative, query, results, alternatives, history, loading, routing, message, onQueryChange = { query = it }, onBack = { finish() }) } }
        // Voice-opened search: run it right away instead of waiting for a key.
        if (query.isNotBlank()) search(query)
    }

    companion object {
        /** Extra for voice "navigate to X" (v1.18.0): pre-fills and runs the search. */
        const val EXTRA_QUERY = "app.x3pro.map.extra.QUERY"
    }

    /** Last-known fix, else one fresh GPS/network update (up to 10 s). Null when none. */
    private fun currentLocation(): android.location.Location? {
        app.x3pro.video.LocationProvider.lastLocation(this)?.let { return it }
        if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return null
        val lm = getSystemService(android.location.LocationManager::class.java) ?: return null
        val latch = java.util.concurrent.CountDownLatch(1)
        var fix: android.location.Location? = null
        val listener = object : android.location.LocationListener {
            override fun onLocationChanged(location: android.location.Location) {
                fix = location
                latch.countDown()
            }
        }
        return try {
            val provider = lm.getProviders(true).firstOrNull {
                it == android.location.LocationManager.GPS_PROVIDER ||
                    it == android.location.LocationManager.NETWORK_PROVIDER
            } ?: return null
            // Main looper: a plain worker thread has no Looper, so the
            // no-Looper overload would drop the one-shot callback.
            lm.requestLocationUpdates(provider, 0L, 0f, listener, android.os.Looper.getMainLooper())
            latch.await(10, java.util.concurrent.TimeUnit.SECONDS)
            fix
        } catch (e: SecurityException) {
            null
        } finally {
            runCatching { lm.removeUpdates(listener) }
        }
    }

    private fun search() {
        val q = query.trim()
        if (q.isEmpty() || loading) return
        loading = true
        message = ""
        val generation = searchGeneration.incrementAndGet()
        thread(name = "map-geocode") {
            val r = runCatching { geocode(q) }
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != searchGeneration.get()) return@runOnUiThread
                loading = false
                results = r.getOrDefault(emptyList())
                if (results.isEmpty()) message = r.exceptionOrNull()?.message ?: getString(R.string.ui_destination_no_results)
            }
        }
    }

    /** Nominatim free endpoint: https://nominatim.openstreetmap.org/search */
    private fun geocode(q: String): List<Place> {
        val url = "https://nominatim.openstreetmap.org/search?" +
            "format=jsonv2&addressdetails=1&limit=8&q=" + URLEncoder.encode(q, "UTF-8")
        val arr = JSONArray(HttpGet.text(url, 10_000, 10_000, 512 * 1024, followRedirects = true))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val address = o.optJSONObject("address")
            val road = address?.optString("road").orEmpty().trim()
            // First locality present, not all concatenated ("Parissuburb").
            val locality = listOfNotNull(address)
                .flatMap { a -> listOf("city", "town", "village", "municipality").map { a.optString(it).trim() } }
                .firstOrNull { it.isNotBlank() }.orEmpty()
            val short = listOf(road, locality).filter { it.isNotBlank() }.joinToString(", ")
            Place(
                name = short.ifBlank { o.optString("display_name") },
                latitude = o.getDouble("lat"),
                longitude = o.getDouble("lon"),
            )
        }.filter { it.name.isNotBlank() }
    }

    private fun pick(place: Place) {
        if (routing) return
        routing = true
        alternatives = emptyList()
        message = ""
        val generation = pickGeneration.incrementAndGet()
        thread(name = "map-route") {
            val r = runCatching {
                val fix = currentLocation()
                    ?: error(getString(R.string.ui_destination_no_location))
                ValhallaRoute.fetch(
                    Point.fromLngLat(fix.longitude, fix.latitude),
                    Point.fromLngLat(place.longitude, place.latitude),
                    place.name,
                )
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != pickGeneration.get()) return@runOnUiThread
                routing = false
                val routes = r.getOrNull()
                if (routes.isNullOrEmpty()) {
                    message = r.exceptionOrNull()?.message ?: getString(R.string.ui_destination_route_failed)
                    return@runOnUiThread
                }
                MapRouteStore.setAlternatives(routes)
                if (routes.size > 1) {
                    // Let the driver pick between the paths instead of silently
                    // taking Valhalla's first.
                    alternatives = routes
                    results = emptyList()
                    message = ""
                } else {
                    Toast.makeText(this, R.string.ui_destination_ready, Toast.LENGTH_SHORT).show()
                    rememberDestination(place)
                    finish()
                }
            }
        }
    }

    /** Pick one of the routes fetched for the current destination. */
    private fun chooseAlternative(index: Int) {
        MapRouteStore.select(index)
        Toast.makeText(this, R.string.ui_destination_ready, Toast.LENGTH_SHORT).show()
        MapRouteStore.route?.let { rememberDestination(it.name, it.destination) }
        finish()
    }

    /** Route committed: remember the place for one-tap repeat trips. */
    private fun rememberDestination(place: Place) {
        history = DestinationHistory.trimmed(history, place)
        DestinationHistory.save(this, place)
    }

    private fun rememberDestination(name: String, destination: Point) {
        rememberDestination(Place(name, destination.latitude(), destination.longitude()))
    }
}

data class Place(val name: String, val latitude: Double, val longitude: Double)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DestinationPickerScreen(
    onSearch: () -> Unit,
    onPick: (Place) -> Unit,
    onChooseAlternative: (Int) -> Unit,
    query: String,
    results: List<Place>,
    alternatives: List<RoutePreview>,
    history: List<Place>,
    loading: Boolean,
    routing: Boolean,
    message: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ui_destination_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(IconArrowBack, stringResource(R.string.ui_nearby_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(R.string.ui_destination_search)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(10.dp))
                Button(
                    onClick = onSearch,
                    enabled = !loading && !routing,
                    modifier = Modifier.height(56.dp),
                ) { Text(stringResource(R.string.ui_destination_search_button)) }
            }
            Spacer(Modifier.height(10.dp))
            if (loading || routing) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurface, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        stringResource(if (routing) R.string.ui_destination_routing else R.string.ui_destination_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (message.isNotBlank()) {
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().padding(top = 4.dp),
            ) {
                if (alternatives.isEmpty() && results.isEmpty() && !loading && !routing && history.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.ui_destination_recent),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(history) { place ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !routing) { onPick(place) },
                        ) {
                            Text(
                                place.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
                if (alternatives.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.ui_destination_alternatives),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(alternatives) { index, route ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().clickable { onChooseAlternative(index) },
                    ) {
                        Text(
                            stringResource(
                                R.string.ui_destination_route_option,
                                RouteProgress.formatDistance(route.distanceMeters),
                                RouteProgress.formatDuration(route.durationSeconds),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(results) { place ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !routing) { onPick(place) },
                    ) {
                        Text(
                            place.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}
