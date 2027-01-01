package app.x3pro.video

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import app.x3pro.net.HttpGet
import app.x3pro.settings.KeystoreCrypto
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local-only Pixabay wallpaper collection for the dashboard (v1.3.3).
 *
 * Ten horizontal photos are downloaded from the official Pixabay API and
 * stored under filesDir/pixabay_active, then rotated offline (no network
 * needed to change the wallpaper). A new batch is only activated when all
 * ten images validate, so a failed download always keeps the current
 * collection and the home screen is never left without a background.
 *
 * Privacy/rate limits: the API key is typed by the owner in settings and
 * never committed; refreshes are attempted at most once per 24 h and only
 * over Wi-Fi. The downloaded files stay on the phone -- they are never
 * hotlinked or uploaded anywhere.
 */
object DynamicWallpaper {
    const val ENABLE_KEY = "car_dynamic_wallpaper_enabled"
    const val ROTATE_KEY = "car_dynamic_wallpaper_rotate"
    const val INTERVAL_MIN_KEY = "car_dynamic_wallpaper_interval_min"
    const val CATEGORY_KEY = "car_dynamic_wallpaper_category"
    const val OVERLAY_KEY = "car_dynamic_wallpaper_overlay"
    const val API_KEY_KEY = "pixabay_api_key"
    const val STATUS_KEY = "car_dynamic_wallpaper_status"
    const val INDEX_KEY = "car_dynamic_wallpaper_index"
    const val LAST_ROTATE_KEY = "car_dynamic_wallpaper_last_rotate"
    const val LAST_SUCCESS_KEY = "car_dynamic_wallpaper_last_success"

    const val COLLECTION_SIZE = 10
    const val DEFAULT_ROTATION_MIN = 15
    const val DEFAULT_OVERLAY = 40
    /** Daily refresh + Pixabay caching: one refresh per 24 h per category. */
    const val API_REFRESH_MS = 24L * 60 * 60 * 1000
    /** Results requested per API page (max 200; Pixabay serves 1280px previews regardless). */
    const val PAGE_SIZE = 100
    /** Pages scanned per refresh while hunting dashboard-wide photos (cap: 600 hits). */
    const val MAX_PAGES = 6
    private const val TICK_MS = 60_000L

    data class Manifest(val category: String, val images: List<File>, val updatedAt: Long)

    // Test seams; production paths override these in startLifecycle().
    // accept = null: images are binary, not JSON (default header would break some CDNs).
    // followRedirects = true: Pixabay's CDN hands off image downloads through
    //   redirects; refusing them made every refresh fail with an empty body.
    internal var download: (String) -> ByteArray = { url ->
        HttpGet.bytes(url, 8_000, 20_000, 12 * 1024 * 1024, null, followRedirects = true)
    }
    internal var validate: (File) -> Unit = { file -> defaultValidate(file) }
    internal var wifiGate: () -> Boolean = { false }
    internal var notifyChanged: () -> Unit = {}
    internal fun defaultValidate(file: File) {
        require(file.length() > 20 * 1024) { "Downloaded wallpaper is too small" }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        // Aspect-only: Pixabay serves every download as a 1280px preview, so an
        // absolute width floor would reject 100% of images.
        require(isWideAspect(opts.outWidth, opts.outHeight)) { "Pixabay image is not suitable for the dashboard" }
    }

    private val refreshing = AtomicBoolean(false)
    private var seamsWired = false
    private var tickHandler: Handler? = null
    private var tickRunnable: Runnable? = null
    private var lastTickContext: Context? = null

    // --- preference reads ---
    fun enabled(context: Context) = prefs(context).getBoolean(ENABLE_KEY, false)
    fun rotateEnabled(context: Context) = prefs(context).getBoolean(ROTATE_KEY, true)
    fun category(context: Context) = prefs(context).getString(CATEGORY_KEY, "automotive") ?: "automotive"
    fun overlayPercent(context: Context) = prefs(context).getInt(OVERLAY_KEY, DEFAULT_OVERLAY).coerceIn(0, 85)
    fun rotationIntervalMinutes(context: Context): Int =
        prefs(context).getString(INTERVAL_MIN_KEY, DEFAULT_ROTATION_MIN.toString())?.toIntOrNull()
            ?.coerceIn(1, 24 * 60) ?: DEFAULT_ROTATION_MIN

