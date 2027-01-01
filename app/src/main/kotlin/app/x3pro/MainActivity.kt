package app.x3pro

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.widget.Toast
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import androidx.activity.compose.setContent
import app.x3pro.aa.AaTlsReceiver
import app.x3pro.aa.AaSessionProbe
import app.x3pro.aa.AaVersionProbe
import app.x3pro.connection.ConnectionStateHolder
import app.x3pro.onboarding.OnboardingActivity
import app.x3pro.service.UsbLinkForegroundService
import app.x3pro.settings.AppSettings
import app.x3pro.settings.SettingsActivity

/**
 * Placeholder entry point. Real bring-up flow (MediaProjection capture, USB
 * transport) lands once the CarbitLink wire protocol is confirmed — see
 * claude/roadmap.md. The buttons below are all real and usable today;
 * everything else in the app is still a stub.
 */
class MainActivity : androidx.activity.ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }


    companion object {
        private const val TAG = "MainActivity"
        private const val PREF_ONBOARDING_SHOWN = "onboarding_shown"
        private const val PREF_FREE_NOTICE_LAST_SHOWN = "free_app_notice_last_shown_ms"
        /** The free-app / anti-scam notice reappears once this much time has passed. */
        private const val FREE_NOTICE_INTERVAL_MS = 3L * 24 * 60 * 60 * 1000 // 3 days
        const val ACTION_CONNECT = "app.x3pro.action.CONNECT"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i(TAG, "onCreate: launch intent action=${intent?.action} extras=${intent?.extras}")
        app.x3pro.diagnostics.CrashMarker.consumeLastCrash(this)?.let { summary ->
            Toast.makeText(this, getString(R.string.ui_main_restarted_after_crash, summary), Toast.LENGTH_LONG).show()
        }
        val prefs = getPreferences(MODE_PRIVATE)
        val lastNotice = prefs.getLong(PREF_FREE_NOTICE_LAST_SHOWN, 0L)
        val showFreeNotice = androidx.compose.runtime.mutableStateOf(
            System.currentTimeMillis() - lastNotice >= FREE_NOTICE_INTERVAL_MS
        )
        setContent {
            app.x3pro.ui.theme.X3ProTheme {
                if (showFreeNotice.value) {
                    app.x3pro.ui.FreeAppNoticeDialog(onDismiss = {
                        prefs.edit().putLong(PREF_FREE_NOTICE_LAST_SHOWN, System.currentTimeMillis()).apply()
                        showFreeNotice.value = false
                        maybeShowOnboarding()
                    })
                }
                app.x3pro.ui.HomeScreen(
                    app.x3pro.ui.HomeActions(
                        onConnectWireless = { openWireless() },
                        onSettings = { open(SettingsActivity::class.java) },
                        onDiagnostics = { open(app.x3pro.diagnostics.ConnectionDiagnosticsActivity::class.java) },
                        onDestination = { open(app.x3pro.map.DestinationPickerActivity::class.java) },
                    ),
                )
            }
        }
        // On first launch the onboarding waits until the free-app notice is dismissed.
        if (!showFreeNotice.value) maybeShowOnboarding()
        when (intent?.action) {
            ACTION_CONNECT -> handleConnectIntent(intent)
            UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> maybeAutoStartOnAttach(intent)
            // Regular launch: launcher taps deliver ACTION_MAIN (not null),
            // so both must trigger the saved-car auto-start.
            null, Intent.ACTION_MAIN -> maybeAutoStartSavedWireless()
            else -> maybeStartAaTls(intent)
        }
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED &&
            checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            // The car asks the phone for GPS for navigation and clock features.
            requestPermissions(arrayOf(
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
            ), 8)
        }
        // Phone screen (contacts/recents) reads these; denial shows a notice in the screen.
        val phonePerms = arrayOf(
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.READ_CALL_LOG,
            android.Manifest.permission.CALL_PHONE,
        ).filter {
            checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (phonePerms.isNotEmpty()) requestPermissions(phonePerms.toTypedArray(), 12)
    }

    /**
     * Auto-starts the ADB handshake probe, but ONLY when this Activity was
     * actually launched by the USB_ACCESSORY_ATTACHED intent -- i.e. only
     * when the user picked X3Pro in Android's resolver chooser. This is
     * the fix for the previous attempt (claude/roadmap.md): wiring this to
     * UsbAttachReceiver instead fired on EVERY attach regardless of which
     * app was chosen, racing against CarbitLink even when CarbitLink was
     * picked. MainActivity only ever gets this intent when X3Pro is the
     * one chosen, so there's no race with CarbitLink anymore.
     */
    /**
     * Debug-build-only headless entry point for the AA TLS receiver, so it can
     * be driven over adb rather than by tapping Developer Tools:
     *
     *   adb shell am start -n app.x3pro/.MainActivity --es aa_tls start \
     *       [--es aa_mode dial|listen] [--es aa_role server|client|auto] \
     *       [--ei aa_port 5277] [--es aa_host 127.0.0.1]
     *
     *   adb shell am start -n app.x3pro/.MainActivity --es aa_tls stop
     *
     * Refuses to do anything outside a debuggable build, so a release APK
     * can't be poked into opening a listener from the shell.
     */
    private fun maybeStartAaTls(intent: Intent?) {
        val probe = intent?.getStringExtra("aa_probe")
        if (probe != null) {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                when (probe) {
                    "stop" -> { AaVersionProbe.active?.stop(); AaSessionProbe.active?.stop() }
                    "session" -> if (AaSessionProbe.active == null) {
                        val cfg = AaSessionProbe.Config(
                            versionMajor = intent.getIntExtra("aa_vmajor", -1).takeIf { it >= 0 },
                            versionMinor = intent.getIntExtra("aa_vminor", -1).takeIf { it >= 0 },
                        )
                        AaSessionProbe(this, cfg).start()
                    }
                    else -> if (AaVersionProbe.active == null) AaVersionProbe(this).start()
                }
            }
            return
        }

        val op = intent?.getStringExtra("aa_tls") ?: return
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) {
            Log.w(TAG, "aa_tls='$op' ignored: not a debuggable build")
            return
        }

        if (op == "stop") {
            Log.i(TAG, "aa_tls: stopping receiver")
            AaTlsReceiver.active?.stop()
            Toast.makeText(this, "AA TLS receiver stopped", Toast.LENGTH_SHORT).show()
            return
        }

        if (AaTlsReceiver.active != null) {
            Log.w(TAG, "aa_tls: receiver already running, ignoring '$op'")
            Toast.makeText(this, "AA TLS receiver already running", Toast.LENGTH_SHORT).show()
            return
        }

        val mode = when (intent.getStringExtra("aa_mode")?.lowercase()) {
            "listen" -> AaTlsReceiver.Mode.LISTEN
            else -> AaTlsReceiver.Mode.DIAL
        }
        val role = when (intent.getStringExtra("aa_role")?.lowercase()) {
            "server" -> AaTlsReceiver.TlsRole.SERVER
            "client" -> AaTlsReceiver.TlsRole.CLIENT
            else -> AaTlsReceiver.TlsRole.AUTO
        }
        val config = AaTlsReceiver.Config(
            mode = mode,
            host = intent.getStringExtra("aa_host") ?: "127.0.0.1",
            port = intent.getIntExtra("aa_port", 5277),
            tlsRole = role,
        )
        Log.i(TAG, "aa_tls: starting receiver $config")
        AaTlsReceiver(this, config).start()
        Toast.makeText(this, "AA TLS receiver: ${mode.name}/${role.name}", Toast.LENGTH_SHORT).show()
    }

    private fun maybeAutoStartOnAttach(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return
        @Suppress("DEPRECATION")
        val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY) ?: return
        Log.i(TAG, "maybeAutoStartOnAttach: launched via attach intent, starting car session")
        val serviceIntent = Intent(this, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_SESSION)
            .putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
        startForegroundService(serviceIntent)
    }

    /** Handles ACTION_CONNECT intent with optional `car` or `address` query parameters.
     *  URI format: x3pro://connect?car=CarName&address=192.168.1.100
     *  If only `car` is given, looks up the remembered car's address. */
    private fun handleConnectIntent(intent: Intent) {
        val uri = intent.data ?: return
        if (uri.scheme != "x3pro" || uri.host != "connect") return
        val car = uri.getQueryParameter("car")
        val address = uri.getQueryParameter("address")
        Log.i(TAG, "handleConnectIntent: car='$car' address='$address'")
        // Deep links may only target the remembered car; arbitrary addresses
        // from external intents are rejected.
        val target = car?.let { AppSettings.wirelessCar(this)?.takeIf { saved -> saved.name == it } }
            ?: address?.let { addr -> AppSettings.wirelessCar(this)?.takeIf { it.address == addr } }
        if (target == null) {
            Log.w(TAG, "handleConnectIntent: no matching car found")
            Toast.makeText(this, getString(R.string.ui_connect_not_found), Toast.LENGTH_SHORT).show()
            return
        }
        val serviceIntent = Intent(this, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_WIRELESS)
            .putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, target.name)
            .putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, target.address)
        startForegroundService(serviceIntent)
    }

    // When the app is already running, picking it in the USB chooser delivers
    // the attach intent here instead of onCreate.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Log.i(TAG, "onNewIntent: action=${intent.action}")
        when (intent.action) {
            ACTION_CONNECT -> handleConnectIntent(intent)
            else -> {
                maybeAutoStartOnAttach(intent)
                maybeStartAaTls(intent)
            }
        }
    }

    private fun maybeShowOnboarding() {
        val prefs = getPreferences(MODE_PRIVATE)
        if (prefs.getBoolean(PREF_ONBOARDING_SHOWN, false)) return
        prefs.edit().putBoolean(PREF_ONBOARDING_SHOWN, true).apply()
        startActivity(Intent(this, OnboardingActivity::class.java))
    }

    private fun open(activity: Class<*>) {
        startActivity(Intent(this, activity))
    }

    private fun maybeAutoStartSavedWireless() {
        if (!AppSettings.autoConnectSavedWireless(this)) {
            Log.i(TAG, "maybeAutoStartSavedWireless: auto-connect disabled -- skipping")
            return
        }
        val car = AppSettings.wirelessCar(this)
        if (car == null) {
            Log.i(TAG, "maybeAutoStartSavedWireless: no saved car -- skipping")
            return
        }
        val snapshot = ConnectionStateHolder.snapshot
        if (snapshot.link == app.x3pro.connection.CarLink.WIRELESS ||
            snapshot.phase == app.x3pro.connection.ConnectionPhase.STREAMING
        ) {
            // A wireless session is already running (or was mid-reconnect);
            // starting a second one would fight it. Said aloud because this
            // used to be a silent return that made launch auto-connect look
            // randomly broken in the logs.
            Log.i(TAG, "maybeAutoStartSavedWireless: already linked (link=${snapshot.link} phase=${snapshot.phase}) -- skipping")
            return
        }
        Log.i(TAG, "maybeAutoStartSavedWireless: auto-starting '${car.name}' ${car.address}")
        val serviceIntent = Intent(this, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_WIRELESS)
            .putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, car.address)
            .putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, car.name)
            .putExtra(UsbLinkForegroundService.EXTRA_AUTO_RECONNECT, true)
            .putExtra(UsbLinkForegroundService.EXTRA_LAUNCH_AUTOSTART, true)
        startForegroundService(serviceIntent)
    }

    private fun openWireless() {
        startActivity(
            Intent(this, NearbyCarsActivity::class.java)
                .putExtra(UsbLinkForegroundService.EXTRA_MANUAL_PICKER, true)
        )
    }
}
