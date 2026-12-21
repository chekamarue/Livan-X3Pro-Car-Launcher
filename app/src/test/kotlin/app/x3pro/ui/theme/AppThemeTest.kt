package app.x3pro.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppThemeTest {

    @Test
    fun `palette values are unique and complete`() {
        assertEquals(listOf("auto", "day", "dusk", "night", "contrast"), AppTheme.entries.map { it.value })
    }

    @Test
    fun `only the day palette reads as light`() {
        assertTrue(ThemeColors.DAY.isLight)
        assertFalse(ThemeColors.DUSK.isLight)
        assertFalse(ThemeColors.NIGHT.isLight)
        assertFalse(ThemeColors.CONTRAST.isLight)
    }

    @Test
    fun `every palette keeps its rendered text pairs readable`() {
        // WCAG AA: >= 4.5:1 for normal text. This is the automated half of the
        // 1920x720-panel contrast exit criterion -- the exact pairs the car
        // home and phone UI draw (body text, secondary text, pill text).
        val palettes = listOf(ThemeColors.NIGHT, ThemeColors.DAY, ThemeColors.DUSK, ThemeColors.CONTRAST)
        for (p in palettes) {
            check("text on bg", contrast(p.text, p.bg))
            check("textLo on bg", contrast(p.textLo, p.bg))
            check("text on card", contrast(p.text, p.card))
            check("textLo on card", contrast(p.textLo, p.card))
            check("onAccent on accent (pill/button)", contrast(p.onAccent, p.accent))
        }
    }

    @Test
    fun `accent colors are valid ARGB`() {
        for (p in listOf(ThemeColors.NIGHT, ThemeColors.DAY, ThemeColors.DUSK, ThemeColors.CONTRAST)) {
            assertEquals(0xFF000000L, p.accent.toLong() and 0xFF000000L)
        }
    }

    private fun check(label: String, ratio: Float) {
        assertTrue("$label ${"%.2f".format(ratio)} < 4.5", ratio >= 4.5f)
    }

    /** WCAG relative-luminance contrast ratio of two ARGB colors (bit ops only, JVM-safe). */
    private fun contrast(a: Int, b: Int): Float {
        val l1 = lum(a); val l2 = lum(b)
        val lighter = maxOf(l1, l2); val darker = minOf(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun lum(c: Int): Float {
        fun ch(v: Int): Float {
            val s = v / 255f
            return if (s <= 0.04045f) s / 12.92f else Math.pow((s + 0.055) / 1.055, 2.4).toFloat()
        }
        val r = ch((c shr 16 and 0xFF))
        val g = ch((c shr 8 and 0xFF))
        val b = ch((c and 0xFF))
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}