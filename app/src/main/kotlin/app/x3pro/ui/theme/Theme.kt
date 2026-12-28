package app.x3pro.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.x3pro.i18n.AppFonts

// The phone palette surface (see [AppTheme]). These are the *default* (night)
// values so any code that captured a color directly keeps working; the
// current palette is resolved from the settings pref and read via
// [ThemeColors] / MaterialTheme.colorScheme.
internal val Accent = Color(0xFF5ED3A8)
internal val OnAccent = Color(0xFF121214)
internal val BgBase = Color(0xFF0B0D0E)
internal val SurfaceCard = Color(0xFF16191B)
internal val SurfaceCardHi = Color(0xFF23282B)
internal val OutlineSubtle = Color(0xFF2C2C31)
internal val TextHi = Color(0xFFF1F3F4)
internal val TextLo = Color(0xFF9AA0A4)

internal val Positive = Color(0xFF5FB98A)
internal val Caution = Color(0xFFD9A54A)
internal val Danger = Color(0xFFE0645E)

/** Builds the Material scheme from a [ThemeColors] palette. */
private fun schemeFor(c: ThemeColors) = if (c.isLight) lightColorScheme(
    primary = Color(c.accent),
    onPrimary = Color(c.onAccent),
    primaryContainer = Color(c.cardHi),
    onPrimaryContainer = Color(c.text),
    error = Color(c.danger),
    secondary = Color(c.caution),
    onSecondary = Color(c.onAccent),
    secondaryContainer = Color(c.cardHi),
    onSecondaryContainer = Color(c.text),
    tertiary = Color(c.textLo),
    background = Color(c.bg),
    onBackground = Color(c.text),
    surface = Color(c.card),
    onSurface = Color(c.text),
    surfaceVariant = Color(c.cardHi),
    onSurfaceVariant = Color(c.textLo),
    surfaceTint = Color.Transparent,
    outline = Color(c.outline),
    outlineVariant = Color(c.outline),
) else darkColorScheme(
    primary = Color(c.accent),
    onPrimary = Color(c.onAccent),
    primaryContainer = Color(c.cardHi),
    onPrimaryContainer = Color(c.text),
    secondary = Color(c.caution),
    onSecondary = Color(c.onAccent),
    secondaryContainer = Color(c.cardHi),
    onSecondaryContainer = Color(c.text),
    tertiary = Color(c.textLo),
    background = Color(c.bg),
    onBackground = Color(c.text),
    surface = Color(c.card),
    onSurface = Color(c.text),
    surfaceVariant = Color(c.cardHi),
    onSurfaceVariant = Color(c.textLo),
    surfaceTint = Color.Transparent,
    outline = Color(c.outline),
    outlineVariant = Color(c.outline),
    error = Color(c.danger),
)

/** App typography in [family] (Cairo in Arabic, the system font otherwise). */
private fun appTypography(family: FontFamily): Typography {
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = family),
        displayMedium = base.displayMedium.copy(fontFamily = family),
        displaySmall = base.displaySmall.copy(fontFamily = family),
        headlineLarge = base.headlineLarge.copy(fontFamily = family),
        headlineMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, letterSpacing = (-0.3).sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = family),
        titleLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 16.sp),
        titleSmall = base.titleSmall.copy(fontFamily = family),
        bodyLarge = base.bodyLarge.copy(fontFamily = family),
        bodyMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp, letterSpacing = 0.1.sp),
        bodySmall = base.bodySmall.copy(fontFamily = family),
        labelLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
        labelMedium = base.labelMedium.copy(fontFamily = family),
        labelSmall = base.labelSmall.copy(fontFamily = family),
    )
}

@Composable
fun X3ProTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val light = ThemeColors.forTheme(view.context, AppTheme.current(view.context)).isLight
            // Light status bar on light palettes, dark otherwise.
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = light
        }
    }
    val context = LocalContext.current
    val typography = remember(context) { appTypography(AppFonts.composeFamily(context)) }
    // Resolve the palette once per composition (auto re-reads the sun position).
    val scheme = remember(context) {
        schemeFor(ThemeColors.forTheme(context, AppTheme.current(context)))
    }
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}