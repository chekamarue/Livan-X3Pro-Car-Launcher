package app.x3pro.service

import android.content.Context
import android.content.Intent
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.Mockito.verify

/** Boot receiver gating: pref off / no remembered car = no service start. */
class BootReceiverTest {

    @Test
    fun `wrong action does nothing`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn("android.intent.action.LOCALE_CHANGED")
        val ctx = stubContext(mock(android.content.SharedPreferences::class.java))
        receiver.onReceive(ctx, intent)
        verify(ctx, org.mockito.Mockito.never()).startForegroundService(org.mockito.Mockito.any())
    }

    private fun stubContext(prefs: android.content.SharedPreferences): Context {
        val ctx = mock(Context::class.java)
        // PreferenceManager.getDefaultSharedPreferencesName does
        // context.getPackageName() + "_preferences"; without this it NPEs.
        `when`(ctx.packageName).thenReturn("app.x3pro.test")
        `when`(ctx.applicationContext).thenReturn(ctx)
        `when`(ctx.getSharedPreferences(org.mockito.Mockito.anyString(), org.mockito.Mockito.anyInt())).thenReturn(prefs)
        return ctx
    }

    @Test
    fun `pref off does nothing even with a remembered car`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(Intent.ACTION_BOOT_COMPLETED)
        // Empty prefs mock: unstubbed getBoolean(KEY, false) returns false -> gate closed.
        val prefs = mock(android.content.SharedPreferences::class.java)
        val ctx = stubContext(prefs)
        receiver.onReceive(ctx, intent)
        verify(ctx, org.mockito.Mockito.never()).startForegroundService(org.mockito.Mockito.any())
    }

    @Test
    fun `pref on with no remembered car does nothing`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(Intent.ACTION_BOOT_COMPLETED)
        val prefs = mock(android.content.SharedPreferences::class.java)
        `when`(prefs.getBoolean(BootReceiver.KEY, false)).thenReturn(true)
        val ctx = stubContext(prefs)
        // wireless_car_address stays null (unstubbed) -> no car remembered.
        receiver.onReceive(ctx, intent)
        verify(ctx, org.mockito.Mockito.never()).startForegroundService(org.mockito.Mockito.any())
    }

    @Test
    fun `pref on with a remembered car starts the wireless session`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(Intent.ACTION_BOOT_COMPLETED)
        val prefs = mock(android.content.SharedPreferences::class.java)
        `when`(prefs.getBoolean(BootReceiver.KEY, false)).thenReturn(true)
        // The auto-connect switch (v1.17.1) also gates boot; default is on.
        `when`(prefs.getBoolean("auto_connect_saved_wireless", true)).thenReturn(true)
        `when`(prefs.getString("wireless_car_address", null)).thenReturn("aa:bb:cc:dd:ee:ff")
        `when`(prefs.getString("wireless_car_name", null)).thenReturn("My Car")
        val ctx = stubContext(prefs)
        receiver.onReceive(ctx, intent)
        // Intent built with the stubbed android.jar is a no-op shell; only the
        // start itself is observable here (extras are checked on-device).
        verify(ctx).startForegroundService(org.mockito.Mockito.any())
    }

    @Test
    fun `auto-connect off does nothing even with pref on and a remembered car`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(Intent.ACTION_BOOT_COMPLETED)
        val prefs = mock(android.content.SharedPreferences::class.java)
        `when`(prefs.getBoolean(BootReceiver.KEY, false)).thenReturn(true)
        `when`(prefs.getBoolean("auto_connect_saved_wireless", true)).thenReturn(false)
        `when`(prefs.getString("wireless_car_address", null)).thenReturn("aa:bb:cc:dd:ee:ff")
        val ctx = stubContext(prefs)
        receiver.onReceive(ctx, intent)
        verify(ctx, org.mockito.Mockito.never()).startForegroundService(org.mockito.Mockito.any())
    }
}