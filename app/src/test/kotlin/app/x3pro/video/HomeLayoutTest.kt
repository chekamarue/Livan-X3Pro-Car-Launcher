package app.x3pro.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM checks for the car-home layout rules (v1.4.0 dashboard overhaul). */
class HomeLayoutTest {

    private fun widgets(
        middle: Boolean = true,
        weather: Boolean = false,
        notifications: Boolean = false,
        gauge: Boolean = true,
        date: Boolean = true,
        driving: Boolean = false,
        nav: Boolean = false,
    ) = HomeLayout.Widgets(
        showMiddle = middle,
        showWeather = weather,
        showNotifications = notifications,
        showGauge = gauge,
        showDate = date,
        driving = driving,
        showNav = nav,
    )

    @Test
    fun defaultLayoutKeepsFullClockAndNoExtras() {
        val plan = HomeLayout.plan(widgets())
        assertEquals(104, plan.clockSp)
        assertEquals(22, plan.dateSp)
        assertTrue(plan.mediaBesideClock)
        assertEquals(5f, plan.clockWeight, 0f)
        assertEquals(4f, plan.mediaWeight, 0f)
        assertFalse(plan.inlineWeather)
        assertEquals(0, plan.maxNotifRows)
        assertEquals(HomeLayout.HERO_MIN_HEIGHT_DP, plan.heroMinHeightDp)
    }

    @Test
    fun mediaWeightRetainedForBottomPlacement() {
        // Du'a card now sits above the tiles (not beside the clock), but
        // HomeLayout still reports the enabled middle widget so the view
        // layer can render it there.
        assertTrue(HomeLayout.plan(widgets(middle = true)).showMiddle)
        assertEquals(4f, HomeLayout.plan(widgets(middle = true)).mediaWeight, 0f)
    }

    @Test
    fun mediaCardSitsBesideClockOnlyWhenEnabled() {
        assertTrue(HomeLayout.plan(widgets(middle = true)).mediaBesideClock)
        val off = HomeLayout.plan(widgets(middle = false))
        assertFalse(off.mediaBesideClock)
        assertEquals(0f, off.mediaWeight, 0f)
    }

    @Test
    fun weatherAlwaysRendersInlineInClockColumn() {
        val plan = HomeLayout.plan(widgets(weather = true))
        assertTrue(plan.inlineWeather)
        assertTrue(plan.clockSp < 104)
        assertEquals(92, plan.clockSp)
    }

    @Test
    fun notificationRowsAreCappedAtThree() {
        assertEquals(3, HomeLayout.plan(widgets(notifications = true)).maxNotifRows)
        assertEquals(0, HomeLayout.plan(widgets(notifications = false)).maxNotifRows)
        assertEquals(HomeLayout.MAX_NOTIF_ROWS, 3)
    }

    @Test
    fun weatherAndNotificationsTogetherShrinkTheClockMost() {
        val weatherOnly = HomeLayout.plan(widgets(weather = true)).clockSp
        val notifOnly = HomeLayout.plan(widgets(notifications = true)).clockSp
        val both = HomeLayout.plan(widgets(weather = true, notifications = true)).clockSp
        assertTrue(both < weatherOnly)
        assertTrue(both < notifOnly)
        assertEquals(80, both)
        assertEquals(18, HomeLayout.plan(widgets(weather = true, notifications = true)).dateSp)
    }

    @Test
    fun gaugeAndDateDoNotChangeClockSize() {
        val base = HomeLayout.plan(widgets(gauge = true, date = true)).clockSp
        val without = HomeLayout.plan(widgets(gauge = false, date = false)).clockSp
        assertEquals(base, without)
    }

    @Test
    fun drivingModeHidesFullWidgetsAndShowsNavOnly() {
        val plan = HomeLayout.plan(widgets(weather = true, notifications = true, middle = true, nav = true, driving = true))
        assertFalse(plan.showMiddle)
        assertFalse(plan.inlineWeather)
        assertEquals(0, plan.maxNotifRows)
        assertTrue(plan.showNav)
    }
}
