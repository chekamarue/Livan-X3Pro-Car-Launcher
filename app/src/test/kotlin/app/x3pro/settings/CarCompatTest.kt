package app.x3pro.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Compatibility database (Phase 0.5): the bundled cars.json parse and
 * identity-substring lookup, which the settings screen shows as a
 * suggest-only chip/dialog.
 */
class CarCompatTest {

    private val asset = """
        {
          "carbit": {
            "match": "Carbit",
            "quirks": ["Panel is 1920x720 (2.67:1)", "No 2.67:1 resolution type exists"],
            "suggestions": {"video_resolution_mode": "auto", "aa_fill_mode": "fit"}
          },
          "other": {
            "match": "OtherUnit",
            "quirks": ["Something odd"]
          }
        }
    """.trimIndent()

    @Test
    fun `asset parses into entries with quirks and suggestions`() {
        val entries = CarCompat.parse(asset)
        assertEquals(2, entries.size)
        val carbit = entries.first { it.id == "carbit" }
        assertEquals("Carbit", carbit.match)
        assertEquals(2, carbit.quirks.size)
        assertEquals("auto", carbit.suggestions["video_resolution_mode"])
        assertEquals("fit", carbit.suggestions["aa_fill_mode"])
    }

    @Test
    fun `entries without a match or quirks are skipped`() {
        val entries = CarCompat.parse(
            """
            {
              "bad": {"quirks": ["x"]},
              "ok": {"match": "Ok", "suggestions": {}}
            }
            """.trimIndent(),
        )
        assertEquals(1, entries.size)
        assertEquals("ok", entries[0].id)
    }

    @Test
    fun `malformed or missing asset yields no entries`() {
        assertTrue(CarCompat.parse(null).isEmpty())
        assertTrue(CarCompat.parse("").isEmpty())
        assertTrue(CarCompat.parse("not json").isEmpty())
        assertTrue(CarCompat.parse("{}").isEmpty())
    }

    @Test
    fun `lookup matches identity substrings case-insensitively`() {
        val entries = CarCompat.parse(asset)
        assertEquals(listOf("carbit"), CarCompat.lookup(entries, "Carbit/CarbitDriverOversea").map { it.id })
        assertEquals(listOf("carbit"), CarCompat.lookup(entries, "carbit").map { it.id })
        assertTrue(CarCompat.lookup(entries, "unknown unit").isEmpty())
        assertTrue(CarCompat.lookup(entries, null).isEmpty())
        assertTrue(CarCompat.lookup(entries, "  ").isEmpty())
    }
}