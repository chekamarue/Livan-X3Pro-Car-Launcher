package app.x3pro.video

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import app.x3pro.R
import app.x3pro.i18n.AppLanguage
import app.x3pro.net.HttpGet
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.DateFormatSymbols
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
    const val STALE_RETRY_MS = 5 * 60 * 1000L
    private const val CACHE_FILE = "weather_cache.json"

    data class ForecastDay(
        val isoDate: String,
        val weatherCode: Int,
        val maxTemperature: String,
        val minTemperature: String,
        val isDay: Boolean = true,
    ) {
        fun dayLabel(context: Context): String = runCatching {
            val lang = AppLanguage.locale(context)
            val names = DateFormatSymbols.getInstance(lang).shortWeekdays
            val day = java.time.LocalDate.parse(isoDate).dayOfWeek.value % 7 + 1
            names[day].orEmpty().replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(lang) else it.toString()
            }
        }.getOrElse { isoDate }

        fun summary(context: Context): String =
            context.getString(R.string.car_weather_forecast_format, maxTemperature, minTemperature)
    }

    data class Snapshot(
        val label: String,
        val temperature: String,
        val condition: String,
        val todayHigh: String,
        val todayLow: String,
        val isDay: Boolean,
        val updatedAt: Long,
        val stale: Boolean,
        val loading: Boolean,
        val forecast: List<ForecastDay>,
        val weatherCode: Int = -1,
    )

    /** Pure cache record: no Context, so it is unit-testable on the JVM. */
    data class CacheEntry(
        val label: String,
        val temperature: String,
        val condition: String,
        val todayHigh: String,
        val todayLow: String,
        val isDay: Boolean,
        val updatedAt: Long,
        val forecast: List<ForecastDay>,
        val weatherCode: Int = -1,
    ) {
        fun toJson(): String = JSONObject()
            .put("label", label)
            .put("temperature", temperature)
            .put("condition", condition)
            .put("todayHigh", todayHigh)
            .put("todayLow", todayLow)
            .put("isDay", isDay)
            .put("updatedAt", updatedAt)
            .put("weatherCode", weatherCode)
            .put("forecast", JSONArray().apply {
                forecast.forEach {
                    put(JSONObject()
                        .put("isoDate", it.isoDate)
                        .put("weatherCode", it.weatherCode)
                        .put("maxTemperature", it.maxTemperature)
                        .put("minTemperature", it.minTemperature)
                                .put("isDay", it.isDay))
                }
            })
            .toString()

        companion object {
            fun fromJson(json: String): CacheEntry? = runCatching {
                val obj = JSONObject(json)
                CacheEntry(
                    label = obj.getString("label"),
                    temperature = obj.getString("temperature"),
                    condition = obj.optString("condition", ""),
                    todayHigh = obj.optString("todayHigh", ""),
                    todayLow = obj.optString("todayLow", ""),
                    isDay = obj.optBoolean("isDay", true),
                    updatedAt = obj.getLong("updatedAt"),
                    weatherCode = obj.optInt("weatherCode", -1),
                    forecast = obj.optJSONArray("forecast").toForecastDays(),
                )
            }.getOrNull()

            private fun JSONArray?.toForecastDays(): List<ForecastDay> {
                if (this == null) return emptyList()
                return buildList {
                    for (i in 0 until length()) {
                        val item = optJSONObject(i) ?: continue
                        add(
                            ForecastDay(
                                isoDate = item.getString("isoDate"),
                                weatherCode = item.optInt("weatherCode", -1),
                                maxTemperature = item.getString("maxTemperature"),
                                minTemperature = item.getString("minTemperature"),
                                isDay = item.optBoolean("isDay", true),
                            )
                        )
                    }
                }
            }
        }
    }

    private data class FetchResult(
        val place: String,
        val temperature: String,
        val condition: String,
        val todayHigh: String,
        val todayLow: String,
        val isDay: Boolean,
        val forecast: List<ForecastDay>,
        val weatherCode: Int,
    )

    @Volatile private var latest: Snapshot? = null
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
        latest = readCache(context)?.toSnapshot(stale = false, loading = false)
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
            latest = Snapshot(
                label = context.getString(R.string.car_weather_need_city),
                temperature = "",
                condition = "",
                todayHigh = "",
                todayLow = "",
                isDay = true,
                updatedAt = 0L,
                stale = false,
                loading = false,
                forecast = emptyList(),
            )
            inFlight.set(false)
            mainHandler.post(onDone)
            return
        }
        val cached = latest ?: readCache(context)?.toSnapshot(stale = false, loading = false)
        // A stale flag (previous fetch failed) used to skip the 30-min guard
        // entirely, so every home rebuild re-fetched -- wallpaper rotation
        // alone hit Open-Meteo once a minute. Stale retries get their own
        // shorter backoff instead.
        val age = System.currentTimeMillis() - (cached?.updatedAt ?: 0L)
        val served = cached != null && (
            (!cached.stale && age < MIN_REFRESH_MS) ||
                (cached.stale && age < STALE_RETRY_MS)
            )
        if (served) {
            latest = cached
            inFlight.set(false)
            mainHandler.post(onDone)
            return
        }
        latest = cached?.copy(loading = true) ?: Snapshot(
            label = "",
            temperature = "",
            condition = "",
            todayHigh = "",
            todayLow = "",
            isDay = true,
            updatedAt = 0L,
            stale = false,
            loading = true,
            forecast = emptyList(),
        )
        Thread {
            try {
                val result = runCatching { fetch(context, city, units) }
                latest = result.fold(
                    onSuccess = {
                        val entry = CacheEntry(
                            label = it.place,
                            temperature = it.temperature,
                            condition = it.condition,
                            todayHigh = it.todayHigh,
                            todayLow = it.todayLow,
                            isDay = it.isDay,
                            updatedAt = System.currentTimeMillis(),
                            forecast = it.forecast,
                            weatherCode = it.weatherCode,
                        )
                        writeCache(context, entry)
                        entry.toSnapshot(stale = false, loading = false)
                    },
                    onFailure = {
                        cached?.copy(stale = true, loading = false)
                            ?: Snapshot(city, "", "", "", "", true, 0L, stale = true, loading = false, forecast = emptyList())
                    },
                )
            } finally {
                inFlight.set(false)
                mainHandler.post(onDone)
            }
        }.start()
    }

    private fun fetch(context: Context, city: String, units: String): FetchResult {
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
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&forecast_days=4" +
            "&temperature_unit=" + if (imperial) "fahrenheit" else "celsius" +
            "&timezone=auto"
        val weather = JSONObject(download(weatherUrl))
        val current = weather.optJSONObject("current") ?: error("no weather data")
        val daily = weather.optJSONObject("daily") ?: error("no forecast data")
        val temp = current.optDouble("temperature_2m")
        if (temp.isNaN()) error("no temperature")
        val currentCode = current.optInt("weather_code", -1)
        val isDay = current.optInt("is_day", 1) != 0
        val times = daily.optJSONArray("time") ?: error("no forecast dates")
        val codes = daily.optJSONArray("weather_code") ?: error("no forecast codes")
        val isDayArr = daily.optJSONArray("is_day")
        val highs = daily.optJSONArray("temperature_2m_max") ?: error("no forecast highs")
        val lows = daily.optJSONArray("temperature_2m_min") ?: error("no forecast lows")
        val place = if (country.isBlank()) name else "$name, $country"
        val forecast = buildList {
            val count = minOf(times.length(), codes.length(), highs.length(), lows.length())
            for (i in 1 until minOf(count, 4)) {
                val high = highs.optDouble(i)
                val low = lows.optDouble(i)
                if (high.isNaN() || low.isNaN()) continue
                add(
                    ForecastDay(
                        isoDate = times.getString(i),
                        weatherCode = codes.optInt(i, -1),
                        maxTemperature = formatTemperature(high, imperial),
                        minTemperature = formatTemperature(low, imperial),
                        isDay = isDayArr?.optInt(i, 1) != 0,
                    )
                )
            }
        }
        val todayHigh = highs.optDouble(0)
        val todayLow = lows.optDouble(0)
        return FetchResult(
            place = place,
            temperature = formatTemperature(temp, imperial),
            condition = describeWeatherCode(context, currentCode),
            todayHigh = if (todayHigh.isNaN()) "" else formatTemperature(todayHigh, imperial),
            todayLow = if (todayLow.isNaN()) "" else formatTemperature(todayLow, imperial),
            isDay = isDay,
            forecast = forecast,
            weatherCode = currentCode,
        )
    }

    private fun CacheEntry.toSnapshot(stale: Boolean, loading: Boolean) = Snapshot(
        label = label,
        temperature = temperature,
        condition = condition,
        todayHigh = todayHigh,
        todayLow = todayLow,
        isDay = isDay,
        updatedAt = updatedAt,
        stale = stale,
        loading = loading,
        forecast = forecast,
        weatherCode = weatherCode,
    )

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

    internal fun formatTemperature(value: Double, imperial: Boolean): String {
        val rounded = if (value - value.toLong().toDouble() >= 0.0) {
            Math.round(value * 10) / 10.0
        } else {
            -Math.round(-value * 10) / 10.0
        }
        val text = if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
        return "$text°" + if (imperial) "F" else "C"
    }

    internal fun describeWeatherCode(context: Context, code: Int): String = when (code) {
        0 -> context.getString(R.string.car_weather_code_clear)
        1 -> context.getString(R.string.car_weather_code_mostly_clear)
        2 -> context.getString(R.string.car_weather_code_partly_cloudy)
        3 -> context.getString(R.string.car_weather_code_overcast)
        45, 48 -> context.getString(R.string.car_weather_code_fog)
        51, 53, 55, 56, 57 -> context.getString(R.string.car_weather_code_drizzle)
        61, 63, 65, 66, 67, 80, 81, 82 -> context.getString(R.string.car_weather_code_rain)
        71, 73, 75, 77, 85, 86 -> context.getString(R.string.car_weather_code_snow)
        95, 96, 99 -> context.getString(R.string.car_weather_code_thunder)
        else -> context.getString(R.string.car_weather_code_unknown)
    }

    /** Vector icon for an Open-Meteo weather code; night variants when [isDay] is false. */
    internal fun iconForWeatherCode(code: Int, isDay: Boolean): Int = when (code) {
        0, 1 -> if (isDay) R.drawable.ic_weather_sunny else R.drawable.ic_weather_clear_night
        2 -> if (isDay) R.drawable.ic_weather_partly_cloudy else R.drawable.ic_weather_partly_cloudy_night
        3 -> R.drawable.ic_weather_cloudy
        45, 48 -> R.drawable.ic_weather_fog
        51, 53, 55, 56, 57, 61, 63, 80, 81 -> R.drawable.ic_weather_rain
        65, 66, 67, 82 -> R.drawable.ic_weather_heavy_rain
        71, 73, 75, 77, 85, 86 -> R.drawable.ic_weather_snow
        95, 96, 99 -> R.drawable.ic_weather_thunderstorm
        else -> R.drawable.ic_weather_cloudy
    }
}
