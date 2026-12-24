package app.x3pro.video

import android.graphics.Color

/** Battery level -> icon tint: green >=70%, orange 40-69%, red below 40%. */
internal object BatteryState {
    fun levelColor(pct: Int): Int = when {
        pct < 0 -> Color.WHITE
        pct >= 70 -> 0xFF2FA84F.toInt()
        pct >= 40 -> 0xFFF59E0B.toInt()
        else -> 0xFFD64545.toInt()
    }
}
