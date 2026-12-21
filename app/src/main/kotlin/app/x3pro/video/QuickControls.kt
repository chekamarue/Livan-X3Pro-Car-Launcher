package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.accessibilityservice.AccessibilityService
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.preference.PreferenceManager
import app.x3pro.R
import app.x3pro.ui.theme.ThemeColors

/**
 * Phase 2.2 of docs/FEATURE_ROADMAP.md: a small floating strip of car
 * quick controls (Back, Home, assistant, volume) that rides along the end
 * edge of every car screen, with a handle that collapses it away. The
 * permanent [CarNavBar] below the content stays as-is; this is a convenience
 * overlay for screens where those live far from the driver's hand.
 *
 * Purely local UI: no transport code, no new permissions -- volume rides the
 * system AudioManager, assistant rides an AssistManager intent.
 */
object QuickControls {

    /** Pref key: false removes the strip (and handle) entirely. */
    const val PREF_KEY = "car_quick_strip"

    fun enabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_KEY, true)

    /** True when the strip starts collapsed (handle only). */
    private fun collapsedPref(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_KEY + "_collapsed", false)

    private fun setCollapsedPref(context: Context, collapsed: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean(PREF_KEY + "_collapsed", collapsed).apply()

    /**
     * Wraps [content] with the strip overlaid at the screen's end edge (the
     * right edge in LTR, mirrored with the content otherwise). The strip is
     * the last child, so it draws above content but still receives touches.
     */
    fun mount(ui: Context, content: View): View {
        if (!enabled(ui)) return content
        val colors = ThemeColors.forTheme(
            ui, app.x3pro.ui.theme.AppTheme.current(ui),
        )
        val strip = QuickStrip(ui, colors)
        val handle = EdgeHandle(ui, colors)
        return FrameLayout(ui).apply {
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(handle, FrameLayout.LayoutParams(dp(ui, 14), dp(ui, 64)).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                marginEnd = dp(ui, 6)
            })
            addView(strip, FrameLayout.LayoutParams(dp(ui, 64), dp(ui, 250)).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                marginEnd = dp(ui, 10)
            })
            fun applyCollapsed(collapsed: Boolean) {
                strip.visibility = if (collapsed) View.GONE else View.VISIBLE
                handle.visibility = if (collapsed) View.VISIBLE else View.GONE
            }
            var collapsed = collapsedPref(ui)
            applyCollapsed(collapsed)
            handle.setOnClickListener { collapsed = false; setCollapsedPref(ui, false); applyCollapsed(false) }
            strip.setCollapseListener { collapsed = true; setCollapsedPref(ui, true); applyCollapsed(true) }
        }
    }

    /** Shared with [QuickStrip] below, so internal rather than private. */
    internal fun dp(context: Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}

/**
 * The strip: a vertical pill of quick keys -- collapse handle, Back, Home,
 * assistant (mic), volume down, volume up. Custom-drawn glyphs in the same
 * stroke style as [NavKey], tinted from the current [ThemeColors] palette.
 */
@SuppressLint("ViewConstructor")
class QuickStrip(context: Context, colors: ThemeColors) : LinearLayout(context) {

    private var onCollapse: (() -> Unit)? = null

    fun setCollapseListener(l: () -> Unit) {
        onCollapse = l
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = GradientDrawable().apply {
            cornerRadius = QuickControls.dp(context, 32).toFloat()
            // Solid card colour with the theme's edge: legible over any screen.
            setColor(colors.card)
            setStroke(QuickControls.dp(context, 1), colors.cardEdge)
            alpha = 235
        }
        val key = QuickControls.dp(context, 44)
        val gap = QuickControls.dp(context, 4)
        addView(HandleKey(context, colors), LayoutParams(key, key).apply {
            topMargin = gap
            setOnClickListener { onCollapse?.invoke() }
        })
        addView(Key(context, KeyKind.BACK, colors, R.string.car_qs_back) { performGlobalBack() },
            LayoutParams(key, key).apply { topMargin = gap })
        addView(Key(context, KeyKind.HOME, colors, R.string.car_qs_home) {
            goHome()
        })
        addView(Key(context, KeyKind.MIC, colors, R.string.car_qs_mic) { startAssistant(context) },
            LayoutParams(key, key).apply { topMargin = gap })
        addView(Key(context, KeyKind.VOL_DOWN, colors, R.string.car_qs_vol_down) { adjustVolume(context, false) },
            LayoutParams(key, key).apply { topMargin = gap })
        addView(Key(context, KeyKind.VOL_UP, colors, R.string.car_qs_vol_up) { adjustVolume(context, true) },
            LayoutParams(key, key).apply { topMargin = gap; bottomMargin = gap })
        // A collapsed-by-default session gets the handle instead (see QuickControls.mount).
    }

    /** Back: global Back via the accessibility service (same one the mirror touch path uses). */
    private fun performGlobalBack() {
        val a11y = app.x3pro.accessibility.HeadUnitServerAccessibilityService.instance
        if (a11y != null) {
            a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return
        }
        Log.w(TAG, "back key: accessibility service off; ignored")
    }

    /** Home: global Home via the accessibility service. */
    private fun goHome() {
        val a11y = app.x3pro.accessibility.HeadUnitServerAccessibilityService.instance
        if (a11y != null) {
            a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            return
        }
        Log.w(TAG, "home key: accessibility service off; ignored")
    }

