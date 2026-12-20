package app.x3pro.diagnostics

import android.content.Context
import android.location.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/** Trip accumulation math: distance between fixes, max speed, junk-fix rejection. */
class TripLoggerTest {

    @Test
    fun `accumulates distance and max speed across GPS fixes`() {
        val context = mock(Context::class.java)
        TripLogger.start(context)

        val a = fix(speed = 0f, time = 1000L)
        val b = fix(speed = 20f, time = 2000L) // 20 m/s = 72 km/h
        pair(a, b, 500f)
        TripLogger.onLocation(a)
        TripLogger.onLocation(b)
        val c = fix(speed = 10f, time = 3000L)
        pair(b, c, 700f)
        TripLogger.onLocation(c)

        val trip = TripLogger.end(context)
        assertEquals(1200L, trip.distanceM)
        assertEquals(72f, trip.maxKmh, 0.01f)
        assertTrue(trip.hasData)
    }

    @Test
    fun `junk fixes (poor accuracy, stationary noise) are rejected`() {
        val context = mock(Context::class.java)
        TripLogger.start(context)

        val junk = fix(accuracy = 200f, speed = 25f, time = 1000L)
        val after = fix(speed = 0f, time = 1100L)
        pair(junk, after, 900f) // would-be 900m, but accuracy 200 > 50 -> skipped
        TripLogger.onLocation(junk)

        val a = fix(speed = 0.2f, time = 2000L) // 0.72 km/h -> below the 1.5 km/h noise floor
        val b = fix(speed = 15f, time = 3000L)
        pair(a, b, 800f)
        TripLogger.onLocation(a)
        TripLogger.onLocation(b)

        val trip = TripLogger.end(context)
        assertEquals(800L, trip.distanceM)
        assertEquals(54f, trip.maxKmh, 0.01f) // 15 m/s
    }

    @Test
    fun `a trip that never moved has duration but no distance`() {
        val context = mock(Context::class.java)
        TripLogger.start(context)
        TripLogger.onLocation(fix(speed = 0f, time = 1000L))

        val trip = TripLogger.end(context)
        assertEquals(0L, trip.distanceM)
        assertTrue(trip.durationMs > 0)
        assertTrue(trip.hasData) // a recorded (empty) trip is still data
    }

    private fun fix(speed: Float, time: Long, accuracy: Float = 5f): Location = mock<Location>().also {
        `when`(it.speed).thenReturn(speed)
        `when`(it.hasSpeed()).thenReturn(true)
        `when`(it.time).thenReturn(time)
        `when`(it.accuracy).thenReturn(accuracy)
        `when`(it.hasAccuracy()).thenReturn(true)
    }

    /** Stub the distanceTo pair so either fix can be the "previous" one. */
    private fun pair(a: Location, b: Location, meters: Float) {
        `when`(a.distanceTo(b)).thenReturn(meters)
        `when`(b.distanceTo(a)).thenReturn(meters)
    }
}