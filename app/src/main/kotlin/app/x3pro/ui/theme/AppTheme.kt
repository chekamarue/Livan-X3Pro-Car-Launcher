package app.x3pro.ui.theme

import android.content.Context
import androidx.preference.PreferenceManager
import app.x3pro.aa.NightMode

/**
 * Curated palettes (Phase 1 of docs/FEATURE_ROADMAP.md): four hand-picked
 * looks for both the car screen (a plain View tree) and the phone UI
 * (Compose). "auto" follows the same sun-position signal AA's night-mode
 * sensor uses ([NightMode]); manual picks override it until changed.
 * Nothing here reads the network and no transport code is touched.
 */
enum class AppTheme(val value: String) {
    AUTO("auto"),
    DAY("day"),
    DUSK("dusk"),
    NIGHT("night"),
    CONTRAST("contrast"),
    ;

    companion object {
        const val PREF_KEY = "app_theme"

        fun current(context: Context): AppTheme =
            PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_KEY, null)
                ?.let { v -> entries.firstOrNull { it.value == v } }
                ?: AUTO

        /** True when the palette should follow night/day, not the stored pick. */
        fun isAuto(context: Context): Boolean = current(context) == AUTO

        fun set(context: Context, theme: AppTheme) =
            PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_KEY, theme.value).apply()
    }
}

/**
 * One palette: plain ARGB ints so the car's View tree can use them directly;
 * the phone side wraps them with [androidx.compose.ui.graphics.Color]. Every
 * text-on-surface pair below is >= 4.5:1 (WCAG AA) so the 1920x720 panel stays
 * legible in daylight; the accent is reserved for emphasis, never body text.
 */
data class ThemeColors(
    val bg: Int,
    val card: Int,
    val cardHi: Int,
    val cardPressed: Int,
    val cardEdge: Int,
    val text: Int,
    val textLo: Int,
    val accent: Int,
    val onAccent: Int,
    val positive: Int,
    val caution: Int,
    val danger: Int,
    val outline: Int,
) {
    /** True when the background reads as light (drives the Material scheme choice). */
    val isLight: Boolean get() = luminance(bg) > 0.5f

    companion object {
        /**
         * Bit ops instead of android.graphics.Color so every palette value is
         * real even under unit tests (which stub Color's statics to defaults).
         */
        private fun parse(s: String): Int =
            (s.removePrefix("#").toLong(16) or 0xFF000000L).toInt()

        /** Approximate relative luminance (0..1) of an ARGB color. */
        private fun luminance(c: Int): Float {
            val r = (c shr 16 and 0xFF) / 255f
            val g = (c shr 8 and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            return 0.2126f * r + 0.7152f * g + 0.0722f * b
        }

        /**
         * The shipped palettes. NIGHT is the app's original graphite look (the
         * car home is unchanged from before themes); DAY / DUSK / CONTRAST are
         * new but follow the same contrast rules.
         */
        val NIGHT = ThemeColors(
            bg = parse("#0B0D0E"),
            card = parse("#16191B"),
            cardHi = parse("#23282B"),
            cardPressed = parse("#23282B"),
            cardEdge = parse("#22272A"),
            text = parse("#F1F3F4"),
            textLo = parse("#9AA0A4"),
            accent = parse("#5ED3A8"),
            onAccent = parse("#121214"),
            positive = parse("#5FB98A"),
            caution = parse("#D9A54A"),
            danger = parse("#E0645E"),
            outline = parse("#2C2C31"),
        )

        /** Light: near-white surfaces, ink text, a deeper mint accent for emphasis. */
        val DAY = ThemeColors(
            bg = parse("#F7F8F7"),
            card = parse("#FFFFFF"),
            cardHi = parse("#ECEEEC"),
            cardPressed = parse("#E0E3E0"),
            cardEdge = parse("#D3D7D3"),
            text = parse("#15181A"),
            textLo = parse("#5B6267"),
            accent = parse("#0B7A54"),
            onAccent = parse("#FFFFFF"),
            positive = parse("#1E8E5A"),
            caution = parse("#B07B18"),
            danger = parse("#C43D36"),
            outline = parse("#C8CCC8"),
        )

        /** Dusk: warm low-light palette for evening drives -- soft amber on deep slate. */
        val DUSK = ThemeColors(
            bg = parse("#1A1614"),
            card = parse("#262019"),
            cardHi = parse("#332A20"),
            cardPressed = parse("#3D3226"),
            cardEdge = parse("#3A3128"),
            text = parse("#F3EBDD"),
            textLo = parse("#B7A893"),
            accent = parse("#E3A857"),
            onAccent = parse("#241A0E"),
            positive = parse("#8FBF7F"),
            caution = parse("#E3A857"),
            danger = parse("#E0645E"),
            outline = parse("#3A3128"),
        )

        /** High-contrast: maximum text/surface separation for daylight legibility. */
        val CONTRAST = ThemeColors(
            bg = parse("#000000"),
            card = parse("#101010"),
            cardHi = parse("#1E1E1E"),
            cardPressed = parse("#2A2A2A"),
            cardEdge = parse("#FFFFFF"),
            text = parse("#FFFFFF"),
            textLo = parse("#D8D8D8"),
            accent = parse("#7CFFC4"),
            onAccent = parse("#000000"),
            positive = parse("#7CFFC4"),
            caution = parse("#FFD24A"),
            danger = parse("#FF8A80"),
            outline = parse("#FFFFFF"),
        )

        /** Resolves [theme] to concrete colors; [isNight] drives AUTO. */
        fun forTheme(context: Context, theme: AppTheme): ThemeColors = when (theme) {
            AppTheme.AUTO -> if (isNight(context)) NIGHT else DAY
            AppTheme.DAY -> DAY
            AppTheme.DUSK -> DUSK
            AppTheme.NIGHT -> NIGHT
            AppTheme.CONTRAST -> CONTRAST
        }

        /** Night per the existing sun-position signal (no location -> day). */
        fun isNight(context: Context): Boolean = NightMode.current(context) ?: false
    }
}