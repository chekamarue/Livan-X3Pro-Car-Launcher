package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.i18n.AppLanguage
import java.io.File

/**
 * The screen the car shows when nothing is being mirrored: the master card
 * (trip/battery, clock/date, weather), the Sunnah du'a card and the tile
 * menu. Rendered on our own private virtual display, so it needs no
 * screen-capture permission and Samsung DeX never sees it.
 */
class CarHomePresentation(
    context: Context,
    display: Display,
    private val tiles: List<Tile>,
    /** The nav bar's Home: rebuilds this screen (also recovers it if ever stuck). */
    onHome: () -> Unit = {},
) : CarScreenPresentation(context, display, onHome) {

    data class Tile(
        val label: String,
        val iconRes: Int,
        /** Optional state pill (v1.4.1): "Running", "Signed in", etc. */
        val badge: String? = null,
        /**
         * Custom icon, otherwise null for the built-in tinted vector icons.
         * MUST stay before onTap: Kotlin binds a trailing lambda to the LAST
         * parameter, so Tile("label", iconRes) { ... } only compiles while
         * onTap is last. CI runs 51782165184/51783366546 broke on this twice.
         */
        val icon: android.graphics.drawable.Drawable? = null,
        val onTap: () -> Unit,
    )

    private lateinit var statusView: TextView

    /** Already home: Back has nowhere to go. */
    override fun onNavBack(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Car windows get the system language otherwise -- see AppLanguage.uiContext.
        val context = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        val colors = app.x3pro.ui.theme.ThemeColors.forTheme(
            context, app.x3pro.ui.theme.AppTheme.current(context),
        )
        val frame = FrameLayout(context).apply { setBackgroundColor(colors.bg) }
        val built = buildHomeContent(context, tiles)
        statusView = built.statusView
        frame.addView(built.root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addFrameTicker(frame, colors.bg)
        setContentView(app.x3pro.i18n.AppLanguage.directed(frame, context))
    }

    fun setStatus(text: String) {
        if (::statusView.isInitialized) statusView.text = text
    }


    companion object {
        /** Image the owner picked on the phone (Settings tab in the app). */
        fun backgroundFile(context: Context) = File(context.applicationContext.filesDir, "car_background.jpg")

        // The home screen only reads backgroundFile() when it's (re)built, so
        // picking/resetting a photo in Settings mid-session never reached the
        // car until the next connect or Home rebuild. CarDisplay listens here
        // and rebuilds the home screen right away.
        private val backgroundListeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
        fun addBackgroundListener(l: () -> Unit) { backgroundListeners.add(l) }
        fun removeBackgroundListener(l: () -> Unit) { backgroundListeners.remove(l) }
        /** Call after backgroundFile() was written or deleted. Any thread. */
        fun notifyBackgroundChanged() = backgroundListeners.forEach { it() }

        // Same mechanism for tile content changes (badges, theme, weather):
        // CarDisplay rebuilds the home when it changes.
        private val tileListeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
        fun addTileListener(l: () -> Unit) { tileListeners.add(l) }
        fun removeTileListener(l: () -> Unit) { tileListeners.remove(l) }
        /** Call after home tile content changed. Any thread. */
        fun notifyTilesChanged() = tileListeners.forEach { it() }
    }
}

/**
 * Some hardware encoders emit nothing for an unchanged screen; the car pulls
 * frames continuously and gives up if they stop. A 1px view in the top-left
 * corner that flickers between [base] and a near-identical colour keeps
 * frames flowing.
 */
fun addFrameTicker(parent: FrameLayout, base: Int) {
    val ticker = View(parent.context)
    parent.addView(ticker, FrameLayout.LayoutParams(1, 1))
    val alt = (base and 0xFFFFFF00.toInt()) or (((base and 0xFF) + 1).coerceAtMost(0xFF))
    val animator = android.animation.ValueAnimator.ofInt(0, 1)
    animator.duration = 1000L / 30
    animator.repeatCount = android.animation.ValueAnimator.INFINITE
    animator.addUpdateListener { ticker.setBackgroundColor(if (it.animatedValue == 0) base else alt) }
    // Detached views keep ticking forever (the AnimationHandler doesn't care
    // about attachment), so every dismissed screen's rebuild leaked one 30 fps
    // animator pinning the whole view tree. Stop on detach, resume on re-attach.
    parent.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { if (!animator.isRunning) animator.start() }
        override fun onViewDetachedFromWindow(v: View) { animator.cancel() }
    })
    if (parent.isAttachedToWindow) animator.start()
}

/** What [buildHomeContent] returns: the full view plus its live-updatable pieces. */
data class CarHomeContent(
    val root: android.view.View,
    val statusView: TextView,
)

