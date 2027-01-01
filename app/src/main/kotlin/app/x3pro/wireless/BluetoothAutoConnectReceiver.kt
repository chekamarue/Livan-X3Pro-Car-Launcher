package app.x3pro.wireless

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import app.x3pro.connection.ConnectionPhase
import app.x3pro.connection.ConnectionStateHolder
import app.x3pro.connection.WirelessPhase
import app.x3pro.service.UsbLinkForegroundService
import app.x3pro.settings.AppSettings

/**
 * Auto-connects the saved wireless car when its Bluetooth link comes up
 * (phone re-paired / re-enters the car), and stops the wireless session
 * when that link drops. Matches the device by the Wi-Fi Direct address
 * stored for the saved car -- the BT MAC is not separately recorded, so
 * this only fires when the Bluetooth device address equals the saved
 * wireless address; head units that pair BT and Wi-Fi Direct under the
 * same address are covered.
 *
 * Adapted from LUN-Gx3pro's BluetoothAutoConnectReceiver (GPL-3.0,
 * credits in docs/LUN_GX3PRO_COMPARATIVE_AUDIT.md); matching tightened
 * to the Wi-Fi Direct address we actually store.
 */
class BluetoothAutoConnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val savedCar = AppSettings.wirelessCar(context) ?: return
        val device = androidx.core.content.IntentCompat.getParcelableExtra(
            intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java,
        )

        if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            if (device != null && device.address.equals(savedCar.address, ignoreCase = true)) {
                Log.i(TAG, "Saved car BT disconnected -- stopping wireless session")
                runCatching {
                    context.startService(
                        Intent(context, UsbLinkForegroundService::class.java)
                            .setAction(UsbLinkForegroundService.ACTION_STOP)
                    )
                }
            }
            return
        }

        if (!AppSettings.autoConnectSavedWireless(context)) return
        val isAclConnect = action == BluetoothDevice.ACTION_ACL_CONNECTED
        val isProfileConnect = (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED ||
            action == BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED) &&
            intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED
        if (!isAclConnect && !isProfileConnect) return
        if (device == null || !device.address.equals(savedCar.address, ignoreCase = true)) return

        val snap = ConnectionStateHolder.snapshot
        if (snap.phase == ConnectionPhase.STREAMING) return
        if (snap.wireless == WirelessPhase.SEARCHING || snap.wireless == WirelessPhase.CONNECTING) return

        Log.i(TAG, "Car BT connected ($action) -- starting wireless for ${savedCar.name}")
        val serviceIntent = Intent(context, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_WIRELESS)
            .putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, savedCar.address)
            .putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, savedCar.name)
            .putExtra(UsbLinkForegroundService.EXTRA_AUTO_RECONNECT, true)
            .putExtra(UsbLinkForegroundService.EXTRA_LAUNCH_AUTOSTART, true)
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(serviceIntent)
            else context.startService(serviceIntent)
        }.onFailure { Log.w(TAG, "Could not start foreground service", it) }
    }

    companion object { private const val TAG = "BtAutoConnect" }
}
