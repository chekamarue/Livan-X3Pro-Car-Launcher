package app.x3pro.video

/**
 * Pure layout decisions for the car home (dashboard overhaul, v1.4.0).
 *
 * The home is a vertical stack of zones on a 540dp-tall design canvas:
 * top row (clock | media card side by side), free-standing strips, and the
 * tile row. Computing the plan here keeps the sizing rules testable -- the
 * view code in CarHomePresentation only applies them.
 */
object HomeLayout {

    const val CLOCK_WEIGHT = 5f
    const val MEDIA_WEIGHT = 4f
    const val MAX_NOTIF_ROWS = 3
    const val HERO_MIN_HEIGHT_DP = 150

    /** Which optional widgets are enabled. */
    data class Widgets(
        val showMiddle: Boolean,
        val showWeather: Boolean,
        val showNotifications: Boolean,
        val showGauge: Boolean,
        val showDate: Boolean,
    )

    data class Plan(
        /** The media/du'a card shares the top row with the clock instead of stacking below it. */
        val mediaBesideClock: Boolean,
        val clockWeight: Float,
        val mediaWeight: Float,
        /** Weather is an inline strip inside the clock column, not a full-width card. */
        val inlineWeather: Boolean,
        /** Maximum notification rows rendered on the home card. */
        val maxNotifRows: Int,
        /** Clock type size in sp; shrinks when the strips eat vertical budget. */
        val clockSp: Int,
        val dateSp: Int,
        val heroMinHeightDp: Int,
    )

    /**
     * Clock shrinks from 104sp when weather or notifications consume vertical
     * space, more when both are on, so the hero never crowds out the tiles.
     */
    fun plan(widgets: Widgets): Plan {
        val beside = widgets.showMiddle
        val clockSp = when {
            widgets.showWeather && widgets.showNotifications -> 80
            widgets.showWeather || widgets.showNotifications -> 92
            else -> 104
        }
        val dateSp = if (clockSp >= 100) 22 else 18
        return Plan(
            mediaBesideClock = beside,
            clockWeight = CLOCK_WEIGHT,
            mediaWeight = if (beside) MEDIA_WEIGHT else 0f,
            inlineWeather = widgets.showWeather,
            maxNotifRows = if (widgets.showNotifications) MAX_NOTIF_ROWS else 0,
            clockSp = clockSp,
            dateSp = dateSp,
            heroMinHeightDp = HERO_MIN_HEIGHT_DP,
        )
    }
}
