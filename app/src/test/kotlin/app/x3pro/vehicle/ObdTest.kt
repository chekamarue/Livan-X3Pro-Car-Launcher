package app.x3pro.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdTest {

    @Test
    fun `speed pid decodes single byte`() {
        val result = Obd.decodeMode01("41 0D 64")
        assertNotNull(result)
        assertEquals(100, result!!.value)
        assertEquals("km/h", result.pid.unit)
    }

    @Test
    fun `rpm pid decodes two bytes`() {
        // 1C 00 => (28*256+0)/4 = 1792 rpm
        val result = Obd.decodeMode01("410C1C00")
        assertNotNull(result)
        assertEquals(1792, result!!.value)
    }

    @Test
    fun `coolant pid decodes with offset`() {
        // 7B => 123 - 40 = 83 C
        val result = Obd.decodeMode01("41 05 7B")
        assertNotNull(result)
        assertEquals(83, result!!.value)
        assertEquals("°C", result.pid.unit)
    }

    @Test
    fun `engine load pid decodes percent`() {
        // 6B => 107*100/255 = 41 %
        val result = Obd.decodeMode01("41 04 6B")
        assertNotNull(result)
        assertEquals(41, result!!.value)
    }

    @Test
    fun `rejects unsupported pids and malformed payloads`() {
        assertNull(Obd.decodeMode01("43 0D 64")) // wrong mode
        assertNull(Obd.decodeMode01("41 0E 64")) // unsupported pid
        assertNull(Obd.decodeMode01("41 0D")) // too short
        assertNull(Obd.decodeMode01("garbage")) // garbage
        assertNull(Obd.decodeMode01("")) // empty
    }

    @Test
    fun `request frames are mode 01 and uppercase hex`() {
        assertEquals("010D", Obd.SUPPORTED_PIDS.first { it.id == 0x0D }.requestHex())
        assertEquals("010C", Obd.SUPPORTED_PIDS.first { it.id == 0x0C }.requestHex())
    }

    @Test
    fun `decodeMode03Dtc decodes stored codes`() {
        // count=2, P0100 (0x01,0x00) and C0834 (0x48,0x34):
        // 0x48 >> 6 == 1 => C-system, so the digits are 0834, not 1234.
        val codes = Obd.decodeMode03Dtc("43 02 01 00 48 34")
        assertEquals(listOf("P0100", "C0834"), codes.map { it.body })
        assertEquals(DtcParser.System.POWERTRAIN, codes[0].system)
        assertEquals(DtcParser.System.CHASSIS, codes[1].system)
    }

    @Test
    fun `decodeMode03Dtc zero count and non-mode03 are empty`() {
        assertTrue(Obd.decodeMode03Dtc("43 00").isEmpty())
        assertTrue(Obd.decodeMode03Dtc("41 0D 64").isEmpty())
        assertTrue(Obd.decodeMode03Dtc("43 01 03").isEmpty()) // truncated pair
    }

    @Test
    fun `decodeVin extracts 17-char VIN`() {
        // "49 02 01" + ASCII "1HGBH41JXMN109186"
        val vin = Obd.decodeVin("49 02 01 31 48 47 42 48 34 31 4A 58 4D 4E 31 30 39 31 38 36")
        assertEquals("1HGBH41JXMN109186", vin)
        assertNull(Obd.decodeVin("41 0D 64"))
        assertNull(Obd.decodeVin("49 02 31 48")) // too short
    }

    @Test
    fun `decodeVinFragments joins split responses`() {
        // "1HGBH41JXMN109186" split after 8 chars across two fragments.
        val frag1 = "49 02 01 31 48 47 42 48 34 31 4A 58" // 1HGBH41JX
        val frag2 = "49 02 02 4D 4E 31 30 39 31 38 36"     // MN109186
        assertNull(Obd.decodeVinFragments(listOf(frag1)))
        assertEquals("1HGBH41JXMN109186", Obd.decodeVinFragments(listOf(frag1, frag2)))
        // Duplicate fragments are ignored, not double-counted.
        assertEquals("1HGBH41JXMN109186", Obd.decodeVinFragments(listOf(frag1, frag1, frag2)))
    }

    @Test
    fun `splitResponses handles CRLF and prompts`() {
        val (lines, complete) = Obd.splitResponses("41 0D 64\r\n41 05 7B\r\n>")
        assertEquals(listOf("41 0D 64", "41 05 7B"), lines)
        assertFalse(complete) // no trailing newline => truncated feed
    }

    @Test
    fun `splitResponses flags complete stream`() {
        val (lines, complete) = Obd.splitResponses("41 0D 64\r\n")
        assertEquals(listOf("41 0D 64"), lines)
        assertTrue(complete)
    }

    @Test
    fun `supported pids are read-only mode 01 and cover the safe set`() {
        val ids = Obd.SUPPORTED_PIDS.map { it.id }
        assertEquals(listOf(0x04, 0x05, 0x0C, 0x0D), ids)
    }
}