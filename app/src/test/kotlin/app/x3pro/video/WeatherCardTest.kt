package app.x3pro.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCardTest {

    @Test
    fun cacheEntryRoundTripsThroughJson() {
        val entry = WeatherCard.CacheEntry("Rabat, MA", "21.5°C", 1_700_000_000_000L)
        val restored = WeatherCard.CacheEntry.fromJson(entry.toJson())
        assertEquals(entry, restored)
    }

    @Test
    fun corruptCacheJsonReadsAsNull() {
        assertNull(WeatherCard.CacheEntry.fromJson("not json"))
        assertNull(WeatherCard.CacheEntry.fromJson("{}"))
    }

    @Test
    fun temperatureFormatsWholeAndDecimalValues() {
        assertEquals("12°C", WeatherCard.formatTemperature(12.0, imperial = false))
        assertEquals("12.5°C", WeatherCard.formatTemperature(12.54, imperial = false))
        assertEquals("-3°C", WeatherCard.formatTemperature(-3.0, imperial = false))
        assertEquals("-3.5°C", WeatherCard.formatTemperature(-3.46, imperial = false))
        assertEquals("72°F", WeatherCard.formatTemperature(72.0, imperial = true))
    }

    @Test
    fun minimumRefreshKeepsFreeTierLimitsComfortable() {
        assertTrue(WeatherCard.MIN_REFRESH_MS >= 15 * 60 * 1000L)
    }
}