package app.x3pro.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection

class HttpGetTest {

    private fun connReturning(bytes: ByteArray): HttpURLConnection =
        mock(HttpURLConnection::class.java).also { `when`(it.inputStream).thenReturn(ByteArrayInputStream(bytes)) }

    @Test
    fun readCappedReturnsFullBodyWhenUnderCap() {
        val bytes = ByteArray(1000) { it.toByte() }
        assertEquals(bytes.toList(), HttpGet.readCapped(connReturning(bytes), 4096).toList())
    }

    @Test
    fun readCappedThrowsWhenBodyExceedsCap() {
        // 100 bytes over the cap: the cap is enforced while streaming, not after.
        assertThrows(IOException::class.java) {
            HttpGet.readCapped(connReturning(ByteArray(8192 + 100)), 8192)
        }
    }
}