    fun apiKey(context: Context): String = prefs(context).getString(API_KEY_KEY, "")?.let { stored ->
        val plain = KeystoreCrypto.decrypt(stored)
        // Migrate legacy plaintext to encrypted storage on first read.
        if (plain.isNotEmpty() && !KeystoreCrypto.isEncrypted(stored)) {
            prefs(context).edit().putString(API_KEY_KEY, KeystoreCrypto.encrypt(plain)).apply()
        }
        plain.trim()
    } ?: ""
    fun setApiKey(context: Context, key: String) {
        val trimmed = key.trim()
        val edit = prefs(context).edit().putString(API_KEY_KEY, KeystoreCrypto.encrypt(trimmed))
        // A stored key makes the old "required" status stale.
        if (trimmed.isNotEmpty()) edit.remove(STATUS_KEY)
        edit.apply()
    }
    fun clearApiKey(context: Context) = prefs(context).edit().remove(API_KEY_KEY).remove(STATUS_KEY).apply()

    fun lastStatus(context: Context): String? = prefs(context).getString(STATUS_KEY, null)

    fun lastSuccessAt(context: Context) = prefs(context).getLong(LAST_SUCCESS_KEY, 0)

    fun setStatus(context: Context, status: String) {
        prefs(context).edit().putString(STATUS_KEY, status).apply()
    }

    // --- lifecycle (called from X3ProApplication / BootReceiver) ---
    fun startLifecycle(context: Context) {
        val app = context.applicationContext
        // Wire the production seams exactly once (tests may override them).
        if (!seamsWired) {
        wifiGate = { wifiOnly(app) }
        notifyChanged = { CarHomePresentation.notifyBackgroundChanged() }
        seamsWired = true
        }
        // Handler is created lazily: object-init must not touch the main looper.
        val handler = tickHandler ?: Handler(Looper.getMainLooper()).also { h ->
            tickHandler = h
            val tick = object : Runnable {
                override fun run() {
                    lastTickContext?.let { ctx -> rotateIfDue(ctx) }
                    h.postDelayed(this, TICK_MS)
                }
            }
            tickRunnable = tick
            h.post(tick)
        }
        lastTickContext = app
        if (!enabled(app)) return
        ensureCollection(app)
        rotateIfDue(app)
    }

    /** Stops the process-wide rotation tick (feature disabled). Idempotent. */
    fun stopLifecycle() = stopTick()

    private fun stopTick() {
        val h = tickHandler ?: return
        tickRunnable?.let { h.removeCallbacks(it) }
        // Null these so a later startLifecycle() re-creates and re-posts the
        // tick (the old handler without a posted runnable never resumed).
        tickRunnable = null
        tickHandler = null
    }

    /** Custom wallpaper wins; dynamic collection is only used when dynamic wallpapers are on. */
    fun activeBackgroundFile(context: Context): File? =
        customFile(context).takeIf { it.exists() && it.length() > 0 }
            ?: if (enabled(context)) currentFile(context) else null

    fun currentFile(context: Context): File? {
        val manifest = readManifest(activeDir(context)) ?: return null
        if (!validCollection(manifest)) return null
        val idx = prefs(context).getInt(INDEX_KEY, 0).coerceIn(0, COLLECTION_SIZE - 1)
        return manifest.images[idx].takeIf { it.isFile && it.length() > 0 }
    }

    fun rotateIfDue(context: Context) {
        if (!enabled(context) || !rotateEnabled(context)) return
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        val interval = rotationIntervalMinutes(context) * 60_000L
        if (now - prefs.getLong(LAST_ROTATE_KEY, 0) < interval) return
        val manifest = readManifest(activeDir(context)) ?: return
        if (!validCollection(manifest)) return
        val next = nextIndex(manifest.images.size, prefs.getInt(INDEX_KEY, 0))
        prefs.edit().putInt(INDEX_KEY, next).putLong(LAST_ROTATE_KEY, now).apply()
        notifyChanged()
    }

