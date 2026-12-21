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