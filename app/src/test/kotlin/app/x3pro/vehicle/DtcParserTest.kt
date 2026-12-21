package app.x3pro.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcParserTest {

    @Test
    fun `rejects malformed codes`() {
        for (bad in listOf("", "P0", "P01", "P012", "P01234", "A0123", "P01G3", "P-0123", "garbage", "0xZZZZ")) {
            assertTrue("should reject '$bad'", DtcParser.parse(bad) is DtcParser.DtcResult.Invalid)
        }
    }

    @Test
    fun `generic powertrain code is generic and has a description`() {
        val result = DtcParser.parse("P0123") as DtcParser.DtcResult.Code
        assertEquals("P0123", result.body)
        assertEquals(DtcParser.System.POWERTRAIN, result.system)
        assertEquals(DtcParser.Category.POWERTRAIN, result.area)
        assertEquals(DtcParser.Genericity.GENERIC, result.genericity)
        assertEquals("Fuel and air metering", result.description)
    }

    @Test
    fun `P1 powertrain code is manufacturer specific with no description`() {
        val result = DtcParser.parse("P1234") as DtcParser.DtcResult.Code
        assertEquals(DtcParser.Genericity.MANUFACTURER_SPECIFIC, result.genericity)
        assertNull(result.description)
    }

    @Test
    fun `status digit suffix is accepted and stripped`() {
        val result = DtcParser.parse("P0123-4") as DtcParser.DtcResult.Code
        assertEquals("P0123", result.body)
        assertEquals("P0123-4", result.raw)
    }

    @Test
    fun `hex digits and lowercase are accepted`() {
        assertEquals("P0ABC", (DtcParser.parse("p0abc") as DtcParser.DtcResult.Code).body)
        assertEquals("P0ABC", (DtcParser.parse("0xP0ABC") as DtcParser.DtcResult.Code).body)
    }

    @Test
    fun `body codes map to body category`() {
        val result = DtcParser.parse("B1234") as DtcParser.DtcResult.Code
        assertEquals(DtcParser.Category.BODY, result.area)
        assertEquals(DtcParser.System.BODY, result.system)
        // Body is never "generic" in the SAE sense.
        assertEquals(DtcParser.Genericity.MANUFACTURER_SPECIFIC, result.genericity)
    }

    @Test
    fun `chassis and network codes map correctly`() {
        val chassis = DtcParser.parse("C0123") as DtcParser.DtcResult.Code
        assertEquals(DtcParser.Category.CHASSIS, chassis.area)
        val network = DtcParser.parse("U0123") as DtcParser.DtcResult.Code
        assertEquals(DtcParser.Category.NETWORK, network.area)
        assertEquals(DtcParser.System.NETWORK, network.system)
    }

    @Test
    fun `generic P0 code gets a subsystem description`() {
        // P0300 = random/multiple cylinder misfire -> ignition or misfire.
        val result = DtcParser.parse("P0300") as DtcParser.DtcResult.Code
        assertEquals("Ignition system or misfire", result.description)
    }

    @Test
    fun `whitespace is trimmed`() {
        assertEquals("P0123", (DtcParser.parse("  P0123  ") as DtcParser.DtcResult.Code).body)
    }
}