    fun showPrevious(context: Context) = step(context, -1)
    fun showNext(context: Context) = step(context, 1)

    fun step(context: Context, delta: Int) {
        if (!enabled(context)) return
        val manifest = readManifest(activeDir(context)) ?: return
        if (!validCollection(manifest)) return
        val prefs = prefs(context)
        val next = if (delta >= 0) nextIndex(manifest.images.size, prefs.getInt(INDEX_KEY, 0))
        else previousIndex(manifest.images.size, prefs.getInt(INDEX_KEY, 0))
        prefs.edit().putInt(INDEX_KEY, next).putLong(LAST_ROTATE_KEY, System.currentTimeMillis()).apply()
        notifyChanged()
    }

    /**
     * Manual refresh is allowed anytime; automatic refresh waits 24 h.
     *
     * [allowMobile] lets an explicit "Refresh Now" tap proceed on cellular
     * (the owner asked for it now); automatic refreshes stay Wi-Fi-only so
     * the daily cycle can't drain data. The status row always carries the
     * actual failure reason so a failed refresh is diagnosable from the UI
     * without pulling a logcat.
     */
    fun refresh(context: Context, force: Boolean, allowMobile: Boolean = false, onDone: (Boolean) -> Unit = {}) {
        if (!enabled(context)) {
            setStatus(context, "Turn on dynamic wallpapers first")
            mainHandler().post { onDone(false) }
            return
        }
        if (!refreshing.compareAndSet(false, true)) {
            setStatus(context, "Refresh already running")
            mainHandler().post { onDone(false) }
            return
        }
        if (!wifiGate() && !allowMobile) {
            refreshing.set(false)
            setStatus(context, "Auto-refresh needs Wi-Fi; tap Refresh Now to force")
            mainHandler().post { onDone(false) }
            return
        }
        val key = apiKey(context)
        if (key.isBlank()) {
            refreshing.set(false)
            setStatus(context, "Pixabay API key required")
            mainHandler().post { onDone(false) }
            return
        }
        if (!force && !shouldRefresh(prefs(context).getLong(LAST_SUCCESS_KEY, 0), System.currentTimeMillis(), false)) {
            refreshing.set(false)
            setStatus(context, "Pixabay collection is already fresh")
            mainHandler().post { onDone(true) }
            return
        }
        Thread {
            val result = runCatching { downloadCollection(context, key) }
            refreshing.set(false)
            val ok = result.isSuccess
            val detail = result.exceptionOrNull()?.let { describeError(it) }
            mainHandler().post {
                if (!ok && detail != null) setStatus(context, detail)
                onDone(ok)
            }
        }.start()
    }

    /** Turns an exception into a one-line user-facing reason for the status row. */
    internal fun describeError(t: Throwable): String {
        val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
        return when {
            msg.contains("HTTP 400", true) -> "Pixabay rejected the request (HTTP 400)"
            msg.contains("HTTP 401", true) || msg.contains("HTTP 403", true) ->
                "Pixabay key invalid or unauthorized ($msg)"
            msg.contains("HTTP 429", true) -> "Pixabay rate limit reached; try again later"
            msg.contains("HTTP", true) -> "Pixabay server returned $msg"
            msg.contains("timed out", true) || t is java.net.SocketTimeoutException ->
                "Pixabay timed out; check your connection"
            t is java.net.UnknownHostException -> "No network to reach pixabay.com"
            msg.contains("usable images", true) -> "Pixabay returned too few images ($msg)"
            msg.contains("too small", true) -> "Downloaded wallpaper was too small"
            msg.contains("not suitable", true) -> "Pixabay image not wide enough for the dashboard"
            else -> "Refresh failed: $msg"
        }
    }

