package app.x3pro.link

import android.content.Context
import app.x3pro.diagnostics.DiagnosticLogger
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * Pins the Wi-Fi read-loop fix: a channel handler that throws on one message
 * (e.g. a truncated CONFIG_CAPTURE) must not kill the read thread. Over USB the
 * same throw is already caught (AdbTransport CMD_WRTE); this makes the two
 * transports behave alike.
 *
 * The proof is boundary-independent: after the handler throws, the loop must
 * still reach its cleanup -- close the stream and fire onClose -- when the car
 * disconnects. Before the fix the escaping exception skipped stream.close() and
 * onClose entirely, wedging the channel for the rest of the session.
 */
class SocketTransportTest {

    private lateinit var logger: DiagnosticLogger

    @Before
    fun setUp() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(createTempDir())
        logger = DiagnosticLogger(context, "test")
    }

    @Test
    fun `a throwing handler does not wedge the read loop and the stream still closes on disconnect`() {
        val handled = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val handler = object : AdbTransport.StreamHandler {
            override fun onData(stream: MirrorStream, data: ByteArray) {
                handled.countDown()
                throw RuntimeException("simulated parse failure")
            }

            override fun onClose(stream: MirrorStream) {
                closed.countDown()
            }
        }
        val transport = SocketTransport(logger, { handler }, {})

        val server = ServerSocket(0)
        val client = Socket()
        client.connect(InetSocketAddress("127.0.0.1", server.localPort))
        val socket = server.accept()

        // readLoop and SocketStream are private/inner -- reflect them in, the
        // same way the real accept path calls them.
        val streamClass = SocketTransport::class.java.declaredClasses.single { it.simpleName == "SocketStream" }
        val stream = streamClass.declaredConstructors.single()
            .newInstance(transport, 1, socket) as MirrorStream
        val readLoop = SocketTransport::class.java.declaredMethods.single { it.name == "readLoop" }
        readLoop.isAccessible = true
        var loopError: Throwable? = null
        val loop = Thread {
            try {
                readLoop.invoke(transport, stream, handler, 12345)
            } catch (e: Throwable) {
                loopError = e.cause ?: e
            }
        }
        loop.start()

        client.getOutputStream().write(byteArrayOf(1, 2, 3))
        client.getOutputStream().flush()
        assertTrue("handler was never invoked", handled.await(5, TimeUnit.SECONDS))

        // Car disconnects: the surviving loop should see EOF and run cleanup.
        client.close()
        assertTrue("read loop died on the handler throw and never closed the stream", closed.await(5, TimeUnit.SECONDS))
        loop.join(5_000)
        assertNull("readLoop should exit cleanly, threw: $loopError", loopError)
    }
}