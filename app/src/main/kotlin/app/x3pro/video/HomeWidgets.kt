package app.x3pro.video

import android.content.Context
import androidx.preference.PreferenceManager
import app.x3pro.R

/**
 * Phase 2.3 of docs/FEATURE_ROADMAP.md: the car home's optional widgets --
 * the big clock/date column, the GPS speed gauge and the middle card
 * (Sunnah du'a / now playing). Each is a plain on/off switch in
 * Settings > Appearance; all default to on, so the shipped layout is the
 * default. AA-sourced widgets stay out until the NAV data is confirmed
 * (research item R4) -- this object deliberately only reads local prefs.
 */
object HomeWidgets {

    private const val DATE_KEY = "car_widget_date"
    private const val GAUGE_KEY = "car_widget_gauge"
    private const val MIDDLE_KEY = "car_widget_middle"
    private const val WEATHER_KEY = "car_weather_enabled"

    /**
     * Phase 2.4 prototype: split home layout -- tiles as a compact side
     * column instead of a bottom row. Off by default; the encoder fps
     * budget study in the roadmap gates turning it on.
     */
    private const val SPLIT_KEY = "car_home_split"

    fun showDate(context: Context): Boolean = on(context, DATE_KEY)
    fun showGauge(context: Context): Boolean = on(context, GAUGE_KEY)
    fun showMiddle(context: Context): Boolean = on(context, MIDDLE_KEY)
    fun showWeather(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(WEATHER_KEY, false)
    fun splitTiles(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(SPLIT_KEY, false)

    private fun on(context: Context, key: String): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(key, true)
}