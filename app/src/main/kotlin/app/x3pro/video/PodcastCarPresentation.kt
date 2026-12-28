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
import app.x3pro.podcast.Episode
import app.x3pro.podcast.PodcastCategories
import app.x3pro.podcast.PodcastCategory
import app.x3pro.podcast.PodcastDirectoryItem
import app.x3pro.podcast.PodcastFeed
import app.x3pro.podcast.PodcastLibrary
import app.x3pro.podcast.PodcastRepository
import app.x3pro.settings.AppSettings

/**
 * Car-side podcast screen, modelled on the Radio screen's countries -> stations
 * flow: the root list holds the browse categories, the user's subscriptions and
 * an "all shows" row; picking a category shows its shows, picking a show plays
 * its latest episode (fetched and cached like the old feed list). The phone-side
 * [app.x3pro.podcast.PodcastDiscoveryActivity] picks the search language; this
 * screen never subscribes -- the selected feed stays where the user set it.
 */
class PodcastCarPresentation(
    context: Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private var content: RadioContent? = null

    override fun onNavBack(): Boolean = content?.back?.invoke() ?: false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        content = buildPodcastContent(context).also { setContentView(app.x3pro.i18n.AppLanguage.directed(it.root, context)) }
    }

    override fun onStop() {
        content?.destroy()
        content = null
        super.onStop()
    }
}

