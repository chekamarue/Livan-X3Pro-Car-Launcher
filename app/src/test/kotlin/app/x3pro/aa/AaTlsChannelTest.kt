package app.x3pro.aa

import android.content.Context
import app.x3pro.diagnostics.DiagnosticLogger
import app.x3pro.link.createTempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSession
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * Reassembly-level coverage for the TLS channel's framer. The payload here is
 * PLAINTEXT (no TLS handshake), so receiveMessage() runs without touching the
 * [SSLEngine]. Pins the byte cap that bounds a malformed peer's allocation and
 * the single-frame happy path.
 */
class AaTlsChannelTest {

    private fun channel(bytes: ByteArray): AaTlsChannel {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(createTempDir())
        // The constructor reads engine.session.{application,packet}BufferSize,
        // so a bare engine mock NPEs; stub a session with sane sizes. PLAIN
        // frames never wrap/unwrap, so the engine itself is otherwise idle --
        // no real TLS handshake (and no JVM SSL provider) is needed here.
        val session = mock(SSLSession::class.java)
        `when`(session.applicationBufferSize).thenReturn(64 * 1024)
        `when`(session.packetBufferSize).thenReturn(64 * 1024)
        val engine = mock(SSLEngine::class.java)
        `when`(engine.session).thenReturn(session)
        return AaTlsChannel(
            engine,
            DataInputStream(ByteArrayInputStream(bytes)),
            ByteArrayOutputStream(),
            DiagnosticLogger(context, "test"),
        )
    }

    /**
     * One frame with [type] (BULK/MIDDLE/FIRST/...), PLAINTEXT, on [channelId].
     * Size field is 2 bytes for everything except FRAME_FIRST (which is 6).
     */
    private fun frame(type: Int, channelId: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(channelId)
        out.write(type or AaFraming.ENCRYPTION_PLAIN or AaFraming.MESSAGE_SPECIFIC)
        val sizeField = if (type == AaFraming.FRAME_FIRST) 6 else 2
        val size = ByteArray(sizeField)
        AaFraming.putU16(size, 0, payload.size)
        if (sizeField == 6) AaFraming.putU32(size, 2, payload.size)
        out.write(size)
        out.write(payload)
        return out.toByteArray()
    }

    @Test
    fun `a single plaintext message round trips`() {
        val body = byteArrayOf(1, 2, 3, 4)
        val msg = channel(frame(AaFraming.FRAME_BULK, 7, body)).receiveMessage()
        assertEquals(7, msg.channelId)
        assertArrayEquals(body, msg.payload)
        assertEquals(1, msg.frames)
    }

    @Test
    fun `a peer that never terminates with max-size frames hits the byte cap, not the 512-frame guard`() {
        // Cap is 8 MiB; the u16 frame-size field maxes at 65535 bytes, so the
        // cap trips at frame 129 -- well under the 512-frame guard, so only the
        // byte cap can stop this. FRAME_MIDDLE (no LAST bit) keeps
        // receiveMessage() looping until the cap fires.
        val payload = ByteArray(65535)
        val mid = frame(AaFraming.FRAME_MIDDLE, 3, payload)
        val wire = ByteArrayOutputStream()
        // ceil(8 MiB / 65535) + 1: after 129 frames the accumulator is at
        // 8454015 > 8388608, so the cap fires on frame 129, not EOF.
        repeat(AaTlsChannel.MAX_MESSAGE_BYTES / payload.size + 1) { wire.write(mid) }
        val err = assertThrows(IllegalStateException::class.java) {
            channel(wire.toByteArray()).receiveMessage()
        }
        assertTrue("expected the byte-cap error, got: ${err.message}", err.message!!.startsWith("message exceeded"))
    }
}