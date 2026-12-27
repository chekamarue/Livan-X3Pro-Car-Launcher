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
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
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
import app.x3pro.iptv.EpgProgramme
import app.x3pro.iptv.IptvChannel
import app.x3pro.iptv.IptvRepository
import app.x3pro.iptv.XmltvParser
import java.util.Date

class IptvCarPresentation(
    context: Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {
    private var content: RadioContent? = null

    override fun onNavBack(): Boolean = content?.back?.invoke() ?: false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        content = buildIptvContent(context).also { setContentView(app.x3pro.i18n.AppLanguage.directed(it.root, context)) }
    }

    override fun onStop() {
        content?.destroy()
        content = null
        super.onStop()
    }
}

@SuppressLint("SetTextI18n")
fun buildIptvContent(context: Context): RadioContent {
    fun dp(v: Int) = app.x3pro.ui.dp(context, v)
    val main = Handler(Looper.getMainLooper())
    val icons = IconLoader()
    val audio = CarAudioRouter(context)
    val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }

    var alive = true
    var player: ExoPlayer? = null
    var currentUrl: String? = null
    var channels: List<IptvChannel> = emptyList()
    var favorites: Set<String> = IptvRepository.favoriteUrls(context)
    var group: String? = null
    var fullscreen = false
    var onBack: (() -> Unit)? = null
    var refreshPlayBtn: () -> Unit = {}
    var epg: List<EpgProgramme> = emptyList()
    var currentChannel: IptvChannel? = null
    var retryCount = 0
    var retryRunnable: Runnable? = null

    fun dataSourceFactory() = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setDefaultRequestProperties(IptvRepository.playbackHeaders(context))
    fun mediaSourceFactory() = DefaultMediaSourceFactory(dataSourceFactory())
    val video = SurfaceView(context).apply { visibility = View.GONE }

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
    val epgText = TextView(context).apply {
        setTextColor(Color.parseColor("#C9D3DA"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(16), dp(0), dp(16), dp(14))
        typeface = AppFonts.regular(context)
        visibility = View.GONE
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
    val favBtn = transportBtn(R.string.car_iptv_favorite)
    val listBtn = transportBtn(R.string.car_channels)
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
            listOf(prevBtn, playBtn, nextBtn, favBtn, listBtn, stopBtn).forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dp(8) })
            }
        }
        addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // Search filter on the channel list only (not on the group list). CarKeyboard
    // is WebView-bound, so this is a plain EditText; the car has no soft keyboard
    // here, but taps on the field select it for remote/pointer input.
    var searchQueryHandler: (String) -> Unit = {}
    var showGroupsFn: () -> Unit = {}
    fun setFullscreen(on: Boolean) {
        fullscreen = on
        recycler.visibility = if (on) View.GONE else View.VISIBLE
        status.visibility = if (on) View.GONE else status.visibility
        // Search-box visibility is owned by showChannels/showGroups.
    }
    fun channelIndex(): Int = currentUrl?.let { url -> channels.indexOfFirst { it.url == url } } ?: -1
    val searchBox = EditText(context).apply {
        hint = context.getString(R.string.car_iptv_search_hint)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.parseColor("#8A97A0"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = AppFonts.regular(context)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        setBackgroundColor(Color.parseColor("#12181D"))
        visibility = View.GONE
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                group?.let { searchQueryHandler(it) }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    fun filteredChannels(g: String): List<IptvChannel> {
        val base = when (g) {
            context.getString(R.string.car_iptv_favorites) -> channels.filter { it.url in favorites }
            context.getString(R.string.car_iptv_recents) -> IptvRepository.recentUrls(context).mapNotNull { u -> channels.firstOrNull { it.url == u } }
            else -> channels.filter { it.group == g }
        }
        val q = searchBox.text.toString().trim().lowercase()
        return if (q.isBlank()) base else base.filter { it.name.lowercase().contains(q) }
    }
    fun updateEpg() {
        val c = currentChannel ?: return
        val prog = XmltvParser.currentFor(epg, c.tvgId, Date())
        if (prog != null) {
            epgText.text = context.getString(R.string.car_iptv_now_playing, prog.title, prog.timeRange())
            epgText.visibility = View.VISIBLE
        } else {
            epgText.visibility = View.GONE
        }
    }
    fun startPlayback(channel: IptvChannel, url: String) {
        retryRunnable?.let { main.removeCallbacks(it) }; retryRunnable = null
        player?.release()
        val p = ExoPlayer.Builder(context).setMediaSourceFactory(mediaSourceFactory()).build()
        runCatching { p.setPreferredAudioDevice(audio.preferredDevice()) }
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_BUFFERING && player === p) {
                    status.text = context.getString(R.string.car_iptv_buffering); status.visibility = View.VISIBLE
                } else if (state == Player.STATE_READY && player === p) {
                    status.visibility = View.GONE
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (player !== p) return
                if (retryCount < 2) {
                    retryCount++
                    retryRunnable = Runnable { if (alive) startPlayback(channel, url) }
                    main.postDelayed(retryRunnable!!, 2_000)
                } else {
                    setStatus(context.getString(R.string.car_iptv_load_failed, error.message ?: ""))
                }
            }
        })
        p.setVideoSurfaceView(video)
        p.setMediaItem(MediaItem.fromUri(url)); p.prepare(); p.playWhenReady = true
        player = p
        currentUrl = channel.url
        currentChannel = channel
        IptvRepository.recordPlayed(context, channel)
        video.visibility = View.VISIBLE
        nowPlaying.text = "▶  ${channel.name}"
        nowPlayingBar.visibility = View.VISIBLE
        updateEpg()
        setFullscreen(true)
        refreshPlayBtn()
    }
    fun play(channel: IptvChannel) {
        retryCount = 0
        // Stalker channels need a one-time create_link first; resolve off the main thread.
        if (channel.stalkerId.isBlank()) return startPlayback(channel, channel.url)
        setStatus(context.getString(R.string.car_iptv_loading))
        Thread {
            val result = runCatching { IptvRepository.streamUrl(context, channel) }
            main.post {
                if (!alive) return@post
                result.onSuccess { url -> startPlayback(channel, url) }
                    .onFailure { setStatus(context.getString(R.string.car_iptv_load_failed, it.message ?: "")) }
            }
        }.start()
    }
    fun rowsFor(list: List<IptvChannel>) = list.map { c ->
        val prog = XmltvParser.currentFor(epg, c.tvgId, Date())
        Row((if (c.url == currentUrl) "▶  " else "") + (if (c.url in favorites) "★  " else "") + c.name,
            prog?.let { "${it.title} · ${it.timeRange()}" } ?: c.group.ifBlank { null }, c.logo) { play(c) }
    }
    fun showChannels(g: String) {
        group = g
        IptvRepository.saveLastGroup(context, g)
        onBack = { showGroupsFn() }
        setFullscreen(false)
        searchBox.visibility = View.VISIBLE
        val list = filteredChannels(g)
        if (list.isEmpty()) setStatus(context.getString(R.string.car_no_channels_in, g)) else render(rowsFor(list))
        refreshPlayBtn()
    }
    fun showGroups() {
        group = null
        onBack = null
        setFullscreen(false)
        searchBox.visibility = View.GONE
        val grouped = channels.groupBy { it.group.ifBlank { "Other" } }.toSortedMap()
        val favoriteList = channels.filter { it.url in favorites }
        val recentList = IptvRepository.recentUrls(context).mapNotNull { u -> channels.firstOrNull { it.url == u } }
        val rows = ArrayList<Row>()
        if (recentList.isNotEmpty()) rows.add(Row(context.getString(R.string.car_iptv_recents), context.resources.getQuantityString(R.plurals.car_iptv_channel_count, recentList.size, recentList.size), "") { showChannels(context.getString(R.string.car_iptv_recents)) })
        if (favoriteList.isNotEmpty()) rows.add(Row(context.getString(R.string.car_iptv_favorites), context.resources.getQuantityString(R.plurals.car_iptv_channel_count, favoriteList.size, favoriteList.size), "") { showChannels(context.getString(R.string.car_iptv_favorites)) })
        rows.addAll(grouped.map { (name, list) -> Row(name, context.resources.getQuantityString(R.plurals.car_iptv_channel_count, list.size, list.size), "") { showChannels(name) } })
        render(rows)
        refreshPlayBtn()
    }
    showGroupsFn = { showGroups() }
    searchQueryHandler = { g ->
        val list = filteredChannels(g)
        if (list.isEmpty()) setStatus(context.getString(R.string.car_no_channels_in, g)) else render(rowsFor(list))
    }
    fun stopPlayer() {
        retryRunnable?.let { main.removeCallbacks(it) }; retryRunnable = null; retryCount = 0
        player?.release(); player = null
        currentUrl = null; currentChannel = null
        video.visibility = View.GONE
        nowPlayingBar.visibility = View.GONE
        epgText.visibility = View.GONE
        setFullscreen(false)
        group?.let { showChannels(it) }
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
    fun step(delta: Int) {
        val next = channels.getOrNull(channelIndex() + delta) ?: return
        play(next)
    }
    refreshPlayBtn = {
        val p = player
        val playing = p != null && p.playWhenReady && p.playbackState != Player.STATE_ENDED
        playBtn.text = context.getString(if (playing) R.string.car_radio_pause else R.string.car_radio_play)
        playBtn.isEnabled = p != null
        favBtn.isEnabled = currentUrl != null
        favBtn.text = context.getString(if (currentUrl in favorites) R.string.car_iptv_unfavorite else R.string.car_iptv_favorite)
        val idx = channelIndex()
        prevBtn.isEnabled = idx > 0
        nextBtn.isEnabled = idx in 0 until channels.size - 1
    }
    playBtn.setOnClickListener { togglePlay() }
    prevBtn.setOnClickListener { step(-1) }
    nextBtn.setOnClickListener { step(1) }
    favBtn.setOnClickListener {
        val url = currentUrl ?: return@setOnClickListener
        val add = url !in favorites
        IptvRepository.setFavorite(context, url, add)
        favorites = IptvRepository.favoriteUrls(context)
        refreshPlayBtn()
        if (!fullscreen) group?.let { showChannels(it) } ?: showGroups()
    }
    listBtn.setOnClickListener { setFullscreen(false); group?.let { showChannels(it) } ?: showGroups() }
    stopBtn.setOnClickListener { stopPlayer() }

    val header = TextView(context).apply {
        text = context.getString(R.string.car_iptv_title)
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
        addView(searchBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(listArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(nowPlayingBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(epgText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    root.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    root.addView(contentColumn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    addFrameTicker(root, Color.BLACK)
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { audio.start() }
        override fun onViewDetachedFromWindow(v: View) { audio.stop() }
    })

    setStatus(context.getString(R.string.car_iptv_loading))
    Thread {
        val result = runCatching { IptvRepository.channels(context) }
        // Best-effort EPG on the same worker; failure never blocks listing.
        val epgResult = runCatching { IptvRepository.epg(context) }
        main.post {
            if (!alive) return@post
            result.onSuccess {
                channels = it
                epg = epgResult.getOrDefault(emptyList())
                when {
                    !app.x3pro.iptv.StalkerClient.configured(context) &&
                        app.x3pro.settings.AppSettings.iptvPlaylistUrl(context).isBlank() ->
                        setStatus(context.getString(R.string.car_iptv_need_playlist))
                    it.isEmpty() -> setStatus(context.getString(R.string.car_iptv_no_channels))
                    else -> {
                        val lastGroup = IptvRepository.lastGroup(context)
                        if (lastGroup.isNotBlank() && (lastGroup == context.getString(R.string.car_iptv_favorites) ||
                            lastGroup == context.getString(R.string.car_iptv_recents) ||
                            channels.any { c -> c.group == lastGroup })) {
                            showChannels(lastGroup)
                        } else {
                            showGroups()
                        }
                    }
                }
            }.onFailure { setStatus(context.getString(R.string.car_iptv_load_failed, it.message ?: "")) }
        }
    }.start()

    return RadioContent(root, back = {
        when {
            fullscreen -> { setFullscreen(false); true }
            onBack != null -> { onBack?.invoke(); true }
            else -> false
        }
    }) {
        alive = false
        stopPlayer()
        audio.stop()
        icons.shutdown()
    }
}
