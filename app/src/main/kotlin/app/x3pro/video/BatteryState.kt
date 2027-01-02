package app.x3pro.video

import android.graphics.Color
import app.x3pro.ui.theme.ThemeColors

/**
 * Battery level -> icon tint: positive above 70%, caution 40-69%, danger
 * below 40%. [colors] overrides the shipped tints with the active palette so
 * the icon stays legible on the DAY background, where the old white vanished.
 */
internal object BatteryState {
    fun levelColor(pct: Int, colors: ThemeColors? = null): Int = when {
        pct < 0 -> colors?.textLo ?: Color.WHITE
        pct >= 70 -> colors?.positive ?: 0xFF2FA84F.toInt()
        pct >= 40 -> colors?.caution ?: 0xFFF59E0B.toInt()
        else -> colors?.danger ?: 0xFFD64545.toInt()
    }
}
