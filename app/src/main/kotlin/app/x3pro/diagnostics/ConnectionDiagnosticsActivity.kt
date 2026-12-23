package app.x3pro.diagnostics

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import app.x3pro.BuildConfig
import app.x3pro.connection.ConnectionSnapshot
import app.x3pro.connection.ConnectionStateHolder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live connection status plus a local pre-flight check for common Android Auto
 * setup problems. Checks are informational: this screen never changes system
 * settings or enables powerful permissions on the user's behalf.
 */
class ConnectionDiagnosticsActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    private lateinit var statusView: TextView
    private lateinit var checksView: TextView
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var colors: app.x3pro.ui.theme.ThemeColors

    private val listener: (ConnectionSnapshot) -> Unit = { snapshot ->
        mainHandler.post { render(snapshot) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        colors = app.x3pro.ui.theme.ThemeColors.forTheme(this, app.x3pro.ui.theme.AppTheme.current(this))
        statusView = textView(15f)
        checksView = textView(14f)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(24))
            setBackgroundColor(colors.bg)
        }

        content.addView(textView(25f).apply {
            text = "X3Pro diagnostics"
            setPadding(0, 0, 0, dp(6))
        })
        content.addView(textView(12f).apply {
            text = "Local checks only • No data is uploaded"
            setTextColor(colors.textLo)
            setPadding(0, 0, 0, dp(18))
        })

        content.addView(sectionTitle("Connection status"))
        content.addView(statusView)
        content.addView(sectionTitle("Device readiness"))
        content.addView(checksView)

        content.addView(actionButton(getString(app.x3pro.R.string.ui_diag_open_inspector)) {
            startActivity(Intent(this, HeadUnitInspectorActivity::class.java))
        })
        content.addView(actionButton(getString(app.x3pro.R.string.ui_diag_run_checks)) { runChecks() })
        content.addView(actionButton(getString(app.x3pro.R.string.ui_diag_share_log)) { shareLog() })
        content.addView(actionButton(getString(app.x3pro.R.string.ui_diag_clear_log)) { clearLog() })
        content.addView(actionButton(getString(app.x3pro.R.string.ui_diag_open_aa_settings)) {
            val intent = Intent("android.settings.APPLICATION_DETAILS_SETTINGS").apply {
                data = android.net.Uri.parse("package:com.google.android.projection.gearhead")
            }
            runCatching { startActivity(intent) }.onFailure {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        setContentView(scroll)
        runChecks()
        render(ConnectionStateHolder.snapshot)
    }

    private fun textView(size: Float) = TextView(this).apply {
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setLineSpacing(dp(5).toFloat(), 1f)
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        setTextColor(colors.accent)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.topMargin = dp(8)
        layoutParams = params
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    override fun onResume() {
        super.onResume()
        ConnectionStateHolder.addListener(listener)
        render(ConnectionStateHolder.snapshot)
        runChecks()
    }

    override fun onPause() {
        ConnectionStateHolder.removeListener(listener)
        super.onPause()
    }

    private fun runChecks() {
        val rows = mutableListOf<String>()
        fun add(ok: Boolean, label: String, detail: String = "") {
            rows += "${if (ok) "✓" else "!"}  $label${if (detail.isBlank()) "" else "\n    $detail"}"
        }

        val aaInstalled = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo("com.google.android.projection.gearhead", 0)
        }.isSuccess
        add(aaInstalled, "Android Auto installed", if (aaInstalled) "Package detected" else "Install or update Android Auto")

        val wifiEnabled = runCatching {
            applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        }.getOrNull()?.isWifiEnabled == true
        add(wifiEnabled, "Wi-Fi enabled", if (wifiEnabled) "Ready for wireless discovery" else "Enable Wi-Fi for wireless connection")

        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        add(micGranted, "Microphone permission", if (micGranted) "Granted" else "Needed only for microphone/audio capture features")

        val locationGranted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        add(locationGranted, "Location permission", if (locationGranted) "Granted" else "May be required by Wi-Fi discovery on this Android version")

        val notificationsGranted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        add(notificationsGranted, "Notification permission", if (notificationsGranted) "Granted / not required" else "Allow notifications so connection status can remain visible")

        val power = getSystemService(POWER_SERVICE) as PowerManager
        val batteryExempt = Build.VERSION.SDK_INT < 23 || power.isIgnoringBatteryOptimizations(packageName)
        add(batteryExempt, "Battery optimization", if (batteryExempt) "App is exempt" else "Some phones may stop background connection; consider allowing unrestricted battery use")

        val usbSupported = packageManager.hasSystemFeature(PackageManager.FEATURE_USB_ACCESSORY)
        add(usbSupported, "USB accessory feature", if (usbSupported) "Available on this device" else "This phone may not support accessory mode")

        val identityReady = runCatching { app.x3pro.aa.AaIdentity.load(this) }.isSuccess
        add(identityReady, "Android Auto receiver identity", if (identityReady) "Certificate and key loaded" else "Receiver certificate/key could not be loaded")

        checksView.text = buildString {
            appendLine("Build: ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA})")
            appendLine("Android: ${Build.VERSION.RELEASE} • API ${Build.VERSION.SDK_INT}")
            appendLine("Checked: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine()
            append(rows.joinToString("\n\n"))
            appendLine()
            appendLine()
            append("A warning is a setup hint, not proof that this feature is the cause of a connection failure.")
        }
    }

    private fun shareLog() {
        runCatching {
            val logger = DiagnosticLogger(applicationContext, "diagnostics")
            val file = logger.latestLogFile()
            if (!file.exists() || file.length() == 0L) {
                android.widget.Toast.makeText(this, getString(app.x3pro.R.string.ui_diag_no_log), android.widget.Toast.LENGTH_SHORT).show()
            } else {
                startActivity(Intent.createChooser(logger.shareFileIntent(file), getString(app.x3pro.R.string.ui_diag_share_chooser)))
            }
        }.onFailure {
            android.widget.Toast.makeText(this, getString(app.x3pro.R.string.ui_diag_share_failed, it.message ?: "?"), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun clearLog() {
        runCatching {
            DiagnosticLogger.clearAll(applicationContext)
            android.widget.Toast.makeText(this, getString(app.x3pro.R.string.ui_diag_log_cleared), android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure {
            android.widget.Toast.makeText(this, getString(app.x3pro.R.string.ui_diag_clear_failed, it.message ?: "?"), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun render(snapshot: ConnectionSnapshot) {
        statusView.text = buildString {
            appendLine("Phase: ${snapshot.phase}")
            appendLine("Link: ${snapshot.link}")
            appendLine("Wireless: ${snapshot.wireless}")
            appendLine("Accessory: ${snapshot.accessoryManufacturer ?: "-"} / ${snapshot.accessoryModel ?: "-"}")
            appendLine("Bytes received: ${snapshot.bytesRead}")
            appendLine("Bytes sent: ${snapshot.bytesWritten}")
            appendLine("Reconnect attempts: ${snapshot.reconnectAttempts}")
            append("Last error: ${snapshot.lastError ?: "-"}")
        }
    }
}
