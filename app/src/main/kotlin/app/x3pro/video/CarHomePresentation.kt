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
import app.x3pro.widgets.NavHint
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
    /** Opens a phone app (notification row tap); best effort, wired by CarSession. */
    private val openApp: (String) -> Unit = {},
) : CarScreenPresentation(context, display, onHome) {

    data class Tile(
        val label: String,
        val iconRes: Int,
        /** Optional state pill (v1.4.1): "Running", "Signed in", etc. */
        val badge: String? = null,
        /**
         * App shortcut icon (v1.6.0): the installed app's own launcher icon.
         * MUST stay before onTap: Kotlin binds a trailing lambda to the LAST
         * parameter, so Tile("label", iconRes) { ... } only compiles while
         * onTap is last. CI runs 51782165184/51783366546 broke on this twice.
         */
        val icon: android.graphics.drawable.Drawable? = null,
        val onTap: () -> Unit,
    ) {
        fun iconTint(default: Int): Int = when (label) {
            "YouTube" -> Color.parseColor("#FF3B30")
            "Android Auto" -> Color.parseColor("#7A8CFF")
            "Radio" -> Color.parseColor("#55C2FF")
            "Quran" -> Color.parseColor("#2FC38A")
            "Phone screen" -> Color.parseColor("#37C978")
            "Contacts" -> Color.parseColor("#3EC7B8")
            else -> default
        }
    }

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
        val built = buildHomeContent(context, tiles, openApp)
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
    openApp: (String) -> Unit = {},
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
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(colors.cardPressed)
            })
            addState(intArrayOf(), GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(colors.cardHi)
                setStroke(dp(1), colors.cardEdge)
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
    // The compact clock/weather cards use the theme's elevated surface, not the
    // page card color, so the car screen still reads as compact white cards in
    // Day mode and as a readable raised card in Dark/Dusk/Contrast modes.
    val infoCard = colors.cardHi
    val infoEdge = colors.cardEdge
    fun compactCard() = GradientDrawable().apply {
        cornerRadius = dp(18).toFloat()
        setColor(infoCard)
        setStroke(dp(1), infoEdge)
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
        // No top padding: the clock card hugs the top of the design canvas.
        setPadding(dp(24), dp(0), dp(24), dp(16))
    }

    // Zone sizing is pure and unit-tested in HomeLayout: media sits beside
    // the clock when enabled, weather stacks below the clock card (v1.5.4),
    // notification rows are capped, and the clock shrinks when strips eat
    // vertical budget (v1.4.0 dashboard overhaul).

    val showMiddle = HomeWidgets.showMiddle(context)
    val notifOn = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        .getBoolean(app.x3pro.widgets.NotificationFeed.PREF_KEY, false)
    // Keep the driving info + battery rows always visible; only weather
    // (rows 2-3) is gated by its widget, so the card stays useful even
    // when the weather widget is off. Driving-mode hiding of weather is
    // left to HomeLayout (plan.inlineWeather); row 2-3 rendering uses
    // plan.inlineWeather below, not the raw preference.
    val showWeatherPref = HomeWidgets.showWeather(context)
    var modeWasDriving = false
    var modeBelowDrivingSinceMs: Long? = null
    var modeStillSinceMs: Long? = null
    var dashboardState = DashboardMode.State.UNKNOWN
    fun refreshDashboardState(): DashboardMode.State {
        dashboardState = if (!DashboardMode.enabled(context)) {
            DashboardMode.State.UNKNOWN
        } else {
            val decision = DashboardMode.decide(
                DashboardMode.sample(
                    LocationProvider.lastLocation(context),
                    nowMs = System.currentTimeMillis(),
                    wasDriving = modeWasDriving,
                    belowDrivingSinceMs = modeBelowDrivingSinceMs,
                    stillSinceMs = modeStillSinceMs,
                )
            )
            modeWasDriving = decision.state == DashboardMode.State.DRIVING
            modeBelowDrivingSinceMs = decision.belowDrivingSinceMs
            modeStillSinceMs = decision.stillSinceMs
            decision.state
        }
        return dashboardState
    }
    val plan = HomeLayout.plan(
        HomeLayout.Widgets(
            showMiddle = showMiddle,
            showWeather = showWeatherPref,
            showNotifications = notifOn,
            showGauge = HomeWidgets.showGauge(context),
            showDate = HomeWidgets.showDate(context),
            driving = refreshDashboardState() == DashboardMode.State.DRIVING,
            showNav = NavHint.enabled(context),
        )
    )
    val topRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
    }

    // ===== Unified info card (v1.5.7): one card, three rows =====
    // Row 1: car icon + trip distance/average speed | battery (level-colored).
    // Row 2: clock + date | today's weather (icon, temp, condition).
    // Row 3: three-day forecast chips. Weather rows only when enabled.
    val hero = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
    }
    val infoCardView = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = compactCard()
        setPadding(dp(18), dp(14), dp(18), dp(16))
    }
    // Battery state is read on ACTION_BATTERY_CHANGED (event-driven), not
    // polled; the level-color thresholds live in BatteryState.levelColor.
    var batteryIcon: ImageView? = null
    var batteryPct: TextView? = null
    var batteryCharging: ImageView? = null
    val batteryRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val tripView = label(18f, colors.text, bold = true).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    val statusView = label(15f, colors.textLo).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    fun refreshTrip() {
        val trip = app.x3pro.diagnostics.TripLogger.summary()
        tripView.text = if (trip.hasData) context.getString(R.string.car_home_trip, trip.distanceM / 1000.0, trip.avgKmh.toInt()) else ""
        tripView.visibility = if (trip.hasData) View.VISIBLE else View.GONE
    }
    val row1 = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_car)
            setColorFilter(colors.textLo)
        }, LinearLayout.LayoutParams(dp(26), dp(26)))
        addView(tripView, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(10) })
        addView(batteryRow, LinearLayout.LayoutParams(wrap, wrap))
    }
    infoCardView.addView(row1, LinearLayout.LayoutParams(match, wrap))
    // Clock + date column (row 2, start side).
    val clockCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.TOP or Gravity.START
    }

    // Big bold clock with a mint diamond "colon".
    fun clockPart(f12: String, f24: String) = TextClock(context).apply {
        format12Hour = f12
        format24Hour = f24
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, plan.clockSp.toFloat())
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
    clockCol.addView(clockRow, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(8) })

    val dateClock = TextClock(context).apply {
        format12Hour = context.getString(R.string.car_date_pattern)
        format24Hour = context.getString(R.string.car_date_pattern)
        setTextColor(colors.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, plan.dateSp.toFloat())
        typeface = AppFonts.bold(context)
        includeFontPadding = false
    }
    clockCol.addView(dateClock, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(6) })

    // Date line (Phase 2.3 home widgets): hidden with the date widget off.
    if (!plan.showDate) dateClock.visibility = View.GONE

    // Live GPS speed readout beside the clock, in its own compact card.
    // Hidden when the gauge widget is switched off (Phase 2.3 home widgets).
    var speedWarningView: View? = null
    if (plan.showGauge) {
        val speedWarning = SpeedLimitWarning(context, surfaceColor = infoCard)
        val gauge = SpeedGauge(
            context,
            onKmh = speedWarning::onKmh,
            surfaceColor = colors.text,
        )
        val gaugeCard = FrameLayout(context).apply {
            background = compactCard()
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = false
            isFocusable = false
            addView(gauge, FrameLayout.LayoutParams(match, match))
        }
        hero.addView(gaugeCard, LinearLayout.LayoutParams(dp(144), dp(144)).apply {
            gravity = Gravity.TOP
            marginStart = dp(12)
        })
        speedWarningView = speedWarning
        speedWarning.setLimit(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getInt("speed_limit_kmh", 0)
        )
    }

    // Weather (v1.1.0): off by default, manual city only, keyless Open-Meteo.
    // Loads the disk cache first so it never flashes empty, then refreshes in
    // the background at most every 30 min. Rows 2-3 of the unified info card
    // (v1.5.7); the temperature auto-shrinks so long values never clip.
    if (plan.inlineWeather) {
        val weatherIcon = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val weatherTemp = label(30f, colors.text, bold = true).apply {
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(18, 30, 1, TypedValue.COMPLEX_UNIT_SP)
            includeFontPadding = false
        }
        val weatherCondition = label(13f, colors.textLo).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val weatherPlace = label(12f, colors.textLo).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val weatherStatus = label(11f, colors.textLo).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        val weatherCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(weatherTemp, LinearLayout.LayoutParams(wrap, wrap))
            addView(weatherCondition, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(2) })
            addView(weatherPlace, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(2) })
            addView(weatherStatus, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(2) })
        }
        val weatherBlock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(colors.card)
                setStroke(dp(1), colors.cardEdge)
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addView(weatherIcon, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(weatherCol, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(10) })
        }
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(clockCol, LinearLayout.LayoutParams(0, wrap, 1f))
            addView(weatherBlock, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(12) })
        }
        infoCardView.addView(row2, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
        val forecastRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val attribution = label(9f, colors.textLo).apply {
            text = WeatherCard.ATTRIBUTION
            alpha = 0.45f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        fun forecastChip(day: WeatherCard.ForecastDay): LinearLayout {
            val title = label(12f, colors.text, bold = true).apply {
                text = day.dayLabel(context)
                gravity = Gravity.CENTER_HORIZONTAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val icon = ImageView(context).apply {
                setImageResource(WeatherCard.iconForWeatherCode(day.weatherCode, day.isDay))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val temp = label(11f, colors.text, bold = true).apply {
                text = day.summary(context)
                gravity = Gravity.CENTER_HORIZONTAL
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(colors.cardHi)
                    setStroke(dp(1), colors.cardEdge)
                }
                setPadding(dp(8), dp(6), dp(8), dp(6))
                addView(title, LinearLayout.LayoutParams(match, wrap))
                addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(2) })
                addView(temp, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(2) })
            }
        }
        fun refreshWeather() {
            val city = WeatherCard.city(context)
            val snapshot = WeatherCard.snapshot()
            weatherTemp.text = snapshot?.temperature.orEmpty()
            weatherCondition.text = snapshot?.condition.orEmpty()
            weatherPlace.text = when {
                city.isBlank() -> ""
                snapshot?.label?.isNotBlank() == true -> snapshot.label
                else -> city
            }
            val status = when {
                city.isBlank() -> context.getString(R.string.car_weather_need_city)
                snapshot == null -> context.getString(R.string.car_weather_enable_hint)
                snapshot.loading -> context.getString(R.string.car_weather_loading)
                snapshot.stale -> context.getString(R.string.car_weather_stale)
                else -> snapshot.updatedAt.takeIf { it > 0L }?.let {
                    context.getString(R.string.car_weather_updated, android.text.format.DateFormat.format("HH:mm", it))
                }.orEmpty()
            }
            weatherStatus.text = status
            weatherStatus.visibility = if (status.isBlank()) View.GONE else View.VISIBLE
            weatherPlace.visibility = if (weatherPlace.text.isNullOrBlank()) View.GONE else View.VISIBLE
            weatherIcon.setImageResource(
                WeatherCard.iconForWeatherCode(snapshot?.weatherCode ?: -1, snapshot?.isDay ?: true)
            )
            forecastRow.removeAllViews()
            snapshot?.forecast?.take(3)?.forEachIndexed { index, day ->
                forecastRow.addView(forecastChip(day), LinearLayout.LayoutParams(0, wrap, 1f).apply {
                    if (index > 0) marginStart = dp(8)
                })
            }
            forecastRow.visibility = if (snapshot?.forecast.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        WeatherCard.loadCache(context)
        refreshWeather()
        WeatherCard.refresh(context) { refreshWeather() }
        infoCardView.addView(forecastRow, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(10) })
        infoCardView.addView(attribution, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
    } else {
        // No weather widget: clock column alone forms row 2.
        infoCardView.addView(clockCol, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
    }
    hero.addView(infoCardView, LinearLayout.LayoutParams(0, wrap, plan.clockWeight))

    // Notification card (v1.4.1): only when opted in. Hidden entirely when
    // the feed is empty; parked shows up to three rows with app icon, unread
    var refreshPrayer: (() -> Unit)? = null
    val prayerCard = if (app.x3pro.prayer.PrayerPrefs.enabled(context)) {
        val nextPrayer = label(15f, colors.accent, bold = true).apply { maxLines = 1 }
        val allTimes = label(14f, colors.text).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = cardBg(colors.card)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            addView(nextPrayer, LinearLayout.LayoutParams(wrap, wrap))
            addView(allTimes, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(16) })
        }
        refreshPrayer = {
            val loc = LocationProvider.lastLocation(context)
            if (loc == null) {
                nextPrayer.text = context.getString(R.string.car_prayer_no_location)
                allTimes.text = ""
            } else {
                val r = app.x3pro.prayer.PrayerPrefs.today(context, loc.latitude, loc.longitude)
                val nowMin = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) * 60 +
                    java.util.Calendar.getInstance().get(java.util.Calendar.MINUTE)
                val names = listOf("fajr" to r.fajr, "sunrise" to r.sunrise, "dhuhr" to r.dhuhr,
                    "asr" to r.asr, "maghrib" to r.maghrib, "isha" to r.isha)
                val next = names.firstOrNull { (r.minutes[it.first] ?: -1) > nowMin }
                    ?: names.first()
                nextPrayer.text = context.getString(R.string.car_prayer_next, next.first.replaceFirstChar { it.uppercase() }, next.second)
                allTimes.text = names.joinToString("  ·  ") { "${it.first.replaceFirstChar { c -> c.uppercase() }} ${it.second}" }
            }
        }
        refreshPrayer?.invoke()
        card
    } else null

    // count in the title, and tapping a row opens its app on the phone;
    // driving collapses it to a single "N messages" pill (no message content
    // on screen). Rows come from the in-memory feed in MediaListenerService;
    // refreshes arrive via the NowPlayingInfo feed listener and the 3 s tick
    // (so parked/driving switches also apply).
    var refreshNotif: (() -> Unit)? = null
    val notifCard = if (notifOn) {
        val title = label(15f, colors.text, bold = true)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val drivingPill = label(14f, colors.accent, bold = true).apply {
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(colors.cardHi)
            }
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(colors.card)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            addView(title, LinearLayout.LayoutParams(match, wrap))
            addView(rows, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
            addView(drivingPill, LinearLayout.LayoutParams(wrap, wrap).apply {
                topMargin = dp(8)
                gravity = Gravity.CENTER_HORIZONTAL
            })
        }
        fun rowView(row: NotificationFeed.Row): LinearLayout {
            val icon = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                runCatching {
                    setImageDrawable(context.packageManager.getApplicationIcon(row.pkg))
                }.onFailure { visibility = View.GONE }
            }
            val heading = listOf(row.appLabel, row.title)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            val headline = label(14f, colors.text, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                text = heading
            }
            val detail = label(13f, colors.textLo).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                text = row.text
                visibility = if (row.text.isBlank()) View.GONE else View.VISIBLE
            }
            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(headline, LinearLayout.LayoutParams(match, wrap))
                addView(detail, LinearLayout.LayoutParams(match, wrap))
            }
            return LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(0, dp(5), 0, dp(5))
                addView(icon, LinearLayout.LayoutParams(dp(30), dp(30)))
                addView(texts, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(12) })
                if (row.canOpen) {
                    isClickable = true
                    setOnClickListener { openApp(row.pkg) }
                }
            }
        }
        fun refreshRows() {
            rows.removeAllViews()
            // LocationProvider is in this same package.
            val parked = dashboardState != DashboardMode.State.DRIVING && NotificationFeed.isParked(
                LocationProvider.lastLocation(context)?.time,
            )
            val view = NotificationFeed.cardView(
                app.x3pro.widgets.MediaListenerService.feedRows(),
                parked,
                plan.maxNotifRows,
            )
            card.visibility = if (view.visible) View.VISIBLE else View.GONE
            if (!view.visible) return
            title.visibility = if (view.driving) View.GONE else View.VISIBLE
            rows.visibility = if (view.driving) View.GONE else View.VISIBLE
            drivingPill.visibility = if (view.driving) View.VISIBLE else View.GONE
            if (view.driving) {
                drivingPill.text = context.getString(R.string.car_notif_driving_count, view.count)
            } else {
                title.text = context.getString(R.string.car_notif_title_count, view.count)
                view.rows.forEach { row ->
                    rows.addView(rowView(row), LinearLayout.LayoutParams(match, wrap))
                }
            }
        }
        refreshNotif = { refreshRows() }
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
        // Feature off: fully skipped like the other optional widgets (Phase 2.3 pattern).
        null
    }

    var refreshNavCard: (() -> Unit)? = null
    val navCard = if (plan.showNav) {
        val title = label(13f, colors.textLo, bold = true)
        val headline = label(22f, colors.text, bold = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val detail = label(14f, colors.textLo).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pressableCard()
            setPadding(dp(20), dp(16), dp(20), dp(16))
            addView(title, LinearLayout.LayoutParams(match, wrap))
            addView(headline, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
            addView(detail, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
        }
        fun refreshNav() {
            val nav = NavHint.snapshot()
            card.visibility = if (nav == null || dashboardState != DashboardMode.State.DRIVING) View.GONE else View.VISIBLE
            if (nav == null) return
            title.text = context.getString(R.string.car_home_navigate_with, nav.appLabel)
            headline.text = nav.title
            detail.text = nav.detail ?: ""
            detail.visibility = if (nav.detail.isNullOrBlank()) View.GONE else View.VISIBLE
            card.isClickable = true
            card.setOnClickListener { openApp(nav.packageName) }
        }
        refreshNavCard = { refreshNav() }
        refreshNav()
        card
    } else {
        null
    }

    // Middle card is a widget like the others (Phase 2.3): fully skipped when
    // switched off, so the clock/tiles just get the room. Otherwise it sits
    // beside the clock on the top row (v1.4.0) instead of stacking under it.
    var middle: LinearLayout? = null
    var pill: TextView? = null
    var mainLine: TextView? = null
    var mediaLine: TextView? = null
    var subLine: TextView? = null
    var progressLine: TextView? = null
    var artworkView: ImageView? = null
    var mediaControls: LinearLayout? = null
    if (plan.showMiddle) {
        pill = label(13f, colors.onAccent, bold = true).apply {
            setPadding(dp(14), dp(5), dp(14), dp(5))
            background = gradientBg(GradientDrawable.Orientation.LEFT_RIGHT, dp(999).toFloat())
            visibility = View.GONE
        }
        mainLine = TextView(context).apply {
            setTextColor(colors.text)
            typeface = AppFonts.regular(context)
            gravity = Gravity.CENTER
            // Two lines so the longer du'as stay large instead of shrinking to fit one.
            maxLines = 2
            includeFontPadding = false
            minHeight = dp(56)
            setAutoSizeTextTypeUniformWithConfiguration(18, 34, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        // Separate single-line marquee view for now-playing titles so the
        // du'a's two-line auto-size view never fights with marquee settings.
        mediaLine = TextView(context).apply {
            setTextColor(colors.text)
            typeface = AppFonts.bold(context)
            gravity = Gravity.CENTER
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            includeFontPadding = false
            isSelected = true
            visibility = View.GONE
        }
        subLine = label(13f, colors.textLo).apply {
            gravity = Gravity.CENTER
            maxLines = 2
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
            // 64dp+ targets: the old 58dp buttons were small for a moving car.
            addView(mediaButton("‹") { MediaListenerService.mediaPrevious() }, LinearLayout.LayoutParams(dp(64), wrap))
            addView(mediaButton("▶") { MediaListenerService.mediaToggle() }, LinearLayout.LayoutParams(dp(72), wrap).apply { marginStart = dp(10) })
            addView(mediaButton("›") { MediaListenerService.mediaNext() }, LinearLayout.LayoutParams(dp(64), wrap).apply { marginStart = dp(10) })
        }
        val titleSlot = FrameLayout(context).apply {
            minimumHeight = dp(56)
            addView(mainLine, FrameLayout.LayoutParams(match, wrap))
            mediaLine?.let { addView(it, FrameLayout.LayoutParams(match, wrap)) }
        }
        middle = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = pressableCard()
            addView(pill, LinearLayout.LayoutParams(wrap, wrap))
            artworkView?.let { addView(it, LinearLayout.LayoutParams(dp(64), dp(64)).apply { topMargin = dp(10) }) }
            addView(titleSlot, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(10) })
            addView(subLine, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
            progressLine?.let { addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) }) }
            mediaControls?.let { addView(it, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(10) }) }
        }
    }

    // Media backdrop (v1.4.0): when artwork exists, the card shows a softened
    // tinted copy of it behind a semi-transparent card colour. Built once per
    // artwork change -- downscaled to 24x24 and smoothed by bilinear scaling,
    // so there is no per-frame blur cost on the encoded car stream.
    var backdropArt: android.graphics.Bitmap? = null
    val plainMiddleBg = pressableCard()
    fun withAlpha(color: Int, a: Int) = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    fun middleBgFor(art: android.graphics.Bitmap?): android.graphics.drawable.Drawable {
        if (art == null) return plainMiddleBg
        val scaled = android.graphics.Bitmap.createScaledBitmap(art, 24, 24, true)
        val rounded = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(context.resources, scaled).apply {
            cornerRadius = dp(22).toFloat()
            setAlpha(120)
            setFilterBitmap(true)
        }
        val overlay = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(withAlpha(colors.cardPressed, 0xE6))
            })
            addState(intArrayOf(), GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(withAlpha(colors.card, 0xCC))
            })
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(rounded, overlay))
    }

    // Du'a starts from the wall-clock-derived index, but only changes on tap so
    // the card stays calm while driving.
    var duaIndex = initialSunnahDuaIndex()

    fun refreshMiddle() {
        val card = middle ?: return
        val snapshot = NowPlayingInfo.snapshot()
        val title = MediaCenter.fallbackTitle(snapshot)
        val subtitle = MediaCenter.subtitle(snapshot)
        val progress = MediaCenter.progress(snapshot)
        // Both states are tappable: media opens its source app, the du'a advances.
        card.isClickable = true
        if (snapshot.art !== backdropArt) {
            backdropArt = snapshot.art
            card.background = middleBgFor(snapshot.art)
        }
        if (title != null) {
            pill?.visibility = View.VISIBLE
            pill?.text = context.getString(if (NowPlayingInfo.isPlaying) R.string.car_home_now_playing else R.string.car_home_paused)
            mainLine?.visibility = View.GONE
            mediaLine?.let { line ->
                // One scrolling line instead of shrinking a long title.
                line.visibility = View.VISIBLE
                line.text = title
                line.isSelected = true
            }
            subLine?.text = subtitle ?: ""
            subLine?.visibility = if (subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
            progressLine?.text = progress?.text ?: ""
            progressLine?.visibility = if (progress == null) View.GONE else View.VISIBLE
            artworkView?.setImageBitmap(snapshot.art)
            artworkView?.visibility = if (snapshot.art != null) View.VISIBLE else View.GONE
            mediaControls?.visibility = View.VISIBLE
            (mediaControls?.getChildAt(1) as? TextView)?.text = if (NowPlayingInfo.isPlaying) "Ⅱ" else "▶"
        } else {
            mediaControls?.visibility = View.GONE
            progressLine?.visibility = View.GONE
            artworkView?.visibility = View.GONE
            mediaLine?.visibility = View.GONE
            mainLine?.visibility = View.VISIBLE
            val dua = SUNNAH_DUAS[duaIndex]
            pill?.visibility = View.VISIBLE
            pill?.text = context.getString(R.string.car_home_dua)
            mainLine?.text = dua.ar
            // The du'a is already Arabic; its translation line is only for French/English.
            if (AppLanguage.isArabic(context)) {
                subLine?.text = dua.source
                subLine?.visibility = View.VISIBLE
            } else {
                subLine?.text = context.getString(R.string.car_home_dua_source, dua.translation(context), dua.source)
                subLine?.visibility = View.VISIBLE
            }
        }
    }

    middle?.setOnClickListener {
        val snapshot = NowPlayingInfo.snapshot()
        if (MediaCenter.fallbackTitle(snapshot) != null) {
            // Now playing: open the source app (best effort; ignored if it has no launcher).
            val pkg = snapshot.sourcePackage
            if (!pkg.isNullOrBlank()) {
                runCatching {
                    context.packageManager.getLaunchIntentForPackage(pkg)?.let {
                        it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(it)
                    }
                }
            }
        } else {
            duaIndex = (duaIndex + 1) % SUNNAH_DUAS.size
            refreshMiddle()
        }
    }

    // ===== tiles + assembly (v1.4.0): top row = clock | media card, then
    // strips (speed warning, notification card), then the tile row. =====

    // One tile as a plain menu item: colored icon + title, no card chrome.
    fun tileCard(tile: CarHomePresentation.Tile, wSpec: LinearLayout.LayoutParams) =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(12), dp(6), dp(12))
            isClickable = true
            isFocusable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(colors.cardPressed)
                })
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(colors.cardHi)
                    setStroke(dp(1), colors.cardEdge)
                })
                addState(intArrayOf(), GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.TRANSPARENT)
                })
            }
            setOnClickListener { tile.onTap() }
            val iconRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context).apply {
                    if (tile.icon != null) setImageDrawable(tile.icon) else setImageResource(tile.iconRes)
                    // App shortcuts keep the app's own icon colors (v1.6.0).
                    if (tile.icon == null) setColorFilter(tile.iconTint(colors.accent))
                }, LinearLayout.LayoutParams(dp(34), dp(34)))
                tile.badge?.let { badge ->
                    addView(label(10f, colors.textLo, bold = true).apply {
                        text = badge
                        maxLines = 1
                        setPadding(dp(6), dp(2), dp(6), dp(2))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(8).toFloat()
                            setColor(colors.cardHi)
                            setStroke(dp(1), colors.cardEdge)
                        }
                    }, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(6) })
                }
            }
            addView(iconRow, LinearLayout.LayoutParams(wrap, wrap))
            addView(label(14f, colors.text, bold = true).apply {
                text = tile.label
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
        }.apply { layoutParams = wSpec }

    // Top row: the unified info card (and gauge) on the start side. The row
    // takes the leftover vertical space (weight 1) so strips and tiles are
    // never pushed off the 540dp canvas; HomeLayout.plan shrinks the clock
    // when both weather and notifications are enabled.
    topRow.addView(hero, LinearLayout.LayoutParams(match, wrap))

    root.addView(topRow, LinearLayout.LayoutParams(match, 0, 1f))
    speedWarningView?.let {
        root.addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
    }
    navCard?.let {
        root.addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
    }
    val strips = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
    }
    val stripGap = dp(10)
    prayerCard?.let {
        strips.addView(it, LinearLayout.LayoutParams(0, wrap, 1f))
    }
    notifCard?.let {
        strips.addView(it, LinearLayout.LayoutParams(0, wrap, 1f).apply {
            if (strips.childCount > 0) marginStart = stripGap
        })
    }
    if (strips.childCount > 0) {
        root.addView(strips, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) })
    }
    // Du'a / now-playing card: full width above the menu. It carries the media
    // control row (64+72+64dp + gaps) which would clip in a narrow strip.
    middle?.let {
        root.addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(10) })
    }
    // Menu: one horizontally-scrollable row. Built-in tiles + up to 8 app
    // shortcuts (v1.6.0) can overflow the screen width, so each tile keeps a
    // fixed width instead of sharing it 1/N; the row scrolls when needed.
    val row = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
    val rowInner = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    val tileWidth = dp(92)
    tiles.forEachIndexed { i, tile ->
        rowInner.addView(tileCard(tile, LinearLayout.LayoutParams(tileWidth, match).apply {
            if (i > 0) marginStart = dp(6)
        }))
    }
    row.addView(rowInner)
    root.addView(row, LinearLayout.LayoutParams(match, dp(96)).apply { topMargin = dp(12) })

    // Lay the screen out on a fixed-height design canvas and scale it to fit,
    // so the car (any resolution/density) and the shorter on-phone preview
    // show the same proportions instead of squeezing the hero away.
    frame.addView(FitHeightCanvas(context, dp(HOME_DESIGN_HEIGHT_DP)).apply { addView(root) }, FrameLayout.LayoutParams(match, match))

    // Live bits: trip, now playing, notifications every 3 s. Battery is
    // event-driven via ACTION_BATTERY_CHANGED (below), not polled here.
    // One owner per process: the content below is rebuilt on every
    // reconnect/settings change, and a rebuild that only replaces the old
    // root (never detach-callbacks it) used to leave its tick handler ticking
    // forever against detached views.
    if (liveTickHandler != null) liveTickHandler!!.removeCallbacksAndMessages(null)
    liveTickHandler = Handler(Looper.getMainLooper())
    val tick = object : Runnable {
        override fun run() {
            if (!root.isAttachedToWindow) return // torn down without a detach callback
            refreshTrip()
            refreshDashboardState()
            refreshMiddle()
            refreshNotif?.invoke()
            refreshNavCard?.invoke()
            refreshPrayer?.invoke()
            liveTickHandler?.postDelayed(this, 3000)
        }
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { liveTickHandler?.removeCallbacks(tick); liveTickHandler?.post(tick) }
        override fun onViewDetachedFromWindow(v: View) { liveTickHandler?.removeCallbacks(tick) }
    })
    // Battery: event-driven. Seed from the sticky broadcast, then listen for
    // changes; the receiver is scoped to this build and unregistered on detach.
    batteryIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_battery)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
    batteryPct = label(15f, colors.text, bold = true).apply { maxLines = 1 }
    batteryCharging = ImageView(context).apply {
        setImageResource(R.drawable.ic_battery_charging)
        setColorFilter(colors.accent)
        scaleType = ImageView.ScaleType.FIT_CENTER
        visibility = View.GONE
    }
    batteryRow.addView(batteryIcon!!, LinearLayout.LayoutParams(dp(30), dp(30)))
    batteryRow.addView(batteryPct!!, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(4) })
    batteryRow.addView(batteryCharging!!, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(4) })
    val batteryReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, intent: android.content.Intent) {
            if (intent.action != android.content.Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1).takeIf { it > 0 } ?: 100
            val pct = if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else -1
            val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
            val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                status == android.os.BatteryManager.BATTERY_STATUS_FULL
            batteryPct?.text = if (pct >= 0) "$pct%" else ""
            batteryIcon?.setColorFilter(BatteryState.levelColor(pct))
            batteryCharging?.visibility = if (charging) View.VISIBLE else View.GONE
        }
    }
    runCatching {
        context.registerReceiver(batteryReceiver, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) {
            runCatching { context.unregisterReceiver(batteryReceiver) }
        }
    })
    refreshTrip()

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