    /** Downloads the [urls] and swaps the active collection atomically; testable without Context. */
    internal fun downloadCollectionInternal(baseDir: File, urls: List<String>, category: String): Boolean {
        require(urls.size == COLLECTION_SIZE) { "Pixabay returned ${urls.size} usable images" }
        val staging = File(baseDir, "pixabay_staging")
        staging.deleteRecursively()
        staging.mkdirs()
        urls.forEachIndexed { i, url ->
            val file = File(staging, "wallpaper_$i.jpg")
            file.writeBytes(download(url))
            validate(file)
        }
        val active = File(baseDir, "pixabay_active")
        val backup = File(baseDir, "pixabay_backup")
        backup.deleteRecursively()
        // Crash-safe promotion (the old version deleted `active` before the
        // backup was in place, so a kill in that window lost both). The
        // incoming set becomes `backup` via one rename; the old active dir is
        // moved aside and deleted, and a failed activation restores `backup`.
        require(staging.renameTo(backup)) { "Could not stage Pixabay collection" }
        if (active.exists() &&
            (!active.renameTo(File(baseDir, "pixabay_old")) ||
                !File(baseDir, "pixabay_old").deleteRecursively())
        ) {
            backup.renameTo(active)
            error("Could not activate Pixabay collection")
        }
        require(backup.renameTo(active)) { "Could not activate Pixabay collection" }
        val activeFiles = active.listFiles().orEmpty().filter { it.name.startsWith("wallpaper_") && it.name.endsWith(".jpg") }
            .sortedBy { it.name }
        writeManifest(active, Manifest(category, activeFiles, System.currentTimeMillis()))
        staging.deleteRecursively()
        return true
    }

    internal fun shouldRefresh(lastSuccess: Long, now: Long, force: Boolean): Boolean =
        force || lastSuccess <= 0L || now - lastSuccess >= API_REFRESH_MS

    /** Advances one step and never lands on the current image. */
    internal fun nextIndex(count: Int, current: Int): Int {
        require(count > 1) { "collection needs at least two images" }
        return (current.coerceIn(0, count - 1) + 1) % count
    }

    internal fun previousIndex(count: Int, current: Int): Int {
        require(count > 1) { "collection needs at least two images" }
        return (current.coerceIn(0, count - 1) - 1 + count) % count
    }

    internal fun parseHitUrls(json: String, count: Int = COLLECTION_SIZE): List<String> {
        val hits = JSONObject(json).optJSONArray("hits") ?: error("Pixabay response has no hits")
        return (0 until hits.length()).map { hits.getJSONObject(it).optString("largeImageURL") }
            .filter { it.startsWith("https://") }.distinct().take(count)
    }

    /**
     * Keeps only hits whose *true* aspect (API metadata, not the 1280px
     * preview) is dashboard-wide (~2:1+). Returns them in API order.
     */
    internal fun wideHitUrls(json: String): List<String> {
        val hits = JSONObject(json).optJSONArray("hits") ?: error("Pixabay response has no hits")
        val urls = mutableListOf<String>()
        for (i in 0 until hits.length()) {
            val hit = hits.getJSONObject(i)
            val url = hit.optString("largeImageURL")
            if (!url.startsWith("https://")) continue
            val w = hit.optInt("imageWidth")
            val h = hit.optInt("imageHeight")
            if (w > 0 && h > 0 && isWideAspect(w, h)) urls += url
        }
        return urls.distinct()
    }

    internal fun isWideImage(width: Int, height: Int) = width >= 1600 && width >= height * 2

    /** Aspect-only shape gate: downloads are 1280px previews, so no absolute floor. */
    internal fun isWideAspect(width: Int, height: Int) = width >= height * 2

    internal fun manifestText(category: String, images: List<String>, updatedAt: Long): String = buildString {
        appendLine("X3PRO_PIXABAY_V1")
        appendLine(category)
        appendLine(updatedAt)
        images.forEach { appendLine("image=$it") }
    }

    internal fun manifestImages(text: String): List<String> =
        text.lines().filter { it.startsWith("image=") }.map { it.removePrefix("image=") }

    internal fun validManifest(text: String): Boolean = runCatching {
        val lines = text.lines()
        require(lines.getOrNull(0) == "X3PRO_PIXABAY_V1")
        val names = lines.drop(3).filter { it.startsWith("image=") }.map { it.removePrefix("image=") }
        names.size == COLLECTION_SIZE && names.distinct().size == COLLECTION_SIZE
    }.getOrDefault(false)

