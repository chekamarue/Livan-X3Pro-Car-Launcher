package app.x3pro.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyGateTest {
    @Test
    fun `silence never wakes`() {
        assertFalse(EnergyGate.shouldWake(0.0, listOf(10.0, 12.0, 11.0)))
        assertFalse(EnergyGate.shouldWake(49.0, emptyList()))
    }

    @Test
    fun `loud frame above floor wakes`() {
        assertTrue(EnergyGate.shouldWake(400.0, listOf(10.0, 12.0, 11.0, 13.0)))
    }

    @Test
    fun `frame near floor does not wake`() {
        assertFalse(EnergyGate.shouldWake(30.0, listOf(10.0, 12.0, 11.0, 13.0)))
    }

    @Test
    fun `first frame with no history needs only the absolute floor`() {
        assertTrue(EnergyGate.shouldWake(60.0, emptyList()))
    }

    @Test
    fun `frame energy is mean square`() {
        assertTrue(kotlin.math.abs(EnergyGate.frameEnergy(shortArrayOf(100, -100, 0)) - 6666.67) < 1.0)
        assertTrue(EnergyGate.frameEnergy(shortArrayOf()) == 0.0)
    }
}
