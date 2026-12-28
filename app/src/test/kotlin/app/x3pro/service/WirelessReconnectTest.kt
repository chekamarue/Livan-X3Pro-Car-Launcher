package app.x3pro.service

import app.x3pro.connection.CarLink
import app.x3pro.connection.ConnectionPhase
import app.x3pro.connection.ConnectionSnapshot
import app.x3pro.connection.WirelessPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mid-session wireless reconnect window + backoff rules (v1.5.9). */
class WirelessReconnectTest {

    @Test
    fun `backoff doubles then caps at 60s`() {
        assertEquals(10_000L, UsbLinkForegroundService.reconnectDelayMs(1))
        assertEquals(20_000L, UsbLinkForegroundService.reconnectDelayMs(2))
        assertEquals(40_000L, UsbLinkForegroundService.reconnectDelayMs(3))
        assertEquals(60_000L, UsbLinkForegroundService.reconnectDelayMs(4))
        assertEquals(60_000L, UsbLinkForegroundService.reconnectDelayMs(5))
        assertEquals(60_000L, UsbLinkForegroundService.reconnectDelayMs(100))
    }

    @Test
    fun `failed attempt inside window retries, outside gives up`() {
        val windowEnd = 1_800_000L
        assertNull(UsbLinkForegroundService.afterFailedAttempt(windowEnd, 0L))
        assertNull(UsbLinkForegroundService.afterFailedAttempt(windowEnd, windowEnd - 1))
        assertEquals(WirelessPhase.FAILED, UsbLinkForegroundService.afterFailedAttempt(windowEnd, windowEnd))
        assertEquals(WirelessPhase.FAILED, UsbLinkForegroundService.afterFailedAttempt(windowEnd, windowEnd + 1))
    }

    @Test
    fun `wireless transport errors keep reconnect service alive`() {
        val error = ConnectionSnapshot(phase = ConnectionPhase.ERROR)
        assertEquals(true, UsbLinkForegroundService.shouldStopServiceOnError(error.copy(link = CarLink.CABLE)))
        assertEquals(false, UsbLinkForegroundService.shouldStopServiceOnError(error.copy(link = CarLink.WIRELESS)))
    }

    @Test
    fun `session drop reset threshold stays at four failures`() {
        assertEquals(4, UsbLinkForegroundService.wirelessSessionFailureResetCount())
    }

    @Test
    fun `car closed reasons are distinguished from connect failures`() {
        // The head unit dropping its own sockets -- retry fast, don't reset.
        assertEquals(true, UsbLinkForegroundService.isCarClosedReason("car closed tcp:10922"))
        assertEquals(true, UsbLinkForegroundService.isCarClosedReason("Car Closed TCP:10921"))
        // Real connect failures still count toward the reset threshold.
        assertEquals(false, UsbLinkForegroundService.isCarClosedReason("read failed on tcp:10922: Socket closed"))
        assertEquals(false, UsbLinkForegroundService.isCarClosedReason("connection timed out"))
        assertEquals(false, UsbLinkForegroundService.isCarClosedReason("stopped by user"))
    }
}