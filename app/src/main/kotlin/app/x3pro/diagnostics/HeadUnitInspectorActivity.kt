package app.x3pro.diagnostics

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** Read-only inspector: reports PXC fields actually sent by the head unit and labels local phone data separately. */
class HeadUnitInspectorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
            setBackgroundColor(Color.rgb(14, 17, 22))
        }
        fun heading(value: String) = TextView(this).apply {
            text = value; setTextColor(Color.rgb(126, 190, 255)); setTextSize(18f)
            setPadding(0, dp(18), 0, dp(8))
        }
        fun body(value: String) = TextView(this).apply {
            text = value; setTextColor(Color.rgb(240, 243, 246)); setTextSize(14f)
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        root.addView(TextView(this).apply {
            text = "X3Pro – Head Unit Inspector"; setTextColor(Color.WHITE); setTextSize(23f)
        })
        root.addView(body("Read-only report • Data stays on this device"))

        val info = HeadUnitInspectorStore.payload(this)
        val received = HeadUnitInspectorStore.receivedAt(this)
        root.addView(heading("Head unit data (Carbit PXC)"))
        root.addView(body(if (info == null) "No head-unit payload saved yet. Connect the USB accessory and keep the session active, then reopen this page." else buildString {
            appendLine("Received: ${DateFormat.getDateTimeInstance().format(Date(received))}")
            val keys = info.keys().asSequence().toList().sorted()
            keys.forEach { key -> appendLine("$key: ${format(info.opt(key))}") }
        }))

        root.addView(heading("Phone running X3Pro (not the head unit)"))
        val dm = resources.displayMetrics
        val mem = ActivityManagerMemory.read(this)
        root.addView(body(buildString {
            appendLine("Manufacturer: ${Build.MANUFACTURER}")
            appendLine("Brand: ${Build.BRAND}")
            appendLine("Model: ${Build.MODEL}")
            appendLine("Device: ${Build.DEVICE}")
            appendLine("Product: ${Build.PRODUCT}")
            appendLine("Board: ${Build.BOARD}")
            appendLine("Hardware: ${Build.HARDWARE}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Build ID: ${Build.ID}")
            appendLine("Display: ${dm.widthPixels} × ${dm.heightPixels} px")
            appendLine("Density: ${dm.densityDpi} dpi")
            appendLine("RAM total: ${mem.first}")
            append("RAM available: ${mem.second}")
        }))
        root.addView(heading("Access limitations"))
        root.addView(body("CPU/RAM/Android build properties of the head unit are not exposed by the PXC client-info payload seen so far. ADB shell access, a documented Carbit command, or vendor permission would be required. Missing fields are not guessed. USB speed values are shown raw until their units are confirmed."))
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        setContentView(scroll)
    }

    private fun format(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "(null)"
        is JSONObject -> value.toString(2)
        else -> value.toString()
    }

    private fun dp(v: Int) = app.x3pro.ui.dp(this, v)

    private object ActivityManagerMemory {
        fun read(activity: Activity): Pair<String, String> {
            val manager = activity.getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo()
            manager.getMemoryInfo(mi)
            return Pair(bytes(mi.totalMem), bytes(mi.availMem))
        }
        private fun bytes(value: Long): String = "%.2f GB".format(value / (1024.0 * 1024.0 * 1024.0))
    }
}
