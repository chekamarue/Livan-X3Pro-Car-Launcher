package app.x3pro.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Identity normalization for car-profile auto-load: what CarProfiles matches
 * a connecting car against the saved "Carbit/CarbitDriverOversea" pair or a
 * wireless car name.
 */
class CarProfilesIdentityTest {

    @Test
    fun `a manufacturer and model pair stays as-is`() {
        assertEquals("Carbit/CarbitDriverOversea", CarProfiles.normalizeIdentity("Carbit/CarbitDriverOversea"))
    }

    @Test
    fun `missing halves collapse instead of leaving an empty side`() {
        assertEquals("Carbit", CarProfiles.normalizeIdentity("Carbit/"))
        assertEquals("CarbitDriverOversea", CarProfiles.normalizeIdentity("/CarbitDriverOversea"))
        assertEquals("Carbit/CarbitDriverOversea", CarProfiles.normalizeIdentity(" Carbit / CarbitDriverOversea "))
    }

    @Test
    fun `blank or empty input is no identity`() {
        assertNull(CarProfiles.normalizeIdentity(null))
        assertNull(CarProfiles.normalizeIdentity(""))
        assertNull(CarProfiles.normalizeIdentity("  "))
        assertNull(CarProfiles.normalizeIdentity("/"))
    }

    @Test
    fun `a wireless car name passes through unchanged`() {
        assertEquals("My Car", CarProfiles.normalizeIdentity("My Car"))
    }
}