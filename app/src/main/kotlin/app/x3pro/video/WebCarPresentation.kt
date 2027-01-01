package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import org.json.JSONObject

/** YouTube's touch-first mobile site; the desktop site is unusable at car-screen density. */
const val YOUTUBE_URL = "https://m.youtube.com/"
const val YOUTUBE_MUSIC_URL = "https://music.youtube.com/"

/**
 * Keeps the YouTube Music WebView & audio router alive when the user navigates
 * back to the car home screen, so music keeps playing in the background and
 * can be controlled from [CarHomePresentation]'s mini-player mediaBar.
 *
 * Same pattern as [YouTubeMusicHolder] in the reference (LUN-Gx3pro): the
 * WebView is reparented onto a hidden host view on the home screen instead of
 * being destroyed, because Chromium pauses its audio pipeline when a WebView
 * detaches from any window.
 */
object YouTubeMusicHolder {
    private var webView: WebView? = null
    private var audio: CarAudioRouter? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var title: String? = null
        private set
    @Volatile var artist: String? = null
        private set
    @Volatile var isPlaying: Boolean = false
        private set
    @Volatile var progressFraction: Float = -1f
        private set
    @Volatile private var hasSession: Boolean = false
    @Volatile private var resumeAfterDetach: Boolean = false

    fun isActive(): Boolean = webView != null && (isPlaying || hasSession)

    fun attachOrCreate(
        context: Context,
        createWebView: (Context) -> WebView,
    ): Pair<WebView, Boolean> {
        val existing = webView
        if (existing != null) {
            (existing.context as? MutableContextWrapper)?.baseContext = context
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing.alpha = 1f
            existing.translationX = 0f
            existing.visibility = View.VISIBLE
            existing.onResume()
            existing.resumeTimers()
            audio?.start()
            return existing to true
        }
        val wrappedCtx = MutableContextWrapper(context)
        val created = createWebView(wrappedCtx)
        webView = created
        audio = CarAudioRouter(context.applicationContext).also { it.start() }
        return created to false
    }

    fun detachOnly() {
        resumeAfterDetach = isPlaying
        (webView?.parent as? ViewGroup)?.removeView(webView)
        webView?.let { w ->
            (w.context as? MutableContextWrapper)?.baseContext = w.context.applicationContext
        }
        refreshState()
    }

