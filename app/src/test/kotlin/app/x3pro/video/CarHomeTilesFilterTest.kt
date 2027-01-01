package app.x3pro.video

import org.junit.Assert.assertEquals
import org.junit.Test

class CarHomeTilesFilterTest {
    private val entries = listOf(
        CarHomeTiles.Entry("android_auto", "AA", 0),
        CarHomeTiles.Entry("youtube", "YT", 0),
        CarHomeTiles.Entry("radio", "Radio", 0),
    )

    @Test
    fun `disabled modules are filtered, order preserved`() {
        val got = CarHomeTiles.filterEnabled(entries) { it != "youtube" }
        assertEquals(listOf("android_auto", "radio"), got.map { it.id })
    }

    @Test
    fun `all enabled keeps the full catalog`() {
        assertEquals(entries, CarHomeTiles.filterEnabled(entries) { true })
    }
}