// Car home palette: resolved from the theme settings (see AppTheme) so the
// car screen follows day/dusk/night/high-contrast like the phone UI. The
// default palette is near-black background, dark cards with a hairline edge,
// one mint accent, and a green->blue gradient reserved for highlights.
private fun homeColors(context: Context) =
    app.x3pro.ui.theme.ThemeColors.forTheme(context, app.x3pro.ui.theme.AppTheme.current(context))

/** Linear blend between two ARGB colors, t=0 -> a, t=1 -> b. */
private fun mix(a: Int, b: Int, t: Float): Int {
    val ar = Color.red(a); val ag = Color.green(a); val ab = Color.blue(a)
    val br = Color.red(b); val bg = Color.green(b); val bb = Color.blue(b)
    return Color.rgb(
        (ar + (br - ar) * t).toInt(),
        (ag + (bg - ag) * t).toInt(),
        (ab + (bb - ab) * t).toInt(),
    )
}

internal fun backgroundDimAlpha(isCustom: Boolean, overlayPercent: Int): Int =
    if (isCustom) 64 else overlayPercent.coerceIn(0, 85) * 255 / 100

/**
 * Builds the car home screen's content as a plain [android.view.View] tree:
 * the master glass card (trip + battery, clock, today's weather, 3-day
 * forecast), the du'a card bottom-right, and the transparent tile menu along
 * the bottom -- a direct port of the approved design in
 * livan_x3pro_dashboard_mockup.html. Decoupled from [Presentation] so the
 * exact same screen is shown both on the car ([CarHomePresentation]) and in
 * the on-phone preview ([app.x3pro.aa.AaPreviewActivity]).
 */

/** Shared daemon for off-main wallpaper decodes; one per process. */
private val bgDecoder = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
    Thread(r, "home-bg-decode").apply { isDaemon = true }
}

