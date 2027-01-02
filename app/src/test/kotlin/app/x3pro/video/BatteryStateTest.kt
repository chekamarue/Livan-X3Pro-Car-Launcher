package app.x3pro.video

import android.graphics.Color
import app.x3pro.R
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryStateTest {
    @Test
    fun thresholdsAre70And40() {
        assertEquals(0xFF2FA84F.toInt(), BatteryState.levelColor(70))
        assertEquals(0xFF2FA84F.toInt(), BatteryState.levelColor(100))
        assertEquals(0xFFF59E0B.toInt(), BatteryState.levelColor(69))
        assertEquals(0xFFF59E0B.toInt(), BatteryState.levelColor(40))
        assertEquals(0xFFD64545.toInt(), BatteryState.levelColor(39))
        assertEquals(0xFFD64545.toInt(), BatteryState.levelColor(0))
        assertEquals(Color.WHITE, BatteryState.levelColor(-1))
    }

    @Test
    fun paletteOverridesEveryBucket() {
        val colors = app.x3pro.ui.theme.ThemeColors.DAY
        assertEquals(colors.positive, BatteryState.levelColor(70, colors))
        assertEquals(colors.caution, BatteryState.levelColor(40, colors))
        assertEquals(colors.danger, BatteryState.levelColor(0, colors))
        assertEquals(colors.textLo, BatteryState.levelColor(-1, colors))
    }

    @Test
    fun weatherIconsCoverDayAndNight() {
        val sunny = WeatherCard.iconForWeatherCode(0, true)
        val clearNight = WeatherCard.iconForWeatherCode(0, false)
        assertEquals(R.drawable.ic_weather_sunny, sunny)
        assertEquals(R.drawable.ic_weather_clear_night, clearNight)
        assertEquals(R.drawable.ic_weather_partly_cloudy_night, WeatherCard.iconForWeatherCode(2, false))
        assertEquals(R.drawable.ic_weather_heavy_rain, WeatherCard.iconForWeatherCode(65, true))
        assertEquals(R.drawable.ic_weather_thunderstorm, WeatherCard.iconForWeatherCode(95, false))
        assertEquals(R.drawable.ic_weather_fog, WeatherCard.iconForWeatherCode(45, true))
        assertEquals(R.drawable.ic_weather_snow, WeatherCard.iconForWeatherCode(71, true))
        assertEquals(R.drawable.ic_weather_cloudy, WeatherCard.iconForWeatherCode(-1, true))
    }
}
