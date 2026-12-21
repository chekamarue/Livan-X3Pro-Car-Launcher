package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.radio.RadioApi
import app.x3pro.radio.RadioCache
import app.x3pro.radio.RadioCountry
import app.x3pro.radio.RadioStation

/**
 * Car-side internet-radio screen (Radio-Browser catalogue). Countries A->Z
 * with flags; pick one to see its stations; pick a station to play. Audio
 * only -- it routes to the car over Bluetooth like the Quran player, and the
 * station list stays up (playing one marked) so you can switch freely.
 */
class RadioCarPresentation(
    context: Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private var content: RadioContent? = null

    override fun onNavBack(): Boolean = content?.back?.invoke() ?: false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Car windows get the system language otherwise -- see AppLanguage.uiContext.
        val context = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        content = buildRadioContent(context).also { setContentView(app.x3pro.i18n.AppLanguage.directed(it.root, context)) }
    }

    override fun onStop() {
        content?.destroy()
        content = null
        super.onStop()
    }
}

class RadioContent(
    val root: View,
    /** Car nav bar Back: true if handled, false at the root list. */
    val back: () -> Boolean = { false },
    private val onDestroy: () -> Unit,
) {
    fun destroy() = onDestroy()
}

@SuppressLint("SetTextI18n")
fun buildRadioContent(context: Context): RadioContent {
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
    val main = Handler(Looper.getMainLooper())
    val icons = IconLoader()
    val audio = CarAudioRouter(context)

    val root = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#0A0F12")) }

    // --- audio player (radio is audio only; no video surface) ---
    var player: ExoPlayer? = null
    var currentUrl: String? = null
    var currentCountry: RadioCountry? = null
    val mediaSourceFactory = DefaultMediaSourceFactory(
        DefaultHttpDataSource.Factory().setUserAgent("X3Pro/1.0").setAllowCrossProtocolRedirects(true),
    )

    // --- list + status ---
    val adapter = RowAdapter(icons) { dp(it) }
    val recycler = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        this.adapter = adapter
        setHasFixedSize(true)
    }
    val status = TextView(context).apply {
        setTextColor(Color.parseColor("#C9D3DA"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setPadding(dp(16), dp(24), dp(16), dp(24))
        typeface = AppFonts.regular(context)
        visibility = View.GONE
    }
    fun setStatus(text: String?) {
        if (text == null) { status.visibility = View.GONE } else {
            status.text = text; status.visibility = View.VISIBLE; adapter.submit(emptyList())
        }
    }
    fun render(rows: List<Row>) { setStatus(null); adapter.submit(rows) }

    // --- now-playing bar (play/pause + prev/next station + stop) ---
    val nowPlaying = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        typeface = AppFonts.regular(context)
    }
    val pill = GradientDrawable().apply {
        setColor(Color.parseColor("#B3000000"))
        cornerRadius = dp(22).toFloat()
    }
    // One look for every transport button, so they differ only by label (ai-design-check).
    fun transportBtn(textRes: Int): TextView = TextView(context).apply {
        text = context.getString(textRes)
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = AppFonts.regular(context)
        setPadding(dp(18), dp(10), dp(18), dp(10))
        isClickable = true
        background = pill
    }
    val prevBtn = transportBtn(R.string.car_radio_prev)
    val playBtn = transportBtn(R.string.car_radio_play)
    val nextBtn = transportBtn(R.string.car_radio_next)
    val stopBtn = transportBtn(R.string.car_radio_stop)
    val nowPlayingBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#12181D"))
        setPaddingRelative(dp(8), dp(6), dp(12), dp(6))
        visibility = View.GONE
        addView(nowPlaying, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // LTR so the transport order (prev, play, next, stop) never mirrors.
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(prevBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(playBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            addView(nextBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            addView(stopBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // Navigation + player are mutually recursive (a station row plays and then
    // re-renders the list to mark it), so these are vars assigned below.
    var onBack: (() -> Unit)? = null
    var showCountries: () -> Unit = {}
    var showStations: (RadioCountry) -> Unit = {}
    /** Station list the transport steps through; refreshed by the screens below. */
    var stationList: List<RadioStation>? = null

    // Declared as a var lambda (not a local function) because play() below calls
    // it and Kotlin resolves local functions in declaration order -- same pattern
    // as QuranCarPresentation's refreshPanel.
    var refreshPlayBtn: () -> Unit = {}

    // Cleared by destroy(): a fetch thread that finishes after the screen is
    // gone (or after the user picked another country) must not touch these views.
    var alive = true

    fun stopPlayer() {
        player?.release(); player = null
        currentUrl = null
        nowPlayingBar.visibility = View.GONE
        currentCountry?.let { showStations(it) }
    }
    fun play(name: String, url: String) {
        if (url.isBlank()) return
        player?.release()
        val p = ExoPlayer.Builder(context).setMediaSourceFactory(mediaSourceFactory).build()
        runCatching { p.setPreferredAudioDevice(audio.preferredDevice()) }
        p.setMediaItem(MediaItem.fromUri(url)); p.prepare(); p.playWhenReady = true
        player = p
        currentUrl = url
        nowPlaying.text = "▶  $name"
        nowPlayingBar.visibility = View.VISIBLE
        refreshPlayBtn()
        currentCountry?.let { showStations(it) } // re-mark the playing station
    }

    fun currentStationIndex(): Int {
        val list = stationList ?: return -1
        val url = currentUrl ?: return -1
        return list.indexOfFirst { it.url == url }
    }

    fun stationRows(stations: List<RadioStation>): List<Row> =
        stations.map { s ->
            val sub = listOfNotNull(s.codec.ifBlank { null }, if (s.bitrate > 0) "${s.bitrate} kbps" else null).joinToString(" · ")
            Row((if (s.url == currentUrl) "▶  " else "") + s.name, sub.ifBlank { null }, s.favicon) { play(s.name, s.url) }
        }

    fun togglePlay() {
        val p = player ?: return
        when {
            p.isPlaying -> p.pause()
            p.playbackState == Player.STATE_ENDED -> { p.seekTo(0); p.play() }
            else -> { if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
        }
        refreshPlayBtn()
    }

    /** Next/previous station in the current country's list. */
    fun step(delta: Int) {
        val list = stationList ?: return
        val idx = currentStationIndex().takeIf { it >= 0 } ?: return
        val next = list.getOrNull(idx + delta) ?: return
        play(next.name, next.url)
    }

    // Assigned after the functions below, mirroring QuranCarPresentation's
    // refreshPanel var (a station row's play() re-renders the list, so the
    // screen lambdas must be assignable after their own definition).
    refreshPlayBtn = {
        val p = player
        val playing = p != null && p.playWhenReady && p.playbackState != Player.STATE_ENDED
        playBtn.text = context.getString(if (playing) R.string.car_radio_pause else R.string.car_radio_play)
        playBtn.isEnabled = p != null
        val idx = currentStationIndex()
        prevBtn.isEnabled = idx > 0
        nextBtn.isEnabled = idx in 0 until (stationList?.size ?: 0) - 1
    }

    playBtn.setOnClickListener { togglePlay() }
    prevBtn.setOnClickListener { step(-1) }
    nextBtn.setOnClickListener { step(1) }
    stopBtn.setOnClickListener { stopPlayer() }

    showStations = { country ->
        currentCountry = country
        onBack = { showCountries() }
        val cached = RadioCache.stationsByCountry[country.code]
        if (cached != null) {
            stationList = cached
            refreshPlayBtn()
            if (cached.isEmpty()) setStatus(context.getString(R.string.car_radio_no_stations, country.name)) else render(stationRows(cached))
        } else {
            stationList = null
            refreshPlayBtn()
            setStatus(context.getString(R.string.car_radio_loading_stations, country.name))
            Thread {
                val r = runCatching { RadioApi.stations(country.code) }
                main.post {
                    // A later country tap (or destroy) wins: only the screen
                    // still on this country may render this result.
                    if (!alive || currentCountry?.code != country.code) return@post
                    r.onSuccess {
                        RadioCache.stationsByCountry[country.code] = it
                        stationList = it
                        refreshPlayBtn()
                        if (it.isEmpty()) setStatus(context.getString(R.string.car_radio_no_stations, country.name)) else render(stationRows(it))
                    }.onFailure { setStatus(context.getString(R.string.car_radio_load_stations_failed, it.message ?: "")) }
                }
            }.start()
        }
    }

    fun renderCountries(list: List<RadioCountry>) {
        render(list.map { c -> Row(c.name, context.resources.getQuantityString(R.plurals.car_radio_station_count, c.stationCount, c.stationCount), c.flagUrl) { showStations(c) } })
    }
    showCountries = {
        onBack = null
        currentCountry = null
        stationList = null
        refreshPlayBtn()
        val cached = RadioCache.countries
        if (cached != null) {
            renderCountries(cached)
        } else {
            setStatus(context.getString(R.string.car_radio_loading_countries))
            Thread {
                val r = runCatching { RadioApi.countries() }
                main.post {
                    // Same guard as showStations: a stale screen never renders.
                    if (!alive || currentCountry != null) return@post
                    r.onSuccess { RadioCache.countries = it; renderCountries(it) }
                        .onFailure { setStatus(context.getString(R.string.car_radio_load_countries_failed, it.message ?: "")) }
                }
            }.start()
        }
    }

    val header = TextView(context).apply {
        text = context.getString(R.string.car_radio_title)
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = AppFonts.regular(context)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setBackgroundColor(Color.parseColor("#060A0C"))
    }

    // --- assemble ---
    val listArea = FrameLayout(context).apply {
        addView(recycler, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    val contentColumn = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(listArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(nowPlayingBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    root.addView(contentColumn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    addFrameTicker(root, 0xFF0A0F12.toInt())
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { audio.start() }
        override fun onViewDetachedFromWindow(v: View) { audio.stop() }
    })

    showCountries()

    return RadioContent(root, back = { onBack?.let { it(); true } ?: false }) {
        alive = false
        stopPlayer()
        audio.stop()
        icons.shutdown()
    }
}