    /**
     * Assistant: launch the system voice-assistant button intent. The
     * AssistManager class constant is not on the compile SDK, so the action
     * string is spelled out (same value, framework-documented).
     */
    private fun startAssistant(context: Context) {
        val intent = Intent("android.intent.action.ASSISTANT").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Log.w(TAG, "assistant launch failed", it)
        }
    }

    private fun adjustVolume(context: Context, up: Boolean) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI)
    }

    private companion object {
        const val TAG = "QuickStrip"
    }
}

/** The small edge tab shown while the strip is collapsed. */
@SuppressLint("ViewConstructor")
private class EdgeHandle(context: Context, colors: ThemeColors) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 2).toFloat()
        strokeJoin = Paint.Join.ROUND
        color = colors.text
    }

    init {
        isClickable = true
        contentDescription = context.getString(R.string.car_qs_expand)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                cornerRadius = dp(context, 7).toFloat()
                setColor(colors.cardHi)
                setStroke(dp(context, 1), colors.cardEdge)
            })
            addState(intArrayOf(), GradientDrawable().apply {
                cornerRadius = dp(context, 7).toFloat()
                setColor(colors.card)
                setStroke(dp(context, 1), colors.cardEdge)
            })
        }
    }

    /** A "‹"-like chevron pointing away from the edge (pull-out affordance). */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val s = dp(context, 5).toFloat()
        val path = Path()
        path.moveTo(cx + s * 0.6f, cy - s)
        path.lineTo(cx - s * 0.6f, cy)
        path.lineTo(cx + s * 0.6f, cy + s)
        canvas.drawPath(path, paint)
    }

    private fun dp(context: Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}

/** One quick key: rounded pressable background + custom-drawn glyph. */
@SuppressLint("ViewConstructor")
private class Key(
    context: Context,
    private val kind: KeyKind,
    colors: ThemeColors,
    labelRes: Int,
    private val onTap: () -> Unit,
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 2).toFloat()
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = colors.text
    }
    private val path = Path()

    init {
        isClickable = true
        contentDescription = context.getString(labelRes)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                cornerRadius = dp(context, 22).toFloat()
                setColor(colors.cardPressed)
            })
            addState(intArrayOf(), GradientDrawable().apply { setColor(Color.TRANSPARENT) })
        }
        setOnClickListener { onTap() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val s = minOf(width, height) * 0.28f
        when (kind) {
            KeyKind.BACK -> {
                path.reset()
                path.moveTo(cx + s * 0.45f, cy)
                path.lineTo(cx - s * 0.40f, cy - s * 0.50f)
                path.lineTo(cx - s * 0.40f, cy + s * 0.50f)
                path.close()
                canvas.drawPath(path, paint)
            }
            KeyKind.HOME -> canvas.drawCircle(cx, cy, s * 0.55f, paint)
            KeyKind.MIC -> {
                // Capsule + stand, the classic mic glyph.
                val w = s * 0.34f
                val h = s * 0.55f
                path.reset()
                path.addRoundRect(cx - w, cy - h * 1.25f, cx + w, cy + h * 0.15f, w, w, Path.Direction.CW)
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(cx - s * 0.62f, cy - s * 0.05f)
                path.quadTo(cx, cy + s * 0.95f, cx + s * 0.62f, cy - s * 0.05f)
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(cx, cy + s * 0.78f)
                path.lineTo(cx, cy + s * 1.05f)
                canvas.drawPath(path, paint)
            }
            KeyKind.VOL_DOWN, KeyKind.VOL_UP -> {
                // Speaker triangle + one (or two) sound arcs.
                val w = s * 0.40f
                path.reset()
                path.moveTo(cx - w, cy - w * 0.5f)
                path.lineTo(cx - w * 0.2f, cy - w * 0.5f)
                path.lineTo(cx + w * 0.35f, cy - w)
                path.lineTo(cx + w * 0.35f, cy + w)
                path.lineTo(cx - w * 0.2f, cy + w * 0.5f)
                path.lineTo(cx - w, cy + w * 0.5f)
                path.close()
                canvas.drawPath(path, paint)
                val arcs = if (kind == KeyKind.VOL_UP) 2 else 1
                for (i in 1..arcs) {
                    path.reset()
                    val r = w * (0.55f + i * 0.42f)
                    path.addArc(cx - r, cy - r, cx + r, cy + r, -50f, 100f)
                    canvas.drawPath(path, paint)
                }
            }
        }
    }

    private fun dp(context: Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}

/** Which glyph/key a [Key] draws. */
private enum class KeyKind { BACK, HOME, MIC, VOL_DOWN, VOL_UP }

/** The small collapse handle at the top of the strip: a "›" chevron. */
@SuppressLint("ViewConstructor")
private class HandleKey(context: Context, colors: ThemeColors) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(context, 2).toFloat()
        strokeJoin = Paint.Join.ROUND
        color = colors.textLo
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val s = dp(context, 5).toFloat()
        val path = Path()
        // Down chevron: "tuck the strip away".
        path.moveTo(cx - s, cy - s * 0.5f)
        path.lineTo(cx, cy + s * 0.5f)
        path.lineTo(cx + s, cy - s * 0.5f)
        canvas.drawPath(path, paint)
    }

    private fun dp(context: Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}