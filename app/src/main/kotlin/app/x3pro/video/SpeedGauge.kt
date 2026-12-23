package app.x3pro.video

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.x3pro.R

/**
 * A circular speed gauge for the car home screen: a 270° arc that fills with
 * the current GPS speed, the number big in the middle, "km/h" under it.
 *
 * It owns its own GPS listener (registered while the view is attached, removed
 * when it detaches) so the home screen stays self-contained -- CarFeatures
 * already reads the same Location for the car's GPS passthrough; this is a
 * second lightweight read purely for the display.
 */
@SuppressLint("ViewConstructor")
class SpeedGauge(
    context: Context,
    private val onKmh: (Float) -> Unit = {},
    surfaceColor: Int? = null,
) : View(context) {

    init {
        isClickable = false
        isFocusable = false
    }

    private val maxKmh = 180f
    private var kmh = 0f

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#22272A")
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#5ED3A8")
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = surfaceColor ?: Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9AA0A4")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val oval = RectF()

    private val lm = context.getSystemService(LocationManager::class.java)
    private val listener = LocationListener { loc -> onLocation(loc) }
    private var hasFix = false

    private fun onLocation(loc: Location) {
        hasFix = true
        // Location.speed is m/s; treat tiny values as stationary noise.
        val v = if (loc.hasSpeed()) loc.speed * 3.6f else 0f
        kmh = if (v < 1.5f) 0f else v
        onKmh(kmh)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!hasPermission()) return
        try {
            lm.getProviders(true).forEach { p ->
                lm.getLastKnownLocation(p)?.let { onLocation(it) }
                lm.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
            }
        } catch (_: SecurityException) {
        }
    }

    override fun onDetachedFromWindow() {
        runCatching { lm.removeUpdates(listener) }
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val pad = dp(14f)
        val stroke = dp(12f)
        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        oval.set(pad, pad, width - pad, height - pad)

        // 270° arc, open at the bottom (start 135°, sweep 270°).
        canvas.drawArc(oval, 135f, 270f, false, trackPaint)
        val frac = (kmh / maxKmh).coerceIn(0f, 1f)
        if (frac > 0f) canvas.drawArc(oval, 135f, 270f * frac, false, arcPaint)

        val cx = width / 2f
        numberPaint.textSize = height * 0.34f
        unitPaint.textSize = height * 0.10f
        val label = if (hasPermission()) (if (hasFix) kmh.toInt().toString() else "--") else "--"
        val baseline = height / 2f + numberPaint.textSize * 0.34f
        canvas.drawText(label, cx, baseline, numberPaint)
        canvas.drawText("km/h", cx, baseline + unitPaint.textSize * 1.6f, unitPaint)
    }

    private fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

/** True when the current speed warrants the warning banner (see [SpeedLimitWarning]). */
internal fun overLimit(kmh: Float, limit: Int): Boolean = limit > 0 && kmh > limit

/**
 * A small banner over the car home screen: shows the speed-limit the owner
 * picked in Settings ("Speed limit" > 0) and turns into an over-limit
 * warning once the GPS speed exceeds it. Without a limit set it stays hidden.
 */
@SuppressLint("ViewConstructor")
class SpeedLimitWarning(context: Context, private val surfaceColor: Int = Color.parseColor("#16191B")) : LinearLayout(context) {

    private val pill = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        includeFontPadding = false
        setPadding(dp(14), dp(5), dp(14), dp(5))
    }
    private var kmh = 0f

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        visibility = View.GONE
        addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** Feeds the live GPS speed from [SpeedGauge]'s callback. */
    fun onKmh(kmh: Float) {
        this.kmh = kmh
        refresh()
    }

    fun setLimit(limit: Int) {
        refresh(limit = limit)
    }

    private fun refresh(limit: Int = limitPref()) {
        if (limit <= 0) { visibility = View.GONE; return }
        visibility = View.VISIBLE
        val over = overLimit(kmh, limit)
        pill.text = if (over) context.getString(R.string.car_speed_over, limit, kmh.toInt())
        else context.getString(R.string.car_speed_limit, limit)
        pill.background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(if (over) Color.parseColor("#D9534F") else surfaceColor)
        }
    }

    /** 0 when unset -- "Speed limit" key in the default preferences, written by SettingsActivity. */
    private fun limitPref(): Int =
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getInt("speed_limit_kmh", 0)

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
