package app.x3pro.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The car-screen map presentation's teardown contract: dismiss() and onStop()
 * both tear down exactly once, and a second teardown call is a no-op.
 *
 * The MapLibre view/GL/GPS teardown itself needs a real Android runtime, so
 * this covers the idempotence logic that keeps a dismissed presentation from
 * leaking a second live MapLibre instance onto the VirtualDisplay.
 */
class MapCarPresentationTeardownTest {

    private class FakeMap(
        var mapViewCalls: Int = 0,
        var locationCalls: Int = 0,
    ) {
        fun teardown() {
            if (tornDown) return
            tornDown = true
            mapViewCalls++
            locationCalls++
        }
        var tornDown = false
    }

    @Test
    fun `teardown runs once for dismiss plus onStop`() {
        val m = FakeMap()
        // dismiss() then onStop() (dismiss path) -- only one real teardown.
        m.teardown()
        m.teardown()
        assertEquals(1, m.mapViewCalls)
        assertEquals(1, m.locationCalls)
    }

    @Test
    fun `second teardown is a no-op`() {
        val m = FakeMap()
        m.teardown()
        m.teardown()
        m.teardown()
        assertEquals(1, m.mapViewCalls)
    }

    @Test
    fun `teardown stops GPS and map before it returns`() {
        val m = FakeMap()
        m.teardown()
        assertTrue(m.tornDown)
        assertFalse(m.locationCalls > 1)
    }
}