fun buildHomeContent(
    context: Context,
    tiles: List<CarHomePresentation.Tile>,
    designHeightDp: Int = HOME_DESIGN_HEIGHT_DP,
): CarHomeContent {
    val colors = homeColors(context)
    fun dp(v: Int) = app.x3pro.ui.dp(context, v)
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val match = ViewGroup.LayoutParams.MATCH_PARENT

    fun label(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = if (bold) AppFonts.bold(context) else AppFonts.regular(context)
        includeFontPadding = false
    }
    // Master card: high-end glassmorphism look with a semi-transparent
    // surface and a subtle hairline edge, matching the HTML mockup. The fill
    // comes from the selected palette (not a hardcoded dark glass) so the DAY
    // theme stays legible; the edge uses the palette outline.
    fun glass(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(40).toFloat()
        // Fully opaque: the Duaa card reads correctly because it uses the same
        // palette without the old translucent blend over a photo. A 70% card
        // over a bright image made the clock/weather block vanish.
        setColor(color)
        setStroke(dp(1), colors.outline)
    }
    val masterCardBg = glass(colors.card)

    val frame = FrameLayout(context).apply { setBackgroundColor(colors.bg) }
    // Custom photo wins; dynamic Pixabay collection is the fallback (v1.3.3).
    val bgFile = app.x3pro.video.DynamicWallpaper.activeBackgroundFile(context)
    bgFile?.takeIf { it.exists() }?.let { file ->
        // Decode off the main thread: a ~4 MB ARGB decode on every rebuild
        // (wallpaper rotation rebuilds every 60 s) used to jank the UI thread.
        val alpha = backgroundDimAlpha(
            isCustom = file == app.x3pro.video.CarHomePresentation.backgroundFile(context),
            overlayPercent = app.x3pro.video.DynamicWallpaper.overlayPercent(context),
        )
        val iv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (alpha > 0) setColorFilter(Color.argb(alpha, 0, 0, 0)) // keep text readable on bright photos
        }
        bgDecoder.execute {
            // inSampleSize 2: the stored file is at most 2560px wide (see
            // SettingsActivity), the car panel is at most 1920.
            val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 })
            if (bmp == null) {
                Log.w("CarHomePresentation", "Ignoring unreadable car background: ${file.path}")
            } else {
                // The frame can outlive this build; only set if still attached.
                Handler(Looper.getMainLooper()).post {
                    if (frame.isAttachedToWindow || frame.parent != null) {
                        iv.setImageDrawable(BitmapDrawable(context.resources, bmp))
                    }
                }
            }
        }
        frame.addView(iv, FrameLayout.LayoutParams(match, match))
    }

    // Overlay layout, as in the approved mockup: one full-bleed FrameLayout;
    // the master card pins top-left, the du'a card bottom-right, the menu
    // along the bottom (drawn last so it stays above the cards).
    val root = FrameLayout(context)

    // ===== THE MASTER VERTICAL CARD (fixed order & width) =====
    val masterCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = masterCardBg
        setPadding(dp(24), dp(24), dp(24), dp(24))
        elevation = dp(10).toFloat() // mockup: box-shadow 0 20px 40px rgba(0,0,0,.4)
    }
    // marginStart/end are absolute-ish; startMargin/endMargin (API 31+) don't
    // exist, but resolveLayoutDirection maps START/END onto them per the
    // root's RTL/LTR direction set via directed().
    root.addView(masterCard, FrameLayout.LayoutParams(dp(286), wrap).apply {
        marginStart = dp(78) // 4.1% of 1920; start/end so it mirrors in RTL
        topMargin = dp(32) // 6% of the 540dp design height
    })

    // Row 1: Trip + Battery, with hairline bottom border.
    // Mix the palette outline toward the text color so the hairlines stay
    // readable on every palette: DAY's light outline was invisible on white.
    val cardDivider = mix(colors.outline, colors.text, 0.35f)
    val utilityDivider = View(context).apply { setBackgroundColor(cardDivider) }
    val utilityRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(14), 0, dp(14))
    }
    val tripView = label(13f, colors.text).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    val batteryPct = label(14f, colors.accent, bold = true).apply { maxLines = 1 }
    val batteryIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_battery)
        setColorFilter(colors.accent)
    }
    val batteryCharging = ImageView(context).apply {
        setImageResource(R.drawable.ic_battery_charging)
        setColorFilter(colors.accent)
        visibility = View.GONE
    }
    // Small mint car glyph (mockup: 18px stroke icon, not the chunky drawable).
    val carIcon = object : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.accent
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val s = minOf(w, h) / 24f
            fun px(x: Float) = (x - 12f) * s + w / 2f
            fun py(y: Float) = (y - 12f) * s + h / 2f
            val body = android.graphics.RectF(px(4f), py(9f), px(20f), py(14f))
            canvas.drawRoundRect(body, 2f * s, 2f * s, paint)
            val cabin = Path().apply {
                moveTo(px(6f), py(9f)); lineTo(px(8f), py(6f))
                lineTo(px(16f), py(6f)); lineTo(px(18f), py(9f))
            }
            canvas.drawPath(cabin, paint)
            canvas.drawLine(px(5f), py(17f), px(19f), py(17f), paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(px(8f), py(18f), 2f * s, paint)
            canvas.drawCircle(px(16f), py(18f), 2f * s, paint)
            paint.style = Paint.Style.STROKE
        }
    }
    utilityRow.addView(carIcon, LinearLayout.LayoutParams(dp(18), dp(18)))
    utilityRow.addView(tripView, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(8) })
    utilityRow.addView(batteryIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(8) })
    utilityRow.addView(batteryPct, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(4) })
    utilityRow.addView(batteryCharging, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginStart = dp(4) })
    masterCard.addView(utilityRow, LinearLayout.LayoutParams(match, wrap))
    masterCard.addView(utilityDivider, LinearLayout.LayoutParams(match, dp(2)))

    // Row 2: Clock & Date
    val clockBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(10), 0, dp(10))
    }
    val clock = TextClock(context).apply {
        format12Hour = "HH:mm"
        format24Hour = "HH:mm"
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 48f)
        typeface = AppFonts.black(context)
        fontFeatureSettings = "tnum"
        includeFontPadding = false
    }
    val date = TextClock(context).apply {
        format12Hour = context.getString(R.string.car_date_pattern)
        format24Hour = context.getString(R.string.car_date_pattern)
        setTextColor(colors.textLo)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = AppFonts.regular(context)
        includeFontPadding = false
    }
    clockBlock.addView(clock, LinearLayout.LayoutParams(wrap, wrap))
    clockBlock.addView(date, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(4) })
    masterCard.addView(clockBlock, LinearLayout.LayoutParams(match, wrap))

    // Row 3: Today's weather, hairlines top and bottom.
    val weatherDividerTop = View(context).apply { setBackgroundColor(cardDivider) }
    val weatherToday = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))
    }
    val weatherIcon = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    val weatherTemp = label(22f, colors.text, bold = true).apply { maxLines = 1 }
    val weatherCond = label(12f, colors.textLo).apply { maxLines = 1 }
    weatherToday.addView(weatherIcon, LinearLayout.LayoutParams(dp(32), dp(32)))
    weatherToday.addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(weatherTemp, LinearLayout.LayoutParams(wrap, wrap))
        addView(weatherCond, LinearLayout.LayoutParams(wrap, wrap))
    }, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(12) })
    val weatherDividerBottom = View(context).apply { setBackgroundColor(cardDivider) }
    masterCard.addView(weatherDividerTop, LinearLayout.LayoutParams(match, dp(2)))
    masterCard.addView(weatherToday, LinearLayout.LayoutParams(match, wrap))
    masterCard.addView(weatherDividerBottom, LinearLayout.LayoutParams(match, dp(2)))

    // Row 4: 3-day forecast
    val forecastList = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, 0)
    }
    masterCard.addView(forecastList, LinearLayout.LayoutParams(match, wrap))

    val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
    val showDuaCard = prefs.getBoolean("car_widget_middle", true)

    // ===== AUTHENTIC DUA CARD (bottom-right, fit-content, max 70% wide) =====
    // This toggle existed before the home cleanup and users relied on it.
    // Default true restores the old behavior for existing installs.
    val duaStrip = FrameLayout(context)
    root.addView(duaStrip, FrameLayout.LayoutParams(match, dp(140)).apply {
        gravity = Gravity.BOTTOM
        bottomMargin = dp(119) // 22% of the 540dp design height
    })
    val duaCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.END
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        // Pressed state so the tap-to-next-du'a affordance is visible.
        background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), glass(colors.cardHi))
            addState(intArrayOf(), masterCardBg)
        }
        setPadding(dp(20), dp(12), dp(20), dp(12))
        elevation = dp(10).toFloat()
        isClickable = true
        isFocusable = true
        visibility = if (showDuaCard) View.VISIBLE else View.GONE
    }
    duaStrip.visibility = if (showDuaCard) View.VISIBLE else View.GONE
    duaStrip.addView(duaCard, FrameLayout.LayoutParams(wrap, wrap).apply {
        gravity = Gravity.BOTTOM or Gravity.END
        marginEnd = dp(78) // 4.1% of 1920; start/end so it mirrors in RTL
    })
    val duaAr = TextView(context).apply {
        textDirection = View.TEXT_DIRECTION_RTL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        // Absolute RIGHT, not END: the car screen can be an LTR window, where
        // END would left-align the Arabic text (seen on v1.8.1 testing).
        gravity = Gravity.RIGHT
        setPaddingRelative(0, 0, dp(2), 0) // 2px right padding
        typeface = AppFonts.regular(context)
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        includeFontPadding = false
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
    }
    val duaEn = label(13f, colors.textLo).apply {
        gravity = Gravity.RIGHT
        setPaddingRelative(0, 0, dp(2), 0)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    duaCard.addView(duaAr, LinearLayout.LayoutParams(wrap, wrap))
    duaCard.addView(duaEn, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(10) })

    // ===== DASHBOARD CARD (bottom-right, above the du'a card) =====
    // Speed/compass come from the same GPS fix the map uses; the prayer row
    // needs a location, so each row hides itself when its data is missing.
    val dashEnabled = app.x3pro.settings.AppSettings.dashboardWidgetsEnabled(context)
    val dashCard = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = masterCardBg
        setPadding(dp(20), dp(10), dp(20), dp(10))
        elevation = dp(10).toFloat()
        visibility = if (dashEnabled) View.VISIBLE else View.GONE
    }
    root.addView(dashCard, FrameLayout.LayoutParams(wrap, wrap).apply {
        gravity = Gravity.BOTTOM or Gravity.END
        // Sits one dua card + a gap above the bottom edge.
        bottomMargin = dp(119 + 140)
        marginEnd = dp(78)
    })
    fun dashColumn(value: TextView, caption: TextView) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(10), 0, dp(10), 0)
        addView(value, LinearLayout.LayoutParams(wrap, wrap))
        addView(caption, LinearLayout.LayoutParams(wrap, wrap))
    }
    fun dashValue() = label(26f, colors.text, bold = true).apply { gravity = Gravity.CENTER_HORIZONTAL }
    fun dashCaption() = label(10f, colors.textLo).apply { gravity = Gravity.CENTER_HORIZONTAL }
    val speedCol = dashColumn(
        dashValue().apply { text = "--" },
        dashCaption().apply { text = context.getString(R.string.car_dash_speed) },
    )
    val compassArrow = TextView(context).apply {
        text = "▲"
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        gravity = Gravity.CENTER_HORIZONTAL
    }
    val compassCol = dashColumn(
        compassArrow,
        dashCaption().apply { text = context.getString(R.string.car_dash_compass) },
    )
    val prayerValue = dashValue().apply { text = "--" }
    val prayerCol = dashColumn(
        prayerValue,
        dashCaption().apply { text = context.getString(R.string.car_dash_prayer) },
    )
    fun dashSeparator() = View(context).apply {
        setBackgroundColor(cardDivider)
    }
    fun separator() = dashSeparator().apply {
        layoutParams = LinearLayout.LayoutParams(dp(2), dp(34)).apply { marginStart = dp(4); marginEnd = dp(4) }
    }
    val sep1 = separator()
    val sep2 = separator()
    dashCard.addView(speedCol)
    dashCard.addView(sep1)
    dashCard.addView(compassCol)
    dashCard.addView(sep2)
    dashCard.addView(prayerCol)

    // Live refresh: speed/heading every tick, next prayer looked up once a minute.
    var lastPrayerLookupAt = 0L
    var prayerLabel = ""
    fun refreshDashboard() {
        if (!dashEnabled) return
        val showSpeed = app.x3pro.settings.AppSettings.dashboardSpeedEnabled(context)
        val showCompass = app.x3pro.settings.AppSettings.dashboardCompassEnabled(context)
        val showPrayer = app.x3pro.settings.AppSettings.dashboardPrayerEnabled(context)
        val fix = runCatching { app.x3pro.video.LocationProvider.lastLocation(context) }.getOrNull()
        val fresh = fix != null && System.currentTimeMillis() - fix.time < 60_000L
        speedCol.visibility = if (showSpeed && fresh) View.VISIBLE else View.GONE
        compassCol.visibility = if (showCompass && fresh) View.VISIBLE else View.GONE
        if (fresh && fix != null && showSpeed) {
            val kmh = (fix.speed * 3.6f).toInt().coerceAtLeast(0)
            speedCol.getChildAt(0).let { (it as TextView).text = "$kmh" }
        }
        if (fresh && fix != null && showCompass) {
            compassArrow.rotation = fix.bearing
        }

        val now = System.currentTimeMillis()
        if (showPrayer && fresh && fix != null && now - lastPrayerLookupAt > 60_000L) {
            lastPrayerLookupAt = now
            prayerLabel = runCatching {
                val times = app.x3pro.quran.PrayerCalc.forDay(
                    fix.latitude,
                    fix.longitude,
                    app.x3pro.quran.PrayerMethod.current(context),
                )
                val next = times.next(now)
                if (next == null) "" else {
                    val name = context.getString(app.x3pro.quran.prayerNameRes(next.name))
                    val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(next.atMillis))
                    "$name $clock"
                }
            }.getOrDefault("")
        }
        prayerCol.visibility = if (showPrayer && prayerLabel.isNotEmpty()) View.VISIBLE else View.GONE
        // Dividers follow their left neighbour so no orphaned line is left behind.
        sep1.visibility = speedCol.visibility
        sep2.visibility = prayerCol.visibility
        val anyVisible = speedCol.visibility == View.VISIBLE ||
            compassCol.visibility == View.VISIBLE || prayerCol.visibility == View.VISIBLE
        dashCard.visibility = if (anyVisible) View.VISIBLE else View.GONE
        prayerValue.text = prayerLabel.ifEmpty { "--" }
    }

    // ===== compact floating media capsule =====
    // Shows the one active background source. Podcast playback takes priority;
    // starting either source stops the other, so controls never target both.
    val mediaBar = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(10), dp(6), dp(10), dp(4))
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(Color.argb(235, 17, 22, 29))
            setStroke(dp(1), Color.argb(160, 53, 69, 84))
        }
        elevation = dp(4).toFloat()
        visibility = View.GONE
    }
    val mediaRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val mediaSourceIcon = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(17).toFloat()
            setColor(Color.argb(235, 26, 34, 45))
            setStroke(dp(1), Color.argb(160, 46, 58, 75))
        }
        setImageResource(R.drawable.ic_tile_youtube_music)
        isClickable = true
        isFocusable = true
    }
    fun openActiveMedia() {
        val label = if (PodcastPlayerHolder.isActive) context.getString(R.string.car_tile_podcast) else "YouTube Music"
        tiles.firstOrNull { it.label == label }?.onTap?.invoke()
    }
    // Keep the YouTube Music WebView attached to a hidden host view on the home
    // screen so Chromium keeps its audio pipeline running after the user leaves
    // the full YouTube Music screen. Without this the WebView detaches from the
    // window and its audio stops even though the holder still has the session.
    val ytMusicHiddenHost = FrameLayout(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = false
        isFocusable = false
        isSaveEnabled = false
    }
    mediaSourceIcon.setOnClickListener { openActiveMedia() }
    val mediaTextCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true
        setOnClickListener { openActiveMedia() }
    }
    val mediaTitleTv = label(13f, colors.text, bold = true).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    val mediaSubTv = label(10.5f, colors.textLo).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    mediaTextCol.addView(mediaTitleTv, LinearLayout.LayoutParams(match, wrap))
    mediaTextCol.addView(mediaSubTv, LinearLayout.LayoutParams(match, wrap))

    fun mediaBtn(sym: String, sizeDp: Int, primary: Boolean = false, onTap: () -> Unit) = TextView(context).apply {
        text = sym
        setTextColor(if (primary) colors.bg else colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = AppFonts.bold(context)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = dp(sizeDp / 2).toFloat()
            setColor(if (primary) colors.accent else Color.argb(235, 28, 36, 48))
            setStroke(dp(1), if (primary) colors.accent else Color.argb(160, 43, 54, 70))
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
    }
    val mediaPrevBtn = mediaBtn("‹", 34) {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.seekBy(-30_000) else YouTubeMusicHolder.prevTrack()
    }
    lateinit var mediaPlayPauseBtn: TextView
    mediaPlayPauseBtn = mediaBtn("⏸", 36, primary = true) {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.togglePlayPause() else YouTubeMusicHolder.togglePlayPause()
        val playing = if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.isPlaying else YouTubeMusicHolder.isPlaying
        mediaPlayPauseBtn.text = if (playing) "⏸" else "▶"
    }
    val mediaNextBtn = mediaBtn("›", 34) {
        if (PodcastPlayerHolder.isActive) PodcastPlayerHolder.seekBy(30_000) else YouTubeMusicHolder.nextTrack()
    }
    mediaRow.addView(mediaSourceIcon, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) })
    mediaRow.addView(mediaTextCol, LinearLayout.LayoutParams(dp(190), wrap).apply { marginEnd = dp(10) })
    mediaRow.addView(mediaPrevBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) })
    mediaRow.addView(mediaPlayPauseBtn, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(6) })
    mediaRow.addView(mediaNextBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
    mediaBar.addView(mediaRow, LinearLayout.LayoutParams(wrap, wrap))

    val mediaProgressFill = View(context).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(1).toFloat()
            setColor(colors.accent)
        }
    }
    val mediaProgressRest = View(context)
    val mediaProgressTrack = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(12), 0, dp(12), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(1).toFloat()
            setColor(Color.argb(160, 36, 48, 64))
        }
        addView(mediaProgressFill, LinearLayout.LayoutParams(0, match, 0f))
        addView(mediaProgressRest, LinearLayout.LayoutParams(0, match, 1f))
        visibility = View.GONE
    }
    mediaBar.addView(mediaProgressTrack, LinearLayout.LayoutParams(match, dp(2)).apply {
        topMargin = dp(4)
        marginStart = dp(10)
        marginEnd = dp(10)
    })
    root.addView(mediaBar, FrameLayout.LayoutParams(wrap, wrap).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        topMargin = dp(4)
    })

    // ===== TRANSPARENT MENU (above the cards, along the bottom) =====
    val menu = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        elevation = dp(10).toFloat() // stays above the cards like z-index:20
    }
    // Trailing fade so a clipped tile row reads as scrollable; hidden once the
    // end is reached. The fade is on the end edge in layout terms, so it mirrors
    // in RTL automatically.
    val menuFade = View(context).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(200, 0, 0, 0)),
        )
        visibility = View.GONE
    }
    val menuFrame = FrameLayout(context).apply { addView(menu, FrameLayout.LayoutParams(match, match)) }
    menuFrame.addView(menuFade, FrameLayout.LayoutParams(dp(36), match).apply {
        gravity = Gravity.END
    })
    root.addView(menuFrame, FrameLayout.LayoutParams(match, dp(96)).apply {
        gravity = Gravity.BOTTOM
        marginStart = dp(84) // 4.4% of 1920; start/end so it mirrors in RTL
        marginEnd = dp(84)
        bottomMargin = dp(16) // reduced from 44dp to give more space between Duaa card and menu
    })
    menu.setOnScrollChangeListener { _, _, _, _, _ ->
        val childWidth = menu.getChildAt(0)?.width ?: 0
        // Any scrollable overflow means more tiles past the end edge.
        menuFade.visibility = if (childWidth > menu.width) View.VISIBLE else View.GONE
    }
    val menuInner = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    val tileWidth = dp(96)
    // One tile as a plain menu item: colored icon + title, no card chrome.
    // Local fun so it sees dp/colors/label; defined before first use above.
    fun tileCard(tile: CarHomePresentation.Tile, wSpec: LinearLayout.LayoutParams) =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(12), dp(6), dp(12))
            isClickable = true
            isFocusable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(colors.cardPressed)
                })
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(colors.cardHi)
                    setStroke(dp(1), colors.cardEdge)
                })
                addState(intArrayOf(), GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.argb(20, 255, 255, 255)) // soft glass chip so tiles read as tappable
                    setStroke(dp(1), Color.argb(14, 255, 255, 255))
                })
            }
            setOnClickListener { tile.onTap() }
            addView(ImageView(context).apply {
                if (tile.icon != null) setImageDrawable(tile.icon) else setImageResource(tile.iconRes)
            }, LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(label(14f, colors.text, bold = true).apply {
                text = tile.label
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
            // State pill (v1.4.1): only when a badge was computed for this tile.
            tile.badge?.let { badge ->
                addView(label(11f, colors.accent, bold = true).apply {
                    text = badge
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(3) })
            }
        }.apply { layoutParams = wSpec }
    tiles.forEachIndexed { i, tile ->
        menuInner.addView(tileCard(tile, LinearLayout.LayoutParams(tileWidth, match).apply {
            if (i > 0) marginStart = dp(6)
        }))
    }
    menu.addView(menuInner)

    // ===== LIVE LOGIC =====

    fun refreshTrip() {
        val trip = app.x3pro.diagnostics.TripLogger.summary()
        tripView.text = if (trip.hasData) context.getString(R.string.car_home_trip, trip.distanceM / 1000.0, trip.avgKmh.toInt()) else ""
        tripView.visibility = if (trip.hasData) View.VISIBLE else View.GONE
    }

    var lastForecastSnapshotList: List<WeatherCard.ForecastDay> = emptyList()
    fun refreshWeather() {
        val snapshot = WeatherCard.snapshot()
        weatherTemp.text = snapshot?.temperature.orEmpty()
        weatherCond.text = snapshot?.condition.orEmpty()
        weatherIcon.setImageResource(
            WeatherCard.iconForWeatherCode(snapshot?.weatherCode ?: -1, snapshot?.isDay ?: true)
        )
        // This runs every 3 s forever; only rebuild the forecast row when the
        // data actually changed, not on every tick.
        val forecast = snapshot?.forecast?.take(3) ?: emptyList()
        if (forecast == lastForecastSnapshotList) return
        lastForecastSnapshotList = forecast
        forecastList.removeAllViews()
        forecast.forEach { day ->
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val dayInfo = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            dayInfo.addView(label(15f, colors.textLo).apply {
                text = day.dayLabel(context)
                maxLines = 1
            }, LinearLayout.LayoutParams(wrap, wrap))
            dayInfo.addView(ImageView(context).apply {
                setImageResource(WeatherCard.iconForWeatherCode(day.weatherCode, day.isDay))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(7) })
            item.addView(dayInfo, LinearLayout.LayoutParams(0, wrap, 1f))
            item.addView(label(15f, colors.text, bold = true).apply {
                text = day.summary(context)
                maxLines = 1
            }, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(7) })
            forecastList.addView(item, LinearLayout.LayoutParams(match, wrap))
        }
    }

    // Du'a card: fit-content capped at 70% of the screen width (mockup).
    val duaMaxWidth = (context.resources.displayMetrics.widthPixels * 0.7f).toInt()
    duaCard.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
        val lp = v.layoutParams as? FrameLayout.LayoutParams ?: return@addOnLayoutChangeListener
        val want = (maxOf(duaAr.measuredWidth, duaEn.measuredWidth) + v.paddingLeft + v.paddingRight)
            .coerceAtMost(duaMaxWidth)
        if (lp.width != want) {
            lp.width = want
            v.layoutParams = lp
        }
    }

    var duaIndex = initialSunnahDuaIndex()
    fun refreshDua() {
        val dua = SUNNAH_DUAS[duaIndex]
        duaAr.text = dua.ar
        duaEn.text = dua.source
    }

    duaCard.setOnClickListener {
        duaIndex = (duaIndex + 1) % SUNNAH_DUAS.size
        refreshDua()
    }

    // Battery receiver
    val batteryReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, intent: android.content.Intent) {
            if (intent.action != android.content.Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1).takeIf { it > 0 } ?: 100
            val pct = if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else -1
            val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
            val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                status == android.os.BatteryManager.BATTERY_STATUS_FULL
            batteryPct.text = if (pct >= 0) "$pct%" else ""
            batteryIcon.setColorFilter(BatteryState.levelColor(pct))
            batteryCharging.visibility = if (charging) View.VISIBLE else View.GONE
        }
    }
    runCatching {
        context.registerReceiver(batteryReceiver, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewDetachedFromWindow(v: View) {
            runCatching { context.unregisterReceiver(batteryReceiver) }
        }
        override fun onViewAttachedToWindow(v: View) {}
    })

    // Initial refreshes
    refreshTrip()
    refreshWeather()
    if (showDuaCard) refreshDua()

    // Weather is opt-in (default off): only load/refresh when enabled, so a
    // disabled feature never sends the city to Open-Meteo.
    if (WeatherCard.enabled(context)) {
        WeatherCard.loadCache(context)
        WeatherCard.refresh(context) { refreshWeather() }
    }

    // Per-build handler: a shared file-level handler meant one home build
    // nuked the previous screen's ticking (car presentation vs preview).
    val liveTickHandler = Handler(Looper.getMainLooper())
    val tick = object : Runnable {
        override fun run() {
            if (!root.isAttachedToWindow) return
            refreshTrip()
            refreshWeather()
            refreshDashboard()
            YouTubeMusicHolder.refreshState()
            val podcastActive = PodcastPlayerHolder.isActive
            if (podcastActive || YouTubeMusicHolder.isActive()) {
                if (podcastActive) {
                    mediaSourceIcon.setImageResource(R.drawable.ic_tile_podcast)
                    mediaTitleTv.text = PodcastPlayerHolder.title?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.car_tile_podcast)
                    mediaSubTv.text = PodcastPlayerHolder.podcastTitle?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.car_tile_podcast)
                    mediaPlayPauseBtn.text = if (PodcastPlayerHolder.isPlaying) "⏸" else "▶"
                } else {
                    mediaSourceIcon.setImageResource(R.drawable.ic_tile_youtube_music)
                    mediaTitleTv.text = YouTubeMusicHolder.title?.takeIf { it.isNotBlank() } ?: "YouTube Music"
                    mediaSubTv.text = YouTubeMusicHolder.artist?.takeIf { it.isNotBlank() } ?: "YouTube Music"
                    mediaPlayPauseBtn.text = if (YouTubeMusicHolder.isPlaying) "⏸" else "▶"
                }
                // Queue count (v1.18.0): "+3" when items are queued.
                if (app.x3pro.settings.AppSettings.mediaQueueEnabled(context)) {
                    val q = app.x3pro.media.MediaQueue.upNext.size
                    if (q > 0) mediaSubTv.text = (mediaSubTv.text.toString()) + "  +$q"
                }
                val progFrac = if (podcastActive) PodcastPlayerHolder.progressFraction else YouTubeMusicHolder.progressFraction
                if (progFrac >= 0f) {
                    val fillLp = mediaProgressFill.layoutParams as LinearLayout.LayoutParams
                    val restLp = mediaProgressRest.layoutParams as LinearLayout.LayoutParams
                    val newFill = progFrac.coerceAtLeast(0.01f)
                    if (fillLp.weight != newFill) {
                        fillLp.weight = newFill
                        restLp.weight = (1f - progFrac).coerceAtLeast(0.01f)
                        mediaProgressTrack.requestLayout()
                    }
                    mediaProgressTrack.visibility = View.VISIBLE
                } else {
                    mediaProgressTrack.visibility = View.GONE
                }
                mediaBar.visibility = View.VISIBLE
            } else {
                mediaBar.visibility = View.GONE
            }
            liveTickHandler.postDelayed(this, 3000)
        }
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { liveTickHandler.removeCallbacks(tick); liveTickHandler.post(tick) }
        override fun onViewDetachedFromWindow(v: View) { liveTickHandler.removeCallbacks(tick) }
    })

    // statusView is required by CarHomeContent but not used in this design
    val statusView = label(0f, colors.text).apply { visibility = View.GONE }

    // Hidden YouTube Music host: the WebView is reparented here when the user
    // leaves the full YouTube Music screen, so Chromium keeps its audio
    // pipeline running instead of pausing on window detach. The host sits
    // behind the visible content but above the wallpaper, and never takes
    // touches.
    frame.addView(ytMusicHiddenHost, FrameLayout.LayoutParams(match, match))
    frame.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { YouTubeMusicHolder.attachBackgroundHost(ytMusicHiddenHost) }
        override fun onViewDetachedFromWindow(v: View) {}
    })
    frame.addView(FitHeightCanvas(context, dp(designHeightDp)).apply { addView(root) }, FrameLayout.LayoutParams(match, match))
    return CarHomeContent(frame, statusView)
}