    /** Download only over Wi-Fi (or any non-metered network) by default. */
    internal fun wifiOnly(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    // --- private ---
    private fun downloadCollection(context: Context, key: String) {
        setStatus(context, "Downloading Pixabay wallpapers…")
        val cat = category(context)
        val urls = collectWideUrls(context, key, cat)
        require(urls.size == COLLECTION_SIZE) {
            "Pixabay returned ${urls.size} dashboard-shaped images in the first $MAX_PAGES pages"
        }
        downloadCollectionInternal(context.filesDir, urls, cat)
        prefs(context).edit().putLong(LAST_SUCCESS_KEY, System.currentTimeMillis())
            .putInt(INDEX_KEY, 0).putLong(LAST_ROTATE_KEY, System.currentTimeMillis()).apply()
        setStatus(context, "Pixabay wallpapers updated")
        notifyChanged()
    }

    /**
     * Pages through the search results until [COLLECTION_SIZE] hits whose true
     * aspect is dashboard-wide (~2:1+) are found. Most results are 3:2 and
     * would leave bars on the 1920x720 screen, so they are skipped here
     * instead of failing validation after download.
     */
    private fun collectWideUrls(context: Context, key: String, category: String): List<String> {
        val urls = mutableListOf<String>()
        var page = 1
        while (urls.size < COLLECTION_SIZE && page <= MAX_PAGES) {
            val json = HttpGet.text(apiUrl(category, key, page), 8_000, 15_000, 256 * 1024, followRedirects = true)
            for (url in wideHitUrls(json)) {
                if (url !in urls) urls += url
                if (urls.size == COLLECTION_SIZE) break
            }
            page++
        }
        return urls
    }

    private fun ensureCollection(context: Context) {
        val manifest = readManifest(activeDir(context))
        if (manifest == null || !validCollection(manifest)) {
            // First run: fetch only when on Wi-Fi with a key, so the dashboard
            // still works offline with the custom photo or the theme color.
            if (apiKey(context).isNotBlank() && wifiGate()) refresh(context, force = true)
            return
        }
        if (shouldRefresh(prefs(context).getLong(LAST_SUCCESS_KEY, 0), System.currentTimeMillis(), false)) {
            refresh(context, force = false)
        }
    }

    private fun apiUrl(category: String, key: String, page: Int = 1): String =
        "https://pixabay.com/api/?key=${URLEncoder.encode(key, "UTF-8")}&q=${URLEncoder.encode(category, "UTF-8")}" +
            "&image_type=photo&orientation=horizontal&per_page=$PAGE_SIZE&page=$page&safesearch=true&order=popular"

    private fun validCollection(manifest: Manifest): Boolean =
        manifest.images.size == COLLECTION_SIZE && manifest.images.map { it.name }.distinct().size == COLLECTION_SIZE

    private fun readManifest(dir: File): Manifest? = runCatching {
        val file = File(dir, "manifest.txt")
        if (!file.isFile) return null
        val lines = file.readText().lines()
        require(lines.getOrNull(0) == "X3PRO_PIXABAY_V1")
        Manifest(
            lines.getOrNull(1).orEmpty(),
            lines.drop(3).filter { it.startsWith("image=") }.map { File(dir, it.removePrefix("image=")) },
            lines.getOrNull(2)?.toLongOrNull() ?: 0L,
        )
    }.getOrNull()

    private fun writeManifest(dir: File, manifest: Manifest) {
        val tmp = File(dir, "manifest.tmp")
        tmp.writeText(manifestText(manifest.category, manifest.images.map { it.name }, manifest.updatedAt))
        File(dir, "manifest.txt").delete()
        require(tmp.renameTo(File(dir, "manifest.txt"))) { "Could not save wallpaper manifest" }
    }

    private fun customFile(context: Context) = CarHomePresentation.backgroundFile(context)
    private fun activeDir(context: Context) = File(context.applicationContext.filesDir, "pixabay_active")
    private fun prefs(context: Context) = app.x3pro.ui.prefs(context)
    private fun mainHandler() = Handler(Looper.getMainLooper())
}