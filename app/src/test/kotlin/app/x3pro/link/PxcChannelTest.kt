package app.x3pro.link

import android.content.Context
import app.x3pro.diagnostics.DiagnosticLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class PxcChannelTest {

    private fun header(cmd: Int, total: Int): ByteArray =
        ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(cmd).putInt(total).putInt(cmd xor total).putInt(0).array()

    @Test
    fun `oversized declared length is dropped so the next valid head opens the channel`() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(createTempDir())
        val channel = PxcChannel(DiagnosticLogger(context, "test"), {})
        val stream = FakeStream()
        channel.onOpen(stream)

        channel.onData(stream, header(0x10010, 4 * 1024 * 1024 + 1))
        assertTrue(stream.written.isEmpty())

        channel.onData(stream, header(0x10010, 16))
        assertTrue(stream.written.isNotEmpty())
    }
}
