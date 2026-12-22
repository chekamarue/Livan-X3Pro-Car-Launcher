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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.i18n.AppLanguage
import app.x3pro.widgets.NowPlayingInfo
import app.x3pro.widgets.NotificationFeed
import app.x3pro.widgets.MediaCenter
import app.x3pro.widgets.MediaListenerService
import java.io.File

/**
 * The screen the car shows when nothing is being mirrored: a big clock, the
 * a Sunnah du'a rotating every minute (or what's playing) and large tiles for a
 * touchscreen in a moving car. Rendered on
 * our own private virtual display, so it needs no screen-capture permission
 * and Samsung DeX never sees it.
 */
class CarHomePresentation(
    context: Context,
    display: Display,
    private val tiles: List<Tile>,
    /** The nav bar's Home: rebuilds this screen (also recovers it if ever stuck). */
    onHome: () -> Unit = {},
) : CarScreenPresentation(context, display, onHome) {

    data class Tile(val label: String, val iconRes: Int, val onTap: () -> Unit)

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

        // Same mechanism for the tile order edited in Settings (Phase 2.1):
        // CarDisplay rebuilds the home when it changes.
        private val tileListeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
        fun addTileListener(l: () -> Unit) { tileListeners.add(l) }
        fun removeTileListener(l: () -> Unit) { tileListeners.remove(l) }
        /** Call after CarHomeTiles.saveOrder(). Any thread. */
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
    android.animation.ValueAnimator.ofInt(0, 1).apply {
        duration = 1000L / 30
        repeatCount = android.animation.ValueAnimator.INFINITE
        addUpdateListener { ticker.setBackgroundColor(if (it.animatedValue == 0) base else alt) }
        start()
    }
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


/**
 * Builds the car home screen's content -- clock, du'a / now
 * playing, tiles -- as a plain [android.view.View] tree, decoupled from
 * [Presentation] so the exact same screen can be shown both on the car (via
 * [CarHomePresentation]) and in an on-phone preview
 * ([app.x3pro.aa.AaPreviewActivity]) without two implementations drifting apart.
 *
 * Layout uses start/end throughout so it mirrors correctly once Arabic (RTL)
 * is added.
 */

/** The car home's live-tick handler; one per process, see [buildHomeContent]. */
private var liveTickHandler: Handler? = null

fun buildHomeContent(
    context: Context,
    tiles: List<CarHomePresentation.Tile>,
): CarHomeContent {
    val colors = homeColors(context)
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val match = ViewGroup.LayoutParams.MATCH_PARENT

    fun label(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = if (bold) AppFonts.bold(context) else AppFonts.regular(context)
        includeFontPadding = false
    }
    fun mediaButton(text: String, onTap: () -> Unit) = label(18f, colors.text, bold = true).apply {
        this.text = text
        gravity = Gravity.CENTER
        setPadding(dp(18), dp(8), dp(18), dp(8))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(colors.cardPressed)
            })
            addState(intArrayOf(), GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(colors.cardHi)
            })
        }
        setOnClickListener { onTap() }
    }
    fun cardBg(color: Int, radius: Int = 22) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
        setStroke(dp(1), colors.cardEdge)
    }
    fun pressableCard(radius: Int = 22) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), cardBg(colors.cardPressed, radius))
        addState(intArrayOf(), cardBg(colors.card, radius))
    }
    fun gradientBg(orientation: GradientDrawable.Orientation, radius: Float) =
        GradientDrawable(orientation, intArrayOf(
            mix(colors.accent, colors.positive, 0.5f),
            mix(colors.positive, colors.accent, 0.5f),
            mix(colors.accent, colors.caution, 0.5f),
        )).apply { cornerRadius = radius }

    val frame = FrameLayout(context).apply { setBackgroundColor(colors.bg) }
    // Custom photo wins; dynamic Pixabay collection is the fallback (v1.3.3).
    val bgFile = app.x3pro.video.DynamicWallpaper.activeBackgroundFile(context)
    bgFile?.takeIf { it.exists() }?.let { file ->
        val bmp = BitmapFactory.decodeFile(file.path)
        if (bmp == null) {
            Log.w("CarHomePresentation", "Ignoring unreadable car background: ${file.path}")
        } else {
            val alpha = if (file == app.x3pro.video.CarHomePresentation.backgroundFile(context)) 160
                else app.x3pro.video.DynamicWallpaper.overlayPercent(context).coerceIn(0, 85) * 255 / 100
            frame.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(BitmapDrawable(context.resources, bmp))
                if (alpha > 0) setColorFilter(Color.argb(alpha, 0, 0, 0)) // keep text readable on bright photos
            }, FrameLayout.LayoutParams(match, match))
        }
    }

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(8), dp(24), dp(12))
    }

    // ===== hero: clock column =====
    val hero = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(match, 0, 1f)
    }

    val clockCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
    }

    // Brand row: app name, live status, battery.
    val statusView = label(15f, colors.textLo).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    val batteryView = label(15f, colors.textLo)
    // Live encoder stats (PerfStats.summary()), shown only while a stream runs.
    val perfView = label(12f, colors.textLo).apply { maxLines = 1 }
    // Last finished trip (TripLogger), kept on the brand row after disconnect.
    val tripView = label(12f, colors.textLo).apply { maxLines = 1 }
    val brandRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(label(17f, colors.text, bold = true).apply { text = "X3Pro" })
        addView(statusView, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(12); marginEnd = dp(12) })
        addView(batteryView)
        addView(tripView, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(12) })
        addView(perfView, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(12) })
    }
    clockCol.addView(brandRow, LinearLayout.LayoutParams(match, wrap))

    // Big bold clock with a mint diamond "colon".
    fun clockPart(f12: String, f24: String) = TextClock(context).apply {
        format12Hour = f12
        format24Hour = f24
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 104f)
        typeface = AppFonts.black(context)
        fontFeatureSettings = "tnum"
        includeFontPadding = false
    }
    val clockRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        // Hours always left of minutes, even when the rest of the screen mirrors for Arabic.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        // Only the digits' ink takes up space (see inkOnly), so the row is
        // exactly digit-height and the diamonds line up with it.
        val hours = clockPart("h", "HH")
        addView(hours, inkOnly(hours, "0123456789", LinearLayout.LayoutParams(wrap, wrap)))
        addView(DiamondColon(context, colors.accent), LinearLayout.LayoutParams(dp(34), match).apply {
            marginStart = dp(4); marginEnd = dp(4)
        })
        val minutes = clockPart("mm", "mm")
        addView(minutes, inkOnly(minutes, "0123456789", LinearLayout.LayoutParams(wrap, wrap)))
    }
    clockCol.addView(clockRow, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(18) })

    val dateClock = TextClock(context).apply {
        format12Hour = context.getString(R.string.car_date_pattern)
        format24Hour = context.getString(R.string.car_date_pattern)
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        typeface = AppFonts.bold(context)
        includeFontPadding = false
    }
    clockCol.addView(dateClock, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(18) })

    // Date line (Phase 2.3 home widgets): hidden with the date widget off.
    if (!app.x3pro.video.HomeWidgets.showDate(context)) dateClock.visibility = View.GONE

    hero.addView(clockCol, LinearLayout.LayoutParams(0, match, 5f))

    // Live GPS speed readout beside the clock; shows "--" until it has a fix
    // (or ever, without location permission -- it checks for itself).
    // Same feed drives the optional over-limit banner (speed_limit_kmh pref).
    // Hidden when the gauge widget is switched off (Phase 2.3 home widgets).
    if (app.x3pro.video.HomeWidgets.showGauge(context)) {
        val speedWarning = SpeedLimitWarning(context)
        val gauge = SpeedGauge(context, onKmh = speedWarning::onKmh)
        hero.addView(gauge, LinearLayout.LayoutParams(dp(150), dp(150)).apply {
            gravity = Gravity.CENTER_VERTICAL
        })
        root.addView(speedWarning, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
        speedWarning.setLimit(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getInt("speed_limit_kmh", 0)
        )
    }

    root.addView(hero)

    val weatherCard = if (HomeWidgets.showWeather(context)) {
        // Weather card (v1.1.0): off by default, manual city only, keyless
        // Open-Meteo. Loads the disk cache first so the card never flashes
        // empty, then refreshes in the background at most every 30 min.
        // Layout: city/description on the left (weight 1, ellipsized),
        // temperature on the right with a fixed minimum width so long
        // values like "-12.5°C" or "104°F" never get pushed past the
        // canvas edge on the 540dp design surface. The temperature uses
        // autoSizeText so a 6+ character string shrinks to fit instead of
        // clipping, and maxLines = 1 keeps it on one line in RTL locales.
        val weatherTitle = label(13f, colors.textLo, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val weatherTemp = label(28f, colors.text, bold = true).apply {
            maxLines = 1
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setAutoSizeTextTypeUniformWithConfiguration(18, 28, 1, TypedValue.COMPLEX_UNIT_SP)
            minWidth = dp(96)
            includeFontPadding = false
        }
        val weatherBody = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(weatherTitle, LinearLayout.LayoutParams(0, wrap, 1f))
        }
        val weatherCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = cardBg(colors.card)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            addView(weatherBody, LinearLayout.LayoutParams(0, wrap, 1f))
            addView(weatherTemp, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(12) })
        }
        val attribution = label(10f, colors.textLo).apply {
            text = WeatherCard.ATTRIBUTION
            alpha = 0.7f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        fun refreshWeather() {
            val city = WeatherCard.city(context)
            val snapshot = WeatherCard.snapshot()
            weatherTitle.text = when {
                city.isBlank() -> context.getString(R.string.car_weather_need_city)
                snapshot == null -> context.getString(R.string.car_weather_enable_hint)
                snapshot.loading -> context.getString(R.string.car_weather_loading)
                snapshot.stale -> context.getString(R.string.car_weather_stale)
                else -> snapshot.label
            }
            weatherTemp.text = snapshot?.temperature.orEmpty()
            attribution.visibility = if (snapshot == null || snapshot.loading || city.isNotBlank()) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }
        }
        WeatherCard.loadCache(context)
        refreshWeather()
        WeatherCard.refresh(context) { refreshWeather() }
        weatherBody.addView(attribution, LinearLayout.LayoutParams(0, wrap, 1f).apply { topMargin = dp(2) })
        weatherCard
    } else null
    weatherCard?.let { root.addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) }) }

    // Notification card (Phase 3.1): only when the user opted in, and only
    // while parked (the phone's own last GPS fix is the signal). The rows
    // come from the in-memory feed in MediaListenerService; a fresh one
    // arrives via the NowPlayingInfo feed listener.
    val notifOn = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        .getBoolean(app.x3pro.widgets.NotificationFeed.PREF_KEY, false)
    val notifCard = if (notifOn) {
        val title = label(16f, colors.text, bold = true).apply {
            text = context.getString(R.string.car_notif_title)
        }
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val empty = label(14f, colors.textLo).apply { text = context.getString(R.string.car_notif_empty) }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(colors.card)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            addView(title, LinearLayout.LayoutParams(match, wrap))
            addView(rows, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
            addView(empty, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
        }
        fun refreshRows() {
            rows.removeAllViews()
            // LocationProvider is in this same package.
            val parked = NotificationFeed.isParked(
                LocationProvider.lastLocation(context)?.time,
            )
            val items = if (parked) app.x3pro.widgets.MediaListenerService.feedRows() else emptyList()
            if (items.isEmpty()) {
                // Not opted in at all (e.g. permission never granted, feed always
                // empty) reads the same as "nothing new" -- the distinction is
                // pointless to the driver.
                empty.text = context.getString(R.string.car_notif_empty)
                empty.visibility = View.VISIBLE
            } else {
                empty.visibility = View.GONE
                items.forEach { row ->
                    val line = label(14f, colors.textLo).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        text = "${row.appLabel}: ${row.title}" +
                            if (row.text.isNotBlank()) " — ${row.text}" else ""
                    }
                    rows.addView(line, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(4) })
                }
            }
        }
        val feedListener = { refreshRows() }
        refreshRows()
        NowPlayingInfo.addFeedListener(feedListener)
        // Remove the listener when this screen goes away (home rebuilds a lot).
        card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                NowPlayingInfo.removeFeedListener(feedListener)
            }
        })
        card
    } else {
        // Feature off: still reserve a line so the home layout is stable? No --
        // fully skipped like the other optional widgets (Phase 2.3 pattern).
        null
    }
    notifCard?.let { root.addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) }) }

    // Middle card is a widget like the others (Phase 2.3): fully skipped when
    // switched off, so the clock/tiles just get the room. In split mode it
    // lands in the hero's left column instead of the root stack.
    val split = app.x3pro.video.HomeWidgets.splitTiles(context)
    val showMiddle = app.x3pro.video.HomeWidgets.showMiddle(context)
    var middle: LinearLayout? = null
    var pill: TextView? = null
    var mainLine: TextView? = null
    var subLine: TextView? = null
    var progressLine: TextView? = null
    var artworkView: ImageView? = null
    var mediaControls: LinearLayout? = null
    if (showMiddle) {
        pill = label(13f, colors.onAccent, bold = true).apply {
            setPadding(dp(14), dp(5), dp(14), dp(5))
            background = gradientBg(GradientDrawable.Orientation.LEFT_RIGHT, dp(999).toFloat())
        }
        mainLine = TextView(context).apply {
            setTextColor(colors.text)
            typeface = AppFonts.regular(context)
            gravity = Gravity.CENTER
            // Two lines so the longer du'as stay large instead of shrinking to fit one.
            maxLines = 2
            includeFontPadding = false
            setAutoSizeTextTypeUniformWithConfiguration(18, 38, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        subLine = label(14f, colors.textLo).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        progressLine = label(13f, colors.textLo).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        artworkView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            background = cardBg(colors.cardHi, 18)
            clipToOutline = true
        }
        mediaControls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(mediaButton("‹") { MediaListenerService.mediaPrevious() }, LinearLayout.LayoutParams(dp(58), wrap))
            addView(mediaButton("▶") { MediaListenerService.mediaToggle() }, LinearLayout.LayoutParams(dp(70), wrap).apply { marginStart = dp(8) })
            addView(mediaButton("›") { MediaListenerService.mediaNext() }, LinearLayout.LayoutParams(dp(58), wrap).apply { marginStart = dp(8) })
        }
        middle = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = pressableCard()
            addView(pill, LinearLayout.LayoutParams(wrap, wrap))
            artworkView?.let { addView(it, LinearLayout.LayoutParams(dp(92), dp(92)).apply { topMargin = dp(10) }) }
            addView(mainLine, LinearLayout.LayoutParams(match, dp(88)).apply { topMargin = dp(8) })
            addView(subLine, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
            progressLine?.let { addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(4) }) }
            mediaControls?.let { addView(it, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(10) }) }
        }
        root.addView(middle, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) })
    }

    // Du'a rotation: a new one every minute, or right away when the card is tapped
    // (which also restarts the minute so the tapped one doesn't vanish at once).
    var duaIndex = initialSunnahDuaIndex()
    var duaShownAt = System.currentTimeMillis()

    fun refreshMiddle() {
        val card = middle ?: return
        val snapshot = NowPlayingInfo.snapshot()
        val title = MediaCenter.fallbackTitle(snapshot)
        val subtitle = MediaCenter.subtitle(snapshot)
        val progress = MediaCenter.progress(snapshot)
        // Only the du'a reacts to taps; the now-playing card stays inert as before.
        card.isClickable = title == null
        if (title != null) {
            pill?.visibility = View.VISIBLE
            pill?.text = context.getString(if (NowPlayingInfo.isPlaying) R.string.car_home_now_playing else R.string.car_home_paused)
            mainLine?.text = title
            subLine?.text = subtitle ?: ""
            subLine?.visibility = if (subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
            progressLine?.text = progress?.text ?: ""
            progressLine?.visibility = if (progress == null) View.GONE else View.VISIBLE
            artworkView?.setImageBitmap(snapshot.art)
            artworkView?.visibility = if (snapshot.art != null) View.VISIBLE else View.GONE
            mediaControls?.visibility = View.VISIBLE
            (mediaControls?.getChildAt(1) as? TextView)?.text = if (NowPlayingInfo.isPlaying) "Ⅱ" else "▶"
        } else {
            // No badge over the du'a: the text speaks for itself and gets the room.
            pill?.visibility = View.GONE
            mediaControls?.visibility = View.GONE
            progressLine?.visibility = View.GONE
            artworkView?.visibility = View.GONE
            val now = System.currentTimeMillis()
            if (now - duaShownAt >= SUNNAH_DUA_INTERVAL_MS) {
                duaIndex = (duaIndex + 1) % SUNNAH_DUAS.size
                duaShownAt = now
            }
            val dua = SUNNAH_DUAS[duaIndex]
            mainLine?.text = dua.ar
            // The du'a is already Arabic; its translation line is only for French/English.
            if (AppLanguage.isArabic(context)) {
                subLine?.visibility = View.GONE
            } else {
                subLine?.text = dua.translation(context)
                subLine?.visibility = View.VISIBLE
            }
        }
    }

    middle?.setOnClickListener {
        duaIndex = (duaIndex + 1) % SUNNAH_DUAS.size
        duaShownAt = System.currentTimeMillis()
        refreshMiddle()
    }

    // ===== tiles: bottom row (default) or side column (Phase 2.4 split
    // prototype, pref car_home_split). Same tile views, two placements. =====

    // One tile as a card; shared by both placements.
    fun tileCard(tile: CarHomePresentation.Tile, wSpec: LinearLayout.LayoutParams) =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(12), dp(6), dp(12))
            background = pressableCard(20)
            isClickable = true
            setOnClickListener { tile.onTap() }
            addView(ImageView(context).apply {
                setImageResource(tile.iconRes)
                setColorFilter(colors.accent)
            }, LinearLayout.LayoutParams(dp(30), dp(30)))
            addView(label(14f, colors.text, bold = true).apply {
                text = tile.label
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
        }.apply { layoutParams = wSpec }

    if (!split) {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tiles.forEachIndexed { i, tile ->
            row.addView(tileCard(tile, LinearLayout.LayoutParams(0, match, 1f).apply {
                if (i > 0) marginStart = dp(10)
            }))
        }
        root.addView(row, LinearLayout.LayoutParams(match, dp(112)).apply { topMargin = dp(12) })
    } else {
        // Split layout: hero column (clock + middle card) on the left,
        // tiles stacked in a column on the end edge (mirrors with RTL).
        // The middle card was already built and parented; re-parent it.
        val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val heroCol = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(match, 0, 1f)
        }
        // hero was built with a weight-based spec for the root column; give it
        // a plain fill spec for its new parent.
        hero.layoutParams = null
        heroCol.addView(hero, LinearLayout.LayoutParams(match, match))
        left.addView(heroCol)
        middle?.let { card ->
            (card.parent as? ViewGroup)?.removeView(card)
            left.addView(card, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) })
        }
        root.addView(left, LinearLayout.LayoutParams(0, match, 1f))

        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        tiles.forEachIndexed { i, tile ->
            col.addView(tileCard(tile, LinearLayout.LayoutParams(match, 0, 1f).apply {
                if (i > 0) topMargin = dp(10)
            }))
        }
        root.addView(col, LinearLayout.LayoutParams(dp(150), match).apply { marginStart = dp(16) })
    }

    // Lay the screen out on a fixed-height design canvas and scale it to fit,
    // so the car (any resolution/density) and the shorter on-phone preview
    // show the same proportions instead of squeezing the hero away.
    frame.addView(FitHeightCanvas(context, dp(HOME_DESIGN_HEIGHT_DP)).apply { addView(root) }, FrameLayout.LayoutParams(match, match))

    // Live bits: battery + now playing every 3 s. One owner per process:
    // the content below is rebuilt on every reconnect/settings change, and
    // a rebuild that only replaces the old root (never detach-callbacks it)
    // used to leave its tick handler ticking forever against detached views.
    if (liveTickHandler != null) liveTickHandler!!.removeCallbacksAndMessages(null)
    liveTickHandler = Handler(Looper.getMainLooper())
    val tick = object : Runnable {
        override fun run() {
            if (!root.isAttachedToWindow) return // torn down without a detach callback
            val battery = context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            batteryView.text = if (battery != null) context.getString(R.string.car_home_battery, battery) else ""
            val perf = app.x3pro.diagnostics.PerfStats.summary()
            perfView.text = if (perf.contains("fps")) perf else ""
            val trip = app.x3pro.diagnostics.TripLogger.summary()
            tripView.text = if (trip.hasData) context.getString(R.string.car_home_trip, trip.distanceM / 1000.0, trip.avgKmh.toInt()) else ""
            refreshMiddle()
            liveTickHandler?.postDelayed(this, 3000)
        }
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { liveTickHandler?.removeCallbacks(tick); liveTickHandler?.post(tick) }
        override fun onViewDetachedFromWindow(v: View) { liveTickHandler?.removeCallbacks(tick) }
    })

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
