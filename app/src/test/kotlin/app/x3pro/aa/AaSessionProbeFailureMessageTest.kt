package app.x3pro.aa

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.ConnectException

class AaSessionProbeFailureMessageTest {

    @Test
    fun `connection refusal reports measured time and absent listener`() {
        val error = ConnectException(
            "failed to connect to localhost after 5000ms: isConnected failed: ECONNREFUSED",
        )

        assertEquals(
            "failed: connection refused after 7ms (AA head-unit server is not listening)",
            AaSessionProbe.failureMessage(error, 7),
        )
    }

    @Test
    fun `other failures retain type detail and measured time`() {
        assertEquals(
            "failed: IllegalStateException after 42ms: broken",
            AaSessionProbe.failureMessage(IllegalStateException("broken"), 42),
        )
    }
}
