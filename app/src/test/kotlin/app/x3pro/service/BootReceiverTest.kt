package app.x3pro.service

import android.content.Context
import android.content.Intent
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.Mockito.verify

/** Boot receiver gating: pref off / no remembered car = no service start. */
class BootReceiverTest {

    private val context = mock(Context::class.java)

    @Test
    fun `wrong action does nothing`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn("android.intent.action.LOCALE_CHANGED")
        receiver.onReceive(context, intent)
        verify(context, org.mockito.Mockito.never()).startForegroundService(org.mockito.Mockito.any())
    }

    @Test
    fun `pref off does nothing even with a remembered car`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(Intent.ACTION_BOOT_COMPLETED)
        // Empty prefs mock: unstubbed getBoolean(KEY, false) returns false -> gate closed.
        val prefs = mock(android.content.SharedPreferences::class.java)
        `when`(context.getSharedPreferences(org.mockito.Mockito.anyString(), org.mockito.Mockito.anyInt())).thenReturn(prefs)
        receiver.onReceive(context, intent)
        verify(context, org.mockito.Mockito.never()).startForegroundService(org.mockito.Mockito.any())
    }

    @Test
    fun `pref on with no remembered car does nothing`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(Intent.ACTION_BOOT_COMPLETED)
        val prefs = mock(android.content.SharedPreferences::class.java)
        `when`(prefs.getBoolean(BootReceiver.KEY, false)).thenReturn(true)
        `when`(context.getSharedPreferences(org.mockito.Mockito.anyString(), org.mockito.Mockito.anyInt())).thenReturn(prefs)
        // wireless_car_address stays null (unstubbed) -> no car remembered.
        receiver.onReceive(context, intent)
        verify(context, org.mockito.Mockito.never()).startForegroundService(org.mockito.Mockito.any())
    }

    @Test
    fun `pref on with a remembered car starts the wireless session`() {
        val receiver = BootReceiver()
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(Intent.ACTION_BOOT_COMPLETED)
        val prefs = mock(android.content.SharedPreferences::class.java)
        `when`(prefs.getBoolean(BootReceiver.KEY, false)).thenReturn(true)
        `when`(prefs.getString("wireless_car_address", null)).thenReturn("aa:bb:cc:dd:ee:ff")
        `when`(prefs.getString("wireless_car_name", null)).thenReturn("My Car")
        `when`(context.getSharedPreferences(org.mockito.Mockito.anyString(), org.mockito.Mockito.anyInt())).thenReturn(prefs)
        receiver.onReceive(context, intent)
        // Intent built with the stubbed android.jar is a no-op shell; only the
        // start itself is observable here (extras are checked on-device).
        verify(context).startForegroundService(org.mockito.Mockito.any())
    }
}