internal const val HOME_DESIGN_HEIGHT_DP = 540

/**
 * Measures its single child at [designHeightPx] tall (and as wide as the
 * aspect ratio allows), then scales it uniformly to fill this view's height.
 * Touch input follows the scale automatically.
 */
@SuppressLint("ViewConstructor")
internal class FitHeightCanvas(context: Context, private val designHeightPx: Int) : FrameLayout(context) {
    private fun scale() = if (height > 0) height.toFloat() / designHeightPx else 1f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val child = getChildAt(0) ?: return
        val scale = if (h > 0) h.toFloat() / designHeightPx else 1f
        child.measure(
            MeasureSpec.makeMeasureSpec((w / scale).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(designHeightPx, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val child = getChildAt(0) ?: return
        child.layout(0, 0, child.measuredWidth, child.measuredHeight)
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = scale()
        child.scaleY = scale()
    }
}

/**
 * Some fonts (Cairo especially) reserve far more room above and below the
 * glyphs than they draw, which makes big text push its neighbours apart.
 * Pulls [lp]'s top/bottom margins in by that unused room, measured from
 * [sample]'s actual glyph bounds, so only the ink takes up layout space.
 */
internal fun inkOnly(view: TextView, sample: String, lp: LinearLayout.LayoutParams): LinearLayout.LayoutParams {
    val fm = view.paint.fontMetrics
    val ink = android.graphics.Rect()
    view.paint.getTextBounds(sample, 0, sample.length, ink)
    lp.topMargin -= (ink.top - fm.ascent).toInt().coerceAtLeast(0)
    lp.bottomMargin -= (fm.descent - ink.bottom).toInt().coerceAtLeast(0)
    return lp
}

/** Two mint diamonds standing in for the clock's ":"; the row is trimmed to digit height, so they sit at its upper and lower quarters. */
@SuppressLint("ViewConstructor")
private class DiamondColon(context: Context, color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val r = width * 0.36f
        val cx = width / 2f
        for (fy in floatArrayOf(0.27f, 0.73f)) {
            val cy = height * fy
            path.reset()
            path.moveTo(cx, cy - r)
            path.lineTo(cx + r, cy)
            path.lineTo(cx, cy + r)
            path.lineTo(cx - r, cy)
            path.close()
            canvas.drawPath(path, paint)
        }
    }
}