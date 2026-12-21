package app.x3pro.diagnostics

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.x3pro.R
import com.google.android.material.button.MaterialButton

/**
 * What's actually still useful day to day: export logs, and the interactive
 * on-phone AA preview. The early RE-phase probes (USB sniffer, ADB
 * handshake probe, raw AA TLS receiver, AA version-only probe) are
 * superseded by the real session path (AaSessionProbe) and were removed
 * from here -- their code is untouched (AaTlsReceiver.kt, AaVersionProbe.kt,
 * UsbLinkForegroundService's sniffer/ADB-probe actions) in case protocol
 * work ever needs to isolate a single rung again.
 */
class DeveloperToolsActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    private lateinit var colors: app.x3pro.ui.theme.ThemeColors


    companion object {
        private const val TAG = "DeveloperToolsActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        colors = app.x3pro.ui.theme.ThemeColors.forTheme(this, app.x3pro.ui.theme.AppTheme.current(this))
        val pad = dp(24)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(colors.bg)
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.ui_dev_title)
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setPadding(0, 0, 0, dp(20))
        })

        root.addView(button(getString(R.string.ui_dev_export_log)) { exportLatestLog() })
        root.addView(button(getString(R.string.ui_dev_save_log)) { saveLogToDownloads() })
        root.addView(button(getString(R.string.ui_dev_save_bundle)) { saveBundle() })
        root.addView(button(getString(R.string.ui_dev_clear_logs)) { clearLogs() })

        root.addView(section(getString(R.string.ui_dev_preview_section)))

        root.addView(button(getString(R.string.ui_dev_preview)) {
            startActivity(Intent(this@DeveloperToolsActivity, app.x3pro.aa.AaPreviewActivity::class.java))
        })

        root.addView(section(getString(R.string.ui_dev_obd_section)))

        root.addView(button(getString(R.string.ui_dev_obd_open)) {
            startActivity(Intent(this@DeveloperToolsActivity, app.x3pro.vehicle.ObdCompanionActivity::class.java))
        })

        setContentView(
            ScrollView(this).apply {
                addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            },
        )
    }

    private fun section(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(colors.textLo)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(0, dp(16), 0, dp(8))
    }

    private fun button(label: String, onClick: () -> Unit) = MaterialButton(
        this,
        null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle,
    ).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(6)
        }
        cornerRadius = dp(16)
        setTextColor(colors.text)
        strokeColor = ColorStateList.valueOf(colors.outline)
        strokeWidth = dp(1)
        rippleColor = ColorStateList.valueOf(Color.argb(0x33, 255, 255, 255))
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun exportLatestLog() {
        // Every subsystem's DiagnosticLogger now writes into the one shared,
        // already-interleaved current log file -- nothing to merge anymore.
        val logger = DiagnosticLogger(this, "app")
        val file = logger.latestLogFile()
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(this, getString(R.string.ui_dev_no_logs), Toast.LENGTH_LONG).show()
            return
        }
        Log.i(TAG, "exportLatestLog: sharing ${file.name} (${file.length()} bytes)")
        Toast.makeText(this, getString(R.string.ui_dev_sharing, file.name), Toast.LENGTH_SHORT).show()
        startActivity(
            Intent.createChooser(
                logger.shareFileIntent(file),
                getString(R.string.ui_dev_export_log),
            )
        )
    }

    private fun clearLogs() {
        DiagnosticLogger.clearAll(this)
        Toast.makeText(this, getString(R.string.ui_dev_clear_logs), Toast.LENGTH_SHORT).show()
    }

    private fun saveLogToDownloads() {
        val logger = DiagnosticLogger(this, "app")
        val file = logger.latestLogFile()
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(this, getString(R.string.ui_dev_no_logs), Toast.LENGTH_LONG).show()
            return
        }
        val name = logger.saveToDownloads(file)
        Toast.makeText(
            this,
            if (name != null) getString(R.string.ui_dev_saved, name) else getString(R.string.ui_dev_save_failed),
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun saveBundle() {
        val dir = java.io.File(getExternalFilesDir(null), "bundles")
        val (snap, trip) = DiagnosticBundle.liveText()
        val text = DiagnosticBundle.reportText(snap, PerfStats.summary(), CrashMarker.peekLastCrashTrace(this), trip)
        val file = DiagnosticBundle.write(this, dir, text)
        val name = DiagnosticLogger(this, "app").saveToDownloads(file)
        Toast.makeText(
            this,
            if (name != null) getString(R.string.ui_dev_saved, name) else getString(R.string.ui_dev_bundle_failed),
            Toast.LENGTH_LONG,
        ).show()
    }
}