    /**
     * Attaches the live YouTube Music WebView to a hidden host inside
     * [CarHomePresentation] so Chromium keeps its audio pipeline & JS timers
     * running instead of pausing on window detach.
     */
    fun attachBackgroundHost(container: FrameLayout) {
        val w = webView ?: return
        if (!hasSession && !isPlaying) return
        (w.context as? MutableContextWrapper)?.baseContext = container.context
        (w.parent as? ViewGroup)?.removeView(w)
        w.alpha = 1f
        w.translationX = 0f
        w.visibility = View.VISIBLE
        w.isClickable = false
        w.isFocusable = false
        container.addView(
            w,
            0,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        w.onResume()
        w.resumeTimers()
        audio?.start()
        if (resumeAfterDetach || isPlaying) {
            resumeAfterDetach = false
            mainHandler.postDelayed({
                w.evaluateJavascript(
                    "(function(){var v=document.querySelector('video,audio');if(v&&v.paused)v.play();})();",
                    null
                )
                refreshState()
            }, 150L)
        }
    }

    fun refreshState() {
        val w = webView ?: return
        mainHandler.post {
            val current = webView ?: return@post
            val js = """
                (function(){
                  var v = document.querySelector('video, audio');
                  var playing = v ? (!v.paused && !v.ended) : false;
                  var ms = navigator.mediaSession && navigator.mediaSession.metadata;
                  var t = (ms && ms.title) ? ms.title : '';
                  var a = (ms && ms.artist) ? ms.artist : '';
                  if (!t) {
                    var el = document.querySelector('ytmusic-player-bar .title');
                    if (el) t = el.textContent || '';
                  }
                  if (!a) {
                    var by = document.querySelector('ytmusic-player-bar .byline');
                    if (by) a = by.textContent || '';
                  }
                  if (!t && document.title && document.title !== 'YouTube Music') {
                    t = document.title.replace(/ - YouTube Music$/i, '');
                  }
                  var prog = (v && v.duration && isFinite(v.duration) && v.duration > 0) ? (v.currentTime / v.duration) : -1;
                  return JSON.stringify({p: playing, t: (t || '').trim(), a: (a || '').trim(), pr: prog});
                })();
            """.trimIndent()
            runCatching {
                current.evaluateJavascript(js) { raw ->
                    if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
                    runCatching {
                        // evaluateJavascript returns a JSON-encoded string literal
                        val unescaped = if (raw.startsWith("\"")) JSONObject("{\"v\":$raw}").getString("v") else raw
                        val obj = JSONObject(unescaped)
                        val p = obj.optBoolean("p", false)
                        val t = obj.optString("t", "").trim()
                        val a = obj.optString("a", "").trim()
                        val pr = obj.optDouble("pr", -1.0).toFloat()
                        isPlaying = p
                        progressFraction = if (pr in 0f..1f) pr else -1f
                        if (t.isNotBlank()) title = t
                        if (a.isNotBlank()) artist = a
                        if (p || t.isNotBlank()) hasSession = true
                    }
                }
            }
        }
    }

    fun togglePlayPause() {
        val w = webView ?: return
        mainHandler.post {
            val js = """
                (function(){
                  var btn = document.querySelector('#play-pause-button, ytmusic-player-bar .play-pause-button');
                  if (btn) { btn.click(); return true; }
                  var v = document.querySelector('video, audio');
                  if (v) { if (v.paused) v.play(); else v.pause(); return true; }
                  return false;
                })();
            """.trimIndent()
            // Only flip the optimistic state when the page actually had a
            // play/pause target; otherwise wait for refreshState() (BUG-036).
            w.evaluateJavascript(js) { r -> if (r == "true") isPlaying = !isPlaying }
            mainHandler.postDelayed({ refreshState() }, 350L)
        }
    }

    fun nextTrack() {
        val w = webView ?: return
        mainHandler.post {
            val js = """
                (function(){
                  var btn = document.querySelector('.next-button, ytmusic-player-bar [aria-label*="Next"], ytmusic-player-bar [aria-label*="التالي"]');
                  if (btn) btn.click();
                })();
            """.trimIndent()
            w.evaluateJavascript(js, null)
            mainHandler.postDelayed({ refreshState() }, 500L)
        }
    }

    fun prevTrack() {
        val w = webView ?: return
        mainHandler.post {
            val js = """
                (function(){
                  var btn = document.querySelector('.previous-button, ytmusic-player-bar [aria-label*="Previous"], ytmusic-player-bar [aria-label*="السابق"]');
                  if (btn) btn.click();
                })();
            """.trimIndent()
            w.evaluateJavascript(js, null)
            mainHandler.postDelayed({ refreshState() }, 500L)
        }
    }

    fun pause() {
        val w = webView ?: return
        mainHandler.post {
            w.evaluateJavascript("(function(){var v=document.querySelector('video,audio');if(v&&!v.paused)v.pause();})();", null)
            isPlaying = false
        }
    }

    fun stop() {
        mainHandler.post {
            audio?.stop()
            audio = null
            webView?.let { w ->
                runCatching {
                    w.evaluateJavascript("(function(){var v=document.querySelector('video,audio');if(v)v.pause();})();", null)
                    w.stopLoading()
                    w.loadUrl("about:blank")
                    (w.parent as? ViewGroup)?.removeView(w)
                    w.destroy()
                }
            }
            webView = null
            title = null
            artist = null
            isPlaying = false
            progressFraction = -1f
            hasSession = false
        }
    }
}

/**
 * Car-side web app (YouTube, via its mobile site) in our own WebView.
 *
 * Why a WebView instead of launching the real YouTube app onto the car
 * display: the car display is a private VirtualDisplay owned by X3Pro,
 * and stock Android only lets a normal app put ITS OWN content there --
 * another app's activity needs allowEmbedded or a trusted display (system
 * permission), which is what Android Auto's privileged gearhead has and we
 * don't. A WebView is our own content, so it renders here exactly like the
 * home screen does, with no phone-screen mirroring involved.
 */
class WebCarPresentation(
    context: Context,
    display: Display,
    private val url: String,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private var content: WebCarContent? = null

    override fun onNavBack(): Boolean = content?.back?.invoke() ?: false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Car windows get the system language otherwise -- see AppLanguage.uiContext.
        val context = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        val built = buildWebContent(context, url)
        content = built
        setContentView(app.x3pro.i18n.AppLanguage.directed(built.root, context))
    }

    override fun onStop() {
        content?.destroy()
        content = null
        super.onStop()
    }
}

class WebCarContent(
    val root: View,
    val webView: WebView,
    private val audio: CarAudioRouter? = null,
    private val keepAliveInBackground: Boolean = false,
    /** Leave full-screen video, else WebView history; false at the first page. */
    val back: () -> Boolean = { false },
) {
    fun destroy() {
        if (keepAliveInBackground) {
            YouTubeMusicHolder.detachOnly()
            return
        }
        audio?.stop()
        webView.stopLoading()
        webView.loadUrl("about:blank")
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }
}

