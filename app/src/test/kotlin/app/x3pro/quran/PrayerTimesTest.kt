package app.x3pro.quran

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prayer time sanity: ordered times, plausible Fajr/Maghrib, next-prayer wrap. */
class PrayerTimesTest {

    private fun calendar(y: Int, m: Int, d: Int) = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        set(y, m, d, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }

    @Test
    fun `casablanca summer times are ordered and plausible`() {
        // 2026-07-01, Casablanca ~33.57N, -7.59E, MWL.
        val t = PrayerCalc.forDay(33.57, -7.59, PrayerMethod.MWL, calendar(2026, 6, 1))
        assertEquals(5, t.prayers.size)
        val times = t.prayers.map { it.atMillis }
        assertEquals(times.sorted(), times)
        val start = calendar(2026, 6, 1).timeInMillis
        // Times are computed for the device zone, so "the same day" must be the
        // device's day, not the UTC day the test calendar happens to sit in.
        val dayStart = Calendar.getInstance().apply {
            timeInMillis = start
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        t.prayers.forEach {
            assertTrue(it.name.name, it.atMillis >= dayStart && it.atMillis < dayStart + PrayerTimes.DAY_MS)
        }
    }

    @Test
    fun `near equator all five prayers are produced`() {
        val t = PrayerCalc.forDay(0.0, 0.0, PrayerMethod.KARACHI, calendar(2026, 0, 15))
        assertEquals(5, t.prayers.size)
    }

    @Test
    fun `next prayer wraps to tomorrow when the day is over`() {
        val t = PrayerCalc.forDay(33.57, -7.59, PrayerMethod.MWL, calendar(2026, 6, 1))
        val last = t.prayers.last().atMillis
        val n = t.next(last + 60_000)
        assertNotNull(n)
        assertEquals(t.prayers.first().name, n!!.name)
        assertTrue("wrapped time must be in the future", n.atMillis > last + 60_000)
        assertTrue(t.minutesToNext(last + 60_000)!! > 0)
    }

    @Test
    fun `casablanca dhuhr is close to solar noon`() {
        // Dhuhr = solar transit + 1 min. Casablanca is ~7.6 deg west, on UTC+1
        // in July, so true local noon lands near 13:30; the equation of time
        // only moves it by minutes. A sign/wrap error pushes it far outside.
        val t = PrayerCalc.forDay(33.57, -7.59, PrayerMethod.MWL, calendar(2026, 6, 1))
        val dhuhr = t.prayers.first { it.name == PrayerName.DHUHR }.atMillis
        val minutes = ((dhuhr - t.prayers.first().atMillis) / 60_000L) % (24 * 60)
        assertTrue("dhuhr offset $minutes min", minutes in (12 * 60 + 50)..(14 * 60 + 10))
    }

    @Test
    fun `umm al qura isha is 90 minutes after maghrib`() {
        val t = PrayerCalc.forDay(21.4, 39.8, PrayerMethod.UMM_AL_QURA, calendar(2026, 2, 10))
        val maghrib = t.prayers.first { it.name == PrayerName.MAGHRIB }.atMillis
        val isha = t.prayers.first { it.name == PrayerName.ISHA }.atMillis
        assertEquals(90, ((isha - maghrib) / 60_000).toInt())
    }
}
