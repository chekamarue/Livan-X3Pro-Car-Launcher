package app.x3pro.prayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrayerTimesTest {
    // Mecca, 2026-12-24 (UTC+3). MWL angles, Shafi Asr.
    @Test
    fun meccaMidwinter() {
        val r = PrayerTimes.compute(2026, 12, 24, 21.4225, 39.8262, 0.0, 3.0, PrayerParams(18.0, 17.0, 0.0, 0.0), 1)
        assertEquals("05:36", r.fajr)
        assertEquals("06:55", r.sunrise)
        assertEquals("12:20", r.dhuhr)
        assertEquals("15:24", r.asr)
        assertEquals("17:45", r.maghrib)
        assertEquals("19:00", r.isha)
        assertEquals(6, r.minutes.size)
        assertTrue(r.minutes.values.all { it in 0..1439 })
    }

    // Algiers, summer solstice (UTC+1). Long days: fajr/isha still computable.
    @Test
    fun algiersSummerSolstice() {
        val r = PrayerTimes.compute(2026, 6, 21, 36.7372, 3.0865, 0.0, 1.0, PrayerParams(18.0, 17.0, 0.0, 0.0), 1)
        assertEquals("03:37", r.fajr)
        assertEquals("05:29", r.sunrise)
        assertEquals("12:49", r.dhuhr)
        assertEquals("16:41", r.asr)
        assertEquals("20:10", r.maghrib)
        assertEquals("21:54", r.isha)
    }

    // Makkah method: isha is 90 minutes after maghrib.
    @Test
    fun makkahMethodIshaOffset() {
        val r = PrayerTimes.compute(2026, 12, 24, 21.4225, 39.8262, 0.0, 3.0, PrayerParams(18.5, 0.0, 90.0, 0.0), 1)
        assertEquals(90, r.minutes.getValue("isha") - r.minutes.getValue("maghrib"))
    }

    // High latitude: sun never reaches 18 deg in summer; fallback must produce times.
    @Test
    fun highLatitudeFallback() {
        val r = PrayerTimes.compute(2026, 6, 21, 65.0, 25.0, 0.0, 3.0, PrayerParams(18.0, 17.0, 0.0, 0.0), 1)
        assertTrue(r.fajr != "--:--" && r.isha != "--:--")
        assertTrue(r.minutes.getValue("fajr") < r.minutes.getValue("sunrise"))
    }

    @Test
    fun methodsTableCoversCommonRegions() {
        for (key in listOf("mwl", "isna", "makkah", "algeria", "morocco", "turkey", "uoif")) {
            assertTrue("missing $key", PrayerMethods.ALL.any { it.key == key })
        }
        assertEquals(PrayerMethods.ALL[1].params, PrayerMethods.params("unknown"))
    }
}
