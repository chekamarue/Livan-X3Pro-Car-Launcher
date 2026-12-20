package app.x3pro.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Report text assembly + Downloads MIME mapping — pure, no Android I/O. */
class DiagnosticBundleTest {

    @Test
    fun `report text carries all sections`() {
        val text = DiagnosticBundle.reportText(
            snapshotText = "phase: STREAMING",
            perf = "AA 30fps/1200kbps",
            crashTrace = "java.lang.RuntimeException: boom",
            tripLine = "3.2 km, 7 min, avg 27 km/h, max 84 km/h",
        )
        assertTrue("== Connection ==" in text)
        assertTrue("phase: STREAMING" in text)
        assertTrue("== Performance ==" in text)
        assertTrue("AA 30fps/1200kbps" in text)
        assertTrue("== Last crash ==" in text)
        assertTrue("java.lang.RuntimeException: boom" in text)
        assertTrue("== Last trip ==" in text)
        assertTrue("3.2 km, 7 min, avg 27 km/h, max 84 km/h" in text)
    }

    @Test
    fun `no crash is reported as none, not missing`() {
        val text = DiagnosticBundle.reportText("snap", "perf", null, "no trip recorded")
        assertTrue("none" in text)
    }

    @Test
    fun `mime follows the file extension`() {
        assertEquals("application/zip", DiagnosticLogger.mimeOf("x3pro-diagnostics-20260101-120000.zip"))
        assertEquals("text/plain", DiagnosticLogger.mimeOf("x3pro-20260101-120000.log"))
    }
}