@SuppressLint("SetTextI18n")
fun buildPodcastContent(context: Context): RadioContent {
    fun dp(v: Int) = app.x3pro.ui.dp(context, v)
    val main = Handler(Looper.getMainLooper())
    val icons = IconLoader()
    val audio = CarAudioRouter(context)
    val prefs = context.getSharedPreferences("podcast", Context.MODE_PRIVATE)
    val root = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#0A0F12")) }

    var alive = true
    var player: ExoPlayer? = null
    var episodes: List<Episode> = emptyList()
    var feedImage = ""
    var currentUrl: String? = null
    var resumed = false
    var refreshPlayBtn: () -> Unit = {}

    val mediaSourceFactory = DefaultMediaSourceFactory(
        DefaultHttpDataSource.Factory().setUserAgent("X3Pro/${app.x3pro.BuildConfig.VERSION_NAME}").setAllowCrossProtocolRedirects(true),
    )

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

    val nowPlaying = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        typeface = AppFonts.regular(context)
    }
    val pill = GradientDrawable().apply { setColor(Color.parseColor("#B3000000")); cornerRadius = dp(22).toFloat() }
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
    val back30Btn = transportBtn(R.string.car_podcast_back30)
    val fwd30Btn = transportBtn(R.string.car_podcast_fwd30)
    val stopBtn = transportBtn(R.string.car_radio_stop)
    val nowPlayingBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#12181D"))
        setPaddingRelative(dp(8), dp(6), dp(12), dp(6))
        visibility = View.GONE
        addView(nowPlaying, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            listOf(prevBtn, back30Btn, playBtn, fwd30Btn, nextBtn, stopBtn).forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dp(8) })
            }
        }
        addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun currentIndex(): Int = currentUrl?.let { url -> episodes.indexOfFirst { it.audioUrl == url } } ?: -1
    // Assigned after play() is declared; renderEpisodes needs it for row taps.
    var playEpisode: (Episode, Long) -> Unit = { _, _ -> }
    fun renderEpisodes() {
        if (episodes.isEmpty()) {
            setStatus(context.getString(R.string.car_podcast_no_episodes))
        } else {
            render(episodes.map { e ->
                Row((if (e.audioUrl == currentUrl) "▶  " else "") + e.title, e.subtitle.ifBlank { null }, feedImage) { playEpisode(e, 0) }
            })
        }
        refreshPlayBtn()
    }
    fun savePosition() {
        val p = player ?: return
        val url = currentUrl ?: return
        prefs.edit().putString("last_url", url).putLong("last_pos", p.currentPosition).apply()
    }
    fun stopPlayer() {
        savePosition()
        player?.release(); player = null
        currentUrl = null
        nowPlayingBar.visibility = View.GONE
        renderEpisodes()
    }
    fun play(episode: Episode, resumeMs: Long = 0) {
        if (episode.audioUrl.isBlank()) return
        savePosition() // persist the outgoing episode before releasing it
        player?.release()
        val p = ExoPlayer.Builder(context).setMediaSourceFactory(mediaSourceFactory).build()
        runCatching { p.setPreferredAudioDevice(audio.preferredDevice()) }
        p.setMediaItem(MediaItem.fromUri(episode.audioUrl)); p.prepare()
        if (resumeMs > 0) p.seekTo(resumeMs)
        p.playWhenReady = true
        player = p
        currentUrl = episode.audioUrl
        nowPlaying.text = "▶  ${episode.title}"
        nowPlayingBar.visibility = View.VISIBLE
        refreshPlayBtn()
        renderEpisodes()
    }
    playEpisode = { episode, resumeMs -> play(episode, resumeMs) }
    fun togglePlay() {
        val p = player ?: return
        when {
            p.isPlaying -> p.pause()
            p.playbackState == Player.STATE_ENDED -> { p.seekTo(0); p.play() }
            else -> { if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
        }
        refreshPlayBtn()
    }
    fun step(delta: Int) {
        val next = episodes.getOrNull(currentIndex() + delta) ?: return
        play(next)
    }
    fun seekBy(deltaMs: Long) {
        val p = player ?: return
        p.seekTo((p.currentPosition + deltaMs).coerceAtLeast(0))
    }
    refreshPlayBtn = {
        val p = player
        val playing = p != null && p.playWhenReady && p.playbackState != Player.STATE_ENDED
        playBtn.text = context.getString(if (playing) R.string.car_radio_pause else R.string.car_radio_play)
        playBtn.isEnabled = p != null
        val idx = currentIndex()
        prevBtn.isEnabled = idx > 0
        nextBtn.isEnabled = idx in 0 until episodes.size - 1
        back30Btn.isEnabled = p != null
        fwd30Btn.isEnabled = p != null
    }
    playBtn.setOnClickListener { togglePlay() }
    prevBtn.setOnClickListener { step(-1) }
    nextBtn.setOnClickListener { step(1) }
    back30Btn.setOnClickListener { seekBy(-30_000) }
    fwd30Btn.setOnClickListener { seekBy(30_000) }
    stopBtn.setOnClickListener { stopPlayer() }

    val header = TextView(context).apply {
        text = context.getString(R.string.car_podcast_title)
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = AppFonts.regular(context)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setBackgroundColor(Color.parseColor("#060A0C"))
    }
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

    // --- navigation (Radio-style): root list (categories + subscriptions +
    // all shows) -> shows of a category -> latest episode of a show. ---
    var onBack: (() -> Unit)? = null
    var showRoot: () -> Unit = {}
    var showShows: (PodcastCategory) -> Unit = {}
    var showEpisodes: (PodcastDirectoryItem) -> Unit = {}

    /** All-shows row: one cached "podcast" search for the active language. */
    fun showAllShows() {
        onBack = { showRoot() }
        header.text = context.getString(R.string.car_podcast_title)
        setStatus(context.getString(R.string.car_podcast_loading_shows))
        loadShows("podcast")
    }

    fun toRow(it: PodcastDirectoryItem) = Row(it.title, it.author.ifBlank { null }, it.artworkUrl) { showEpisodes(it) }
    fun loadShows(term: String) {
        Thread {
            val items = runCatching { PodcastLibrary.discover(context, term) }.getOrDefault(emptyList())
            main.post {
                if (!alive) return@post
                if (items.isEmpty()) setStatus(context.getString(R.string.car_podcast_no_results)) else showItems(items)
            }
        }.start()
    }
    fun showItems(items: List<PodcastDirectoryItem>) {
        render(items.map { toRow(it) })
    }
    fun renderFeed(feed: PodcastFeed) {
        feedImage = feed.imageUrl
        episodes = feed.episodes
        when {
            episodes.isEmpty() -> setStatus(context.getString(R.string.car_podcast_no_episodes))
            else -> {
                renderEpisodes()
                // Resume the last episode only on first entry (no feed loaded
                // yet); navigating between shows must not auto-play anything.
                if (!resumed) {
                    resumed = true
                    val lastUrl = prefs.getString("last_url", null)
                    val lastPos = prefs.getLong("last_pos", 0L)
                    episodes.firstOrNull { it.audioUrl == lastUrl }?.let { play(it, lastPos) }
                }
            }
        }
    }

    fun renderRoot() {
        val rows = mutableListOf<Row>()
        val saved = PodcastLibrary.saved(context)
        if (saved.isNotEmpty()) {
            rows.add(Row(context.getString(R.string.car_podcast_subscribed_header), null, "", header = true))
            rows.addAll(saved.map { toRow(it) })
        }
        val categories = PodcastCategories.forLanguage(AppSettings.podcastSearchLanguage(context))
        rows.add(Row(context.getString(R.string.car_podcast_categories_header), null, "", header = true))
        rows.addAll(categories.map { Row(it.title, null, "") { showShows(it) } })
        rows.add(Row(context.getString(R.string.car_podcast_all_shows), null, "") { showAllShows() })
        render(rows)
    }

    showRoot = {
        onBack = null
        header.text = context.getString(R.string.car_podcast_title)
        renderRoot()
    }
    showShows = { category ->
        onBack = { showRoot() }
        header.text = category.title
        setStatus(context.getString(R.string.car_podcast_loading_shows))
        loadShows(category.term)
    }
    showEpisodes = { item ->
        onBack = { showRoot() }
        header.text = item.title
        setStatus(context.getString(R.string.car_podcast_loading))
        Thread {
            val result = runCatching { PodcastRepository.feed(context, item.feedUrl) }
            main.post {
                if (!alive) return@post
                result.onSuccess { feed -> renderFeed(feed) }
                    .onFailure { setStatus(context.getString(R.string.car_podcast_load_failed, it.message ?: "")) }
            }
        }.start()
    }

    showRoot()

    return RadioContent(root, back = { onBack?.let { it(); true } ?: false }) {
        alive = false
        stopPlayer()
        audio.stop()
        icons.shutdown()
    }
}