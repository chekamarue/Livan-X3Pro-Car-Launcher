package app.x3pro.video

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import app.x3pro.R
import app.x3pro.net.HttpGet
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional weather card for the car home (off by default).
 *
 * Provider: Open-Meteo free API (keyless). Per its terms, use here is
 * non-commercial, rate-limited, and data is CC-BY 4.0 -- hence the visible
 * "Weather data by Open-Meteo.com" attribution and the conservative
 * [MIN_REFRESH_MS] between network calls.
 *
 * Privacy: the user types a city; it is only ever sent to Open-Meteo. No
 * location permission, no background updates, nothing logged. The last
 * successful result is cached on disk and shown as stale data while offline.
 */
object WeatherCard {

    const val ENABLE_KEY = "car_weather_enabled"
    const val CITY_KEY = "car_weather_city"
    const val UNITS_KEY = "car_weather_units"
    const val ATTRIBUTION = "Weather data by Open-Meteo.com"

    /** Keep the free-tier rate limits comfortable: at most one refresh per 30 min. */
    const val MIN_REFRESH_MS = 30 * 60 * 1000L
    private const val CACHE_FILE = "weather_cache.json"

    data class Snapshot(
        val label: String,
        val temperature: String,
        val updatedAt: Long,
        val stale: Boolean,
        val loading: Boolean,
    )

    /** Pure cache record: no Context, so it is unit-testable on the JVM. */
    data class CacheEntry(
        val label: String,
        val temperature: String,
        val updatedAt: Long,
    ) {
        fun toJson(): String = JSONObject()
            .put("label", label)
            .put("temperature", temperature)
            .put("updatedAt", updatedAt)
            .toString()

        companion object {
            fun fromJson(json: String): CacheEntry? = runCatching {
                val obj = JSONObject(json)
                CacheEntry(
                    label = obj.getString("label"),
                    temperature = obj.getString("temperature"),
                    updatedAt = obj.getLong("updatedAt"),
                )
            }.getOrNull()
        }
    }

    @Volatile private var latest: Snapshot? = null
    // Atomic check-and-set, not a bare Boolean: two refresh() calls landing
    // together used to both pass a plain `if (inFlight)` and start duplicate
    // fetch threads.
    private val inFlight = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun enabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(ENABLE_KEY, false)

    fun city(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString(CITY_KEY, "")?.trim().orEmpty()

    fun units(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString(UNITS_KEY, "metric") ?: "metric"

    fun snapshot(): Snapshot? = latest

    /** Loads the disk cache into memory; safe to call repeatedly. */
    fun loadCache(context: Context) {
        val entry = readCache(context) ?: return
        latest = Snapshot(entry.label, entry.temperature, entry.updatedAt, stale = false, loading = false)
    }

    /** Drops the in-memory and disk caches (used when the city or units change). */
    fun clearCache(context: Context) {
        latest = null
        runCatching { File(cacheDir(context), CACHE_FILE).delete() }
    }

    fun refresh(context: Context, onDone: () -> Unit = {}) {
        if (!inFlight.compareAndSet(false, true)) return
        val city = city(context)
        val units = units(context)
        if (city.isBlank()) {
            latest = Snapshot(context.getString(R.string.car_weather_need_city), "", 0L, stale = false, loading = false)
            inFlight.set(false)
            mainHandler.post(onDone)
            return
        }
        val cached = latest ?: readCache(context)?.let {
            Snapshot(it.label, it.temperature, it.updatedAt, stale = false, loading = false)
        }
        if (cached != null && System.currentTimeMillis() - cached.updatedAt < MIN_REFRESH_MS && !cached.stale) {
            latest = cached
            inFlight.set(false)
            mainHandler.post(onDone)
            return
        }
        latest = cached?.copy(loading = true) ?: Snapshot("", "", 0L, stale = false, loading = true)
        Thread {
            try {
                val result = runCatching { fetch(city, units) }
                latest = result.fold(
                    onSuccess = { (place, temp) ->
                        val entry = CacheEntry(place, temp, System.currentTimeMillis())
                        writeCache(context, entry)
                        Snapshot(entry.label, entry.temperature, entry.updatedAt, stale = false, loading = false)
                    },
                    onFailure = {
                        // Offline in the car is normal: keep showing the last good
                        // value, flagged stale, instead of blanking the card.
                        cached?.copy(stale = true, loading = false)
                            ?: Snapshot(city, "", 0L, stale = true, loading = false)
                    },
                )
            } finally {
                inFlight.set(false)
                // The callback updates TextViews, so it must run on the main
                // thread -- never on the fetch thread's finally block.
                mainHandler.post(onDone)
            }
        }.start()
    }

    private fun fetch(city: String, units: String): Pair<String, String> {
        val geoUrl = "https://geocoding-api.open-meteo.com/v1/search" +
            "?name=${URLEncoder.encode(city, "UTF-8")}&count=1&format=json"
        val first = JSONObject(download(geoUrl))
            .optJSONArray("results")?.optJSONObject(0) ?: error("city not found")
        val lat = first.getDouble("latitude")
        val lon = first.getDouble("longitude")
        val name = first.optString("name", city)
        val country = first.optString("country", "")
        val imperial = units == "imperial"
        val weatherUrl = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon&current=temperature_2m" +
            "&temperature_unit=" + if (imperial) "fahrenheit" else "celsius" +
            "&timezone=auto"
        val current = JSONObject(download(weatherUrl)).optJSONObject("current") ?: error("no weather data")
        val temp = current.optDouble("temperature_2m")
        if (temp.isNaN()) error("no temperature")
        val place = if (country.isBlank()) name else "$name, $country"
        return place to formatTemperature(temp, imperial)
    }

    private fun download(url: String): String =
        HttpGet.text(url, connectMs = 8_000, readMs = 12_000, maxBytes = 256 * 1024)

    private fun cacheDir(context: Context): File = File(context.filesDir, "weather")

    private fun readCache(context: Context): CacheEntry? =
        runCatching { File(cacheDir(context), CACHE_FILE).takeIf { it.exists() }?.readText() }
            .getOrNull()?.let(CacheEntry::fromJson)

    private fun writeCache(context: Context, entry: CacheEntry) {
        runCatching {
            val dir = cacheDir(context)
            if (!dir.exists()) dir.mkdirs()
            File(dir, CACHE_FILE).writeText(entry.toJson())
        }
    }

    /** Locale-neutral ("12.5") so °C/°F readings stay readable in every locale. */
    internal fun formatTemperature(value: Double, imperial: Boolean): String {
        val rounded = if (value - value.toLong().toDouble() >= 0.0) {
            Math.round(value * 10) / 10.0
        } else {
            -Math.round(-value * 10) / 10.0
        }
        val text = if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
        return "$text°" + if (imperial) "F" else "C"
    }
}