package app.x3pro.video

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardModeTest {

    @Test
    fun entersDrivingAboveThreshold() {
        val out = DashboardMode.decide(
            DashboardMode.Sample(speedKmh = 24f, fixTimeMs = 1_000L, nowMs = 2_000L)
        )
        assertEquals(DashboardMode.State.DRIVING, out.state)
    }

    @Test
    fun drivingHysteresisHoldsForFiveSeconds() {
        val held = DashboardMode.decide(
            DashboardMode.Sample(
                speedKmh = 5f,
                fixTimeMs = 10_000L,
                nowMs = 10_000L,
                wasDriving = true,
            )
        )
        assertEquals(DashboardMode.State.DRIVING, held.state)
        val stillDriving = DashboardMode.decide(
            DashboardMode.Sample(
                speedKmh = 5f,
                fixTimeMs = 13_000L,
                nowMs = 13_000L,
                wasDriving = true,
                belowDrivingSinceMs = held.belowDrivingSinceMs,
            )
        )
        assertEquals(DashboardMode.State.DRIVING, stillDriving.state)
        val exited = DashboardMode.decide(
            DashboardMode.Sample(
                speedKmh = 5f,
                fixTimeMs = 16_000L,
                nowMs = 16_000L,
                wasDriving = true,
                belowDrivingSinceMs = held.belowDrivingSinceMs,
            )
        )
        assertEquals(DashboardMode.State.UNKNOWN, exited.state)
    }

    @Test
    fun parkedWhenFixIsStale() {
        val out = DashboardMode.decide(
            DashboardMode.Sample(speedKmh = 0f, fixTimeMs = 1_000L, nowMs = 70_000L)
        )
        assertEquals(DashboardMode.State.PARKED, out.state)
    }

    @Test
    fun parkedAfterThirtySecondsStill() {
        val first = DashboardMode.decide(
            DashboardMode.Sample(speedKmh = 0f, fixTimeMs = 10_000L, nowMs = 10_000L)
        )
        assertEquals(DashboardMode.State.UNKNOWN, first.state)
        val parked = DashboardMode.decide(
            DashboardMode.Sample(speedKmh = 0f, fixTimeMs = 40_000L, nowMs = 40_000L, stillSinceMs = first.stillSinceMs)
        )
        assertEquals(DashboardMode.State.PARKED, parked.state)
    }
}
