package app.x3pro.vehicle

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.settings.AppSettings
import app.x3pro.video.CarScreenPresentation

/** Read-only OBD-II dashboard for the car screen: no clearing faults, no ECU writes. */
class ObdCarPresentation(
    context: Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private val main = Handler(Looper.getMainLooper())
    private var transport: ObdTransport? = null
    private val values = linkedMapOf<Int, Int>()
    private val vinFragments = mutableListOf<String>()
    private val dtcs = linkedSetOf<String>()
    private lateinit var status: TextView
    private lateinit var valueGrid: LinearLayout
    private lateinit var dtcText: TextView
    private lateinit var vinText: TextView
    private lateinit var connectButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = app.x3pro.i18n.AppLanguage.uiContext(context)
        setContentView(app.x3pro.i18n.AppLanguage.directed(build(ui), ui))
        renderValues(ui)
        renderDtcs(ui)
    }

    override fun onStop() {
        transport?.disconnect()
        transport = null
        super.onStop()
    }

    @SuppressLint("MissingPermission") // permission is checked before bondedDevices/connect
    private fun connect() {
        val ui = app.x3pro.i18n.AppLanguage.uiContext(context)
        if (!AppSettings.obdCompanionEnabled(context)) {
            status.text = ui.getString(R.string.car_obd_enable_in_settings)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            status.text = ui.getString(R.string.car_obd_permission_needed)
            return
        }
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        val target = adapter?.bondedDevices?.firstOrNull()
        if (target == null) {
            status.text = ui.getString(R.string.car_obd_no_adapter)
            return
        }

        connectButton.isEnabled = false
        status.text = ui.getString(R.string.ui_dev_obd_connecting, target.name ?: target.address)
        transport?.disconnect()
        transport = ObdTransport(context).also { t ->
            val ok = t.connect(target.address, object : ObdTransport.Listener {
                override fun onLine(line: String) {
                    main.post { handleLine(line) }
                }

                override fun onClosed() {
                    main.post {
                        status.text = ui.getString(R.string.ui_dev_obd_closed)
                        connectButton.isEnabled = true
                    }
                }

                override fun onError(message: String) {
                    main.post {
                        status.text = ui.getString(R.string.ui_dev_obd_read_failed, message)
                        connectButton.isEnabled = true
                    }
                }
            })
            if (!ok) connectButton.isEnabled = true
        }
    }

    private fun handleLine(line: String) {
        val ui = app.x3pro.i18n.AppLanguage.uiContext(context)
        Obd.decodeMode01(line)?.let { decoded ->
            values[decoded.pid.id] = decoded.value
            status.text = ui.getString(R.string.ui_dev_obd_connected)
            renderValues(ui)
            return
        }
        Obd.decodeMode03Dtc(line).forEach { code -> dtcs += code.body }
        if (dtcs.isNotEmpty()) renderDtcs(ui)
        if (line.replace(" ", "").uppercase().startsWith("4902")) {
            vinFragments += line
            Obd.decodeVinFragments(vinFragments)?.let { vinText.text = ui.getString(R.string.ui_dev_obd_vin, it) }
        }
    }

    private fun renderValues(ui: Context) {
        valueGrid.removeAllViews()
        Obd.SUPPORTED_PIDS.forEach { pid ->
            valueGrid.addView(row(ui, pid.name, values[pid.id]?.let { "$it ${pid.unit}" } ?: "…"))
        }
    }

    private fun renderDtcs(ui: Context) {
        dtcText.text = if (dtcs.isEmpty()) ui.getString(R.string.ui_dev_obd_dtc_empty) else dtcs.joinToString("\n") { c ->
            val r = DtcParser.parse(c)
            if (r is DtcParser.DtcResult.Code) ui.getString(R.string.ui_dev_obd_dtc_line, c, r.description ?: ui.getString(R.string.ui_dev_obd_dtc_specific, c)) else c
        }
    }

    private fun build(ui: Context): View {
        fun dp(v: Int) = app.x3pro.ui.dp(ui, v)
        val colors = app.x3pro.ui.theme.ThemeColors.forTheme(ui, app.x3pro.ui.theme.AppTheme.current(ui))
        val root = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(18), dp(24), dp(16))
            setBackgroundColor(colors.bg)
        }
        root.addView(label(ui, ui.getString(R.string.car_obd_title), 28f, colors.text, true))
        status = label(ui, ui.getString(R.string.car_obd_ready), 16f, colors.textLo, false).also {
            root.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        connectButton = label(ui, ui.getString(R.string.ui_dev_obd_connect), 18f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(colors.accent) }
            setOnClickListener { connect() }
        }
        root.addView(connectButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply { topMargin = dp(16) })
        valueGrid = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        root.addView(valueGrid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(16) })
        vinText = label(ui, "", 15f, colors.textLo, false)
        root.addView(vinText)
        root.addView(label(ui, ui.getString(R.string.ui_dev_obd_dtc_hint), 17f, colors.text, true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        dtcText = label(ui, "", 15f, colors.textLo, false)
        root.addView(dtcText)
        return root
    }

    private fun row(ui: Context, name: String, value: String): View {
        fun dp(v: Int) = app.x3pro.ui.dp(ui, v)
        val colors = app.x3pro.ui.theme.ThemeColors.forTheme(ui, app.x3pro.ui.theme.AppTheme.current(ui))
        return LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(colors.card); setStroke(dp(1), colors.outline) }
            addView(label(ui, name, 17f, colors.text, false), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(label(ui, value, 22f, colors.accent, true))
        }.also { it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)).apply { bottomMargin = dp(8) } }
    }

    private fun label(ui: Context, textValue: String, sp: Float, color: Int, bold: Boolean) = TextView(ui).apply {
        text = textValue
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = if (bold) AppFonts.bold(ui) else AppFonts.regular(ui)
        includeFontPadding = false
    }
}
