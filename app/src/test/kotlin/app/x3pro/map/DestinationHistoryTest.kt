package app.x3pro.map

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure list math for the recent-destinations store (no Android deps). */
class DestinationHistoryTest {
    private fun place(name: String) = Place(name, 0.0, 0.0)

    @Test
    fun `new pick leads and duplicates by name drop`() {
        val out = DestinationHistory.trimmed(
            listOf(place("A"), place("B"), place("C")),
            place("B"),
        )
        assertEquals(listOf("B", "A", "C"), out.map { it.name })
    }

    @Test
    fun `capped at max`() {
        val existing = (1..10).map { place("p$it") }
        assertEquals(DestinationHistory.MAX, DestinationHistory.trimmed(existing, place("new")).size)
        assertEquals("new", DestinationHistory.trimmed(existing, place("new")).first().name)
    }
}