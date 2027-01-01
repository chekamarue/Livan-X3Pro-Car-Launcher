package app.x3pro.vehicle

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.preference.PreferenceManager
import app.x3pro.R
import app.x3pro.settings.AppSettings
import com.google.android.material.button.MaterialButton

/**
 * Phase 4 (v1.3.0): the read-only OBD-II companion screen. Opt-in twice
 * over -- a persistent preference ([AppSettings.obdCompanionEnabled]) and a
 * fresh connect tap each time -- and read-only end to end: this screen can
 * only ever start [ObdTransport] (mode-01 requests) and display what the
 * vehicle reports. No fault clearing, no ECU writes, no background
 * Bluetooth. Everything runs on the main thread over the UI, and the BT
 * pump lives in [ObdTransport]'s own daemon thread.
 */
class ObdCompanionActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var colors: app.x3pro.ui.theme.ThemeColors

    private lateinit var statusText: TextView
    private lateinit var dtcText: TextView
    private lateinit var connectButton: MaterialButton
    private lateinit var valuesText: TextView
    private lateinit var vinText: TextView

    private var transport: ObdTransport? = null
    private val dtcsSeen = linkedSetOf<String>()
    private val latestValues = linkedMapOf<Int, Int>()
    private val vinFragments = mutableListOf<String>()

    companion object {
        private const val PREF_OBD = "obd_companion_enabled"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        colors = app.x3pro.ui.theme.ThemeColors.forTheme(this, app.x3pro.ui.theme.AppTheme.current(this))
        val pad = dp(24)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.ui_dev_obd_section)
            setTextColor(colors.textLo)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, dp(16))
        })

        val toggle = button(getString(R.string.ui_dev_obd_enable)) { toggleCompanion() }
        root.addView(toggle)

        connectButton = button(getString(R.string.ui_dev_obd_connect)) { connect() }
        root.addView(connectButton)

        statusText = TextView(this).apply {
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, dp(16), 0, 0)
            text = getString(R.string.ui_dev_obd_enable_off)
        }
        root.addView(statusText)

        valuesText = TextView(this).apply {
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(0, dp(12), 0, 0)
            text = getString(R.string.ui_dev_obd_values_empty)
        }
        root.addView(valuesText)

        vinText = TextView(this).apply {
            setTextColor(colors.textLo)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(12), 0, 0)
        }
        root.addView(vinText)

        dtcText = TextView(this).apply {
            setTextColor(colors.textLo)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(12), 0, 0)
            text = getString(R.string.ui_dev_obd_dtc_empty)
        }
        root.addView(dtcText)

        setContentView(
            ScrollView(this).apply {
                addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            },
        )
        refreshToggleLabel()
    }

    override fun onDestroy() {
        // Close the socket: the pump thread is blocked in read(), so it only
        // ends when the socket does -- dropping the reference alone leaked the
        // thread, the socket and this Activity.
        transport?.disconnect()
        transport = null
        super.onDestroy()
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

    private fun dp(value: Int): Int = app.x3pro.ui.dp(this, value)

    private fun toggleCompanion() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val now = !prefs.getBoolean(PREF_OBD, false)
        prefs.edit().putBoolean(PREF_OBD, now).apply()
        refreshToggleLabel()
    }

    private fun refreshToggleLabel() {
        val enabled = AppSettings.obdCompanionEnabled(this)
        statusText.text = getString(
            if (enabled) R.string.ui_dev_obd_enable_on else R.string.ui_dev_obd_enable_off,
        )
    }

    @SuppressLint("MissingPermission") // checked before every call below
    private fun connect() {
        if (!AppSettings.obdCompanionEnabled(this)) {
            Toast.makeText(this, getString(R.string.ui_dev_obd_opt_in_required), Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 4711)
            return
        }
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = manager?.adapter
        if (adapter == null) {
            Toast.makeText(this, getString(R.string.ui_dev_obd_no_devices), Toast.LENGTH_LONG).show()
            return
        }
        val paired = adapter.bondedDevices
        if (paired.isNullOrEmpty()) {
            Toast.makeText(this, getString(R.string.ui_dev_obd_no_devices), Toast.LENGTH_LONG).show()
            return
        }

        val target = paired.first()
        // A fresh connection must not merge with fragments from a previous
        // (possibly half-finished) VIN read (BUG-038).
        vinFragments.clear()
        statusText.text = getString(R.string.ui_dev_obd_connecting, target.name ?: target.address)
        connectButton.isEnabled = false
        transport = ObdTransport(this).also { t ->
            val ok = t.connect(target.address, object : ObdTransport.Listener {
                override fun onLine(line: String) {
                    main.post { handleLine(line) }
                }

                override fun onClosed() {
                    main.post {
                        statusText.text = getString(R.string.ui_dev_obd_closed)
                        connectButton.isEnabled = true
                    }
                }

                override fun onError(message: String) {
                    main.post {
                        statusText.text = getString(R.string.ui_dev_obd_read_failed, message)
                        connectButton.isEnabled = true
                    }
                }
            })
            if (!ok) {
                connectButton.isEnabled = true
            }
        }
    }

    /**
     * Receives raw adapter lines. Mode-01 replies update the live values
     * grid, mode-03 replies are decoded via [Obd.decodeMode03Dtc] and
     * explained with [DtcParser], and mode-09 PID 02 replies via
     * [Obd.decodeVin]. Unknown lines are ignored -- read-only and never
     * surprising.
     */
    private fun handleLine(line: String) {
        Obd.decodeMode01(line)?.let { decoded ->
            latestValues[decoded.pid.id] = decoded.value
            valuesText.text = Obd.SUPPORTED_PIDS.joinToString("\n") { pid ->
                latestValues[pid.id]?.let { getString(R.string.ui_dev_obd_value_line, pid.name, it, pid.unit) }
                    ?: getString(R.string.ui_dev_obd_value_waiting, pid.name)
            }
            return
        }
        Obd.decodeMode03Dtc(line).forEach { code ->
            if (dtcsSeen.add(code.body)) {
                dtcText.text = dtcsSeen.joinToString("\n") { c ->
                    val r = DtcParser.parse(c)
                    if (r is DtcParser.DtcResult.Code) {
                        getString(R.string.ui_dev_obd_dtc_line, c, r.description ?: getString(R.string.ui_dev_obd_dtc_specific, c))
                    } else c
                }
            }
        }
        // Multi-fragment VIN first (adapters split 17 chars across 2-3
        // responses); fall back to the single-fragment decode.
        if (line.replace(" ", "").uppercase().startsWith("49")) vinFragments += line
        Obd.decodeVinFragments(vinFragments)?.let { vinText.text = getString(R.string.ui_dev_obd_vin, it); return }
        Obd.decodeVin(line)?.let { vinText.text = getString(R.string.ui_dev_obd_vin, it) }
    }
}