/**
 * Builds the web screen as a plain view tree, shared by [WebCarPresentation]
 * (the car) and [app.x3pro.aa.AaPreviewActivity] (on-phone preview),
 * same pattern as [buildHomeContent].
 *
 * Layout: the WebView fills the screen; Home/Back are the car nav bar's
 * (see [CarScreenPresentation]), which [WebCarContent.back] drives.
 */
@SuppressLint("SetJavaScriptEnabled")
fun buildWebContent(context: Context, url: String): WebCarContent {
    val isYouTubeMusic = url.startsWith(YOUTUBE_MUSIC_URL)
    val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }

    var fullscreenView: View? = null
    var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    lateinit var web: WebView
    lateinit var keyboard: CarKeyboard

    val chrome = object : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            fullscreenView?.let { root.removeView(it) }
            fullscreenView = view
            fullscreenCallback = callback
            root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val resources = request.resources
            if (resources.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) {
                request.grant(arrayOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID))
            } else {
                super.onPermissionRequest(request)
            }
        }

        override fun onHideCustomView() {
            fullscreenView?.let { root.removeView(it) }
            fullscreenView = null
            fullscreenCallback?.onCustomViewHidden()
            fullscreenCallback = null
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            val host = android.net.Uri.parse(origin).host?.lowercase().orEmpty()
            val granted = (host == "maps.google.com" || host.startsWith("maps.google.")) && (
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            )
            callback.invoke(origin, granted, false)
        }
    }

    fun configureWebView(target: WebView, kb: CarKeyboard, loadInitialUrl: Boolean) {
        target.webChromeClient = chrome
        target.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: return true
                val host = uri.host?.lowercase() ?: return true
                val isYouTubeHost = host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be"
                // The keyboard's JavascriptInterface is exposed to page scripts.
                // Keep top-level navigation on HTTPS YouTube origins only; do not
                // let a link move this privileged WebView onto arbitrary websites.
                return scheme != "https" || !isYouTubeHost
            }

            override fun onPageFinished(view: WebView, finishedUrl: String?) {
                kb.onPageFinished()
                // Cookies are written to disk lazily; flush so a sign-in made on
                // the phone side (YouTubeAccountActivity) and anything set here
                // survive the app being killed.
                CookieManager.getInstance().flush()
                if (isYouTubeMusic) YouTubeMusicHolder.refreshState()
            }
        }
        target.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            if (isYouTubeMusic) textZoom = 90
        }
        // Persist cookies so the site's consent/region prompts are answered once.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(target, true)
        }
        kb.install()
        if (loadInitialUrl) target.loadUrl(url)
    }

    val reused: Boolean
    if (isYouTubeMusic) {
        // Reuse the live WebView when re-opening, and pause nothing: the
        // holder owns the audio router for the whole background session.
        val pair = YouTubeMusicHolder.attachOrCreate(context) { appCtx -> WebView(appCtx) }
        web = pair.first
        reused = pair.second
    } else {
        web = WebView(context)
        reused = false
    }

    if (reused) {
        web.alpha = 1f
        web.translationX = 0f
        web.isClickable = true
        web.isFocusable = true
        web.post {
            web.onResume()
            web.resumeTimers()
            web.requestLayout()
            web.invalidate()
            web.evaluateJavascript("window.dispatchEvent(new Event('resize'));", null)
        }
    }
    keyboard = CarKeyboard(context, web)
    configureWebView(web, keyboard, loadInitialUrl = !reused)

    val webArea = FrameLayout(context)
    webArea.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    webArea.addView(keyboard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    root.addView(webArea, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    // Same keep-frames-flowing ticker as the home screen: a paused video or
    // idle page produces no new frames, and the car gives up when they stop.
    addFrameTicker(root, Color.BLACK)
    if (isYouTubeMusic) {
        // Poll the hidden player so the home mini-player and the site stay in sync.
        val ytPollHandler = Handler(Looper.getMainLooper())
        val ytPoll = object : Runnable {
            override fun run() {
                YouTubeMusicHolder.refreshState()
                ytPollHandler.postDelayed(this, 1200L)
            }
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { ytPollHandler.post(ytPoll) }
            override fun onViewDetachedFromWindow(v: View) { ytPollHandler.removeCallbacks(ytPoll) }
        })
    }

    val audio: CarAudioRouter? = if (isYouTubeMusic) {
        null // managed by YouTubeMusicHolder
    } else {
        // Steer the page's audio to the car's Bluetooth, like Android Auto's.
        CarAudioRouter(context).also { router ->
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { router.start() }
                override fun onViewDetachedFromWindow(v: View) { router.stop() }
            })
        }
    }

    return WebCarContent(root, web, audio, keepAliveInBackground = isYouTubeMusic) {
        when {
            fullscreenView != null -> { chrome.onHideCustomView(); true }
            web.canGoBack() -> { web.goBack(); true }
            else -> false
        }
    }
}