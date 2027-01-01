package app.x3pro.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.x3pro.settings.AppSettings
import androidx.preference.PreferenceManager

/**
 * "Auto-start session on boot" (Settings > Connection): when a wireless car
 * is remembered, start the wireless session straight from BOOT_COMPLETED
 * instead of waiting for the phone to be opened. USB sessions already
 * reconnect through the normal accessory-attach flow (the OS launches
 * MainActivity with the accessory intent), so they need no boot handling.
 *
 * The service start is a plain background start of a foreground service,
 * allowed because BOOT_COMPLETED grants a temporary whitelist exemption;
 * without a remembered car or with the pref off, nothing happens.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        // v1.3.3: resume dynamic-wallpaper rotation after a reboot, even when
        // auto-start of the session is off. Cheap when the feature is disabled.
        runCatching { app.x3pro.video.DynamicWallpaper.startLifecycle(context) }
        if (!PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, false)) return
        if (!AppSettings.autoConnectSavedWireless(context)) return
        val car = AppSettings.wirelessCar(context)
        if (car == null) {
            Log.i(TAG, "boot: auto-start on but no wireless car remembered -- nothing to start")
            return
        }
        Log.i(TAG, "boot: auto-starting wireless session with ${car.name}")
        // Statement form, not a chain: the mockable android.jar used by unit
        // tests returns null from setAction/putExtra, which would NPE a chain.
        val serviceIntent = Intent(context, UsbLinkForegroundService::class.java)
        serviceIntent.action = UsbLinkForegroundService.ACTION_START_WIRELESS
        serviceIntent.putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, car.address)
        serviceIntent.putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, car.name)
        context.startForegroundService(serviceIntent)
    }

    companion object {
        private const val TAG = "BootReceiver"
        const val KEY = "auto_start_session_boot"
    }
}