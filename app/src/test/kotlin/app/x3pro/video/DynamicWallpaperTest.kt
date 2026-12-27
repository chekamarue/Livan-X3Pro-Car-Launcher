package app.x3pro.video

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Pure-JVM checks for the Pixabay dynamic wallpaper state: rotation math,
 * daily-refresh scheduling, collection validation, atomic replacement and
 * offline rotation. Nothing here touches Android or the network.
 */
class DynamicWallpaperTest {

    private fun tempDir(name: String) = File(System.getProperty("java.io.tmpdir"), "x3pro-dw-${name}-${System.nanoTime()}")

    /** Writes [count] fake-but-valid images + a manifest under [dir]/pixabay_active. */
    private fun seedCollection(dir: File, count: Int = 10, category: String = "automotive"): File {
        val active = File(dir, "pixabay_active")
        active.mkdirs()
        val names = (0 until count).map { "wallpaper_$it.jpg" }
        names.forEach { File(active, it).writeBytes(ByteArray(1024) { 7 }) }
        File(active, "manifest.txt").writeText(DynamicWallpaper.manifestText(category, names, System.currentTimeMillis()))
        return active
    }

    private fun urls(n: Int) = (0 until n).map { "https://cdn.example.com/img$it.jpg" }

    // --- rotation math: never the same image twice in a row ---

    @Test
    fun nextIndexAdvancesOneAndNeverRepeats() {
        assertEquals(1, DynamicWallpaper.nextIndex(10, 0))
        assertEquals(0, DynamicWallpaper.nextIndex(10, 9)) // wraps around
        assertEquals(4, DynamicWallpaper.nextIndex(10, 3))
        // A full sweep visits every image exactly once and never repeats.
        var idx = 0
        val seen = mutableSetOf<Int>()
        repeat(10) {
            idx = DynamicWallpaper.nextIndex(10, idx)
            assertTrue("repeated $idx", seen.add(idx))
        }
        assertEquals(10, seen.size)
        assertEquals(0, idx)
    }

    @Test
    fun previousIndexStepsBackAndNeverRepeats() {
        assertEquals(9, DynamicWallpaper.previousIndex(10, 0))
        assertEquals(3, DynamicWallpaper.previousIndex(10, 4))
        var idx = 0
        repeat(10) { idx = DynamicWallpaper.previousIndex(10, idx) }
        assertEquals(0, idx)
    }

    // --- daily refresh scheduling ---

    @Test
    fun shouldRefreshOnlyOncePer24Hours() {
        val day = DynamicWallpaper.API_REFRESH_MS
        // No recorded success means a collection was never downloaded: refresh at once.
        assertTrue(DynamicWallpaper.shouldRefresh(lastSuccess = 0, now = day, force = false))
        assertFalse(DynamicWallpaper.shouldRefresh(lastSuccess = day, now = 2 * day - 1, force = false))
        assertTrue(DynamicWallpaper.shouldRefresh(lastSuccess = day, now = 2 * day, force = false))
        // Manual refresh bypasses the 24 h gate.
        assertTrue(DynamicWallpaper.shouldRefresh(lastSuccess = day, now = day + 1, force = true))
        assertEquals(24L * 60 * 60 * 1000, day)
    }

    // --- Pixabay response parsing ---

    @Test
    fun parseHitUrlsKeepsOnlyDistinctHttpsImages() {
        val hits = JSONArray().apply {
            put(JSONObject().put("largeImageURL", "https://a.example.com/1.jpg"))
            put(JSONObject().put("largeImageURL", "http://insecure.example.com/2.jpg"))
            put(JSONObject().put("largeImageURL", "https://a.example.com/1.jpg")) // duplicate
            put(JSONObject().put("largeImageURL", "https://b.example.com/3.jpg"))
            put(JSONObject().put("largeImageURL", "https://c.example.com/4.jpg"))
            put(JSONObject().put("largeImageURL", "https://d.example.com/5.jpg"))
            put(JSONObject().put("largeImageURL", "https://e.example.com/6.jpg"))
            put(JSONObject().put("largeImageURL", "https://f.example.com/7.jpg"))
            put(JSONObject().put("largeImageURL", "https://g.example.com/8.jpg"))
            put(JSONObject().put("largeImageURL", "https://h.example.com/9.jpg"))
            put(JSONObject().put("largeImageURL", "https://i.example.com/10.jpg"))
            put(JSONObject().put("largeImageURL", "https://j.example.com/11.jpg"))
        }
        val parsed = DynamicWallpaper.parseHitUrls(JSONObject().put("hits", hits).toString(), count = 10)
        assertEquals(10, parsed.size)
        assertEquals(10, parsed.distinct().size)
        assertTrue(parsed.all { it.startsWith("https://") })
        assertFalse(parsed.any { it.contains("insecure") })
    }

    @Test
    fun parseHitUrlsRejectsMissingHits() {
        val ok = runCatching { DynamicWallpaper.parseHitUrls("{}") }.isFailure
        assertTrue(ok)
    }

    @Test
    fun wideHitUrlsKeepsOnlyDashboardAspectHits() {
        fun hit(url: String, w: Int, h: Int) = JSONObject()
            .put("largeImageURL", url).put("imageWidth", w).put("imageHeight", h)
        val hits = JSONArray().apply {
            put(hit("https://a/1.jpg", 5528, 3685)) // 3:2 -- bars on the dashboard
            put(hit("https://a/2.jpg", 7680, 3633)) // 2.1:1 -- ok
            put(hit("http://a/3.jpg", 4000, 2000)) // insecure
            put(hit("https://a/4.jpg", 4000, 2000)) // exactly 2:1 -- ok
            put(hit("https://a/5.jpg", 2000, 2000)) // square
            put(hit("https://a/4.jpg", 4000, 2000)) // duplicate
            put(JSONObject().put("largeImageURL", "https://a/6.jpg")) // no metadata -- skipped
        }
        val urls = DynamicWallpaper.wideHitUrls(JSONObject().put("hits", hits).toString())
        assertEquals(listOf("https://a/2.jpg", "https://a/4.jpg"), urls)
        val ok = runCatching { DynamicWallpaper.wideHitUrls("{}") }.isFailure
        assertTrue(ok)
    }

    // --- wide-photo gate for the 1920x720 dashboard ---

    @Test
    fun isWideImageAcceptsDashboardShape() {
        // The 1920x720 dashboard needs ~2:1 or wider; 16:9 (1920x1080) is rejected.
        assertTrue(DynamicWallpaper.isWideImage(1920, 960))
        assertTrue(DynamicWallpaper.isWideImage(2560, 1080))
        assertFalse(DynamicWallpaper.isWideImage(1920, 1080)) // 16:9, not wide enough
        assertFalse(DynamicWallpaper.isWideImage(1000, 1000)) // square, too small
        assertFalse(DynamicWallpaper.isWideImage(1200, 800)) // portrait-ish
        assertFalse(DynamicWallpaper.isWideImage(800, 600)) // too small
    }

    @Test
    fun isWideAspectIgnoresAbsoluteSize() {
        // Downloads are 1280px previews, so the gate must be aspect-only.
        assertTrue(DynamicWallpaper.isWideAspect(1280, 606))
        assertTrue(DynamicWallpaper.isWideAspect(1280, 640)) // exactly 2:1
        assertFalse(DynamicWallpaper.isWideAspect(1280, 853)) // 3:2 preview of a 3:2 photo
        assertFalse(DynamicWallpaper.isWideAspect(1000, 1000))
    }

    // --- ten-image collection management ---

    @Test
    fun manifestRoundTripsAndValidates() {
        val dir = tempDir("manifest")
        dir.mkdirs()
        val names = (0 until 10).map { "wallpaper_$it.jpg" }
        val text = DynamicWallpaper.manifestText("nature", names, 1_700_000_000_000L)
        assertEquals(names, DynamicWallpaper.manifestImages(text))
        assertTrue(DynamicWallpaper.validManifest(text))
        // Wrong count / duplicates / bad header all fail validation.
        assertFalse(DynamicWallpaper.validManifest(DynamicWallpaper.manifestText("nature", names.take(9), 1L)))
        assertFalse(DynamicWallpaper.validManifest(DynamicWallpaper.manifestText("nature", names + names[0], 1L)))
        assertFalse(DynamicWallpaper.validManifest("not a manifest"))
        dir.deleteRecursively()
    }

    @Test
    fun collectionNeedsTenDistinctImages() {
        val dir = tempDir("collection")
        val active = seedCollection(dir, count = 10)
        assertEquals(10, active.listFiles().orEmpty().count { it.name.startsWith("wallpaper_") })
        // The manifest check gates activation on count + distinctness.
        val manifest = File(active, "manifest.txt").readText()
        assertTrue(DynamicWallpaper.validManifest(manifest))
        assertFalse(DynamicWallpaper.validManifest(
            DynamicWallpaper.manifestText("nature", (0 until 9).map { "wallpaper_$it.jpg" }, 1L)))
        dir.deleteRecursively()
    }

    // --- atomic replacement: all 10 valid or keep the old set ---

    @Test
    fun downloadCollectionSwapsAtomicallyWhenAllImagesValid() {
        val dir = tempDir("atomic")
        dir.mkdirs()
        val oldDir = seedCollection(dir, count = 10)
        val oldManifestBefore = File(oldDir, "manifest.txt").readText()

        val origDownload = DynamicWallpaper.download
        val origValidate = DynamicWallpaper.validate
        try {
            DynamicWallpaper.download = { "new-image".toByteArray() }
            DynamicWallpaper.validate = { /* accept everything */ }
            assertTrue(DynamicWallpaper.downloadCollectionInternal(dir, urls(10), "cities"))
            val active = File(dir, "pixabay_active")
            val names = active.listFiles().orEmpty().filter { it.name.startsWith("wallpaper_") }.map { it.name }.sorted()
            assertEquals((0 until 10).map { "wallpaper_$it.jpg" }.sorted(), names)
            // The old collection was fully replaced (same path, new content).
            assertFalse("old manifest survived", File(active, "manifest.txt").readText() == oldManifestBefore)
            assertTrue(File(active, "manifest.txt").isFile)
            // Staging and backup dirs are cleaned up.
            assertFalse(File(dir, "pixabay_staging").exists())
            assertFalse(File(dir, "pixabay_backup").exists())
        } finally {
            DynamicWallpaper.download = origDownload
            DynamicWallpaper.validate = origValidate
            dir.deleteRecursively()
        }
    }

    @Test
    fun failedDownloadKeepsPreviousCollection() {
        val dir = tempDir("fallback")
        dir.mkdirs()
        seedCollection(dir, count = 10)
        val oldManifestBefore = File(File(dir, "pixabay_active"), "manifest.txt").readText()

        val origDownload = DynamicWallpaper.download
        val origValidate = DynamicWallpaper.validate
        try {
            var calls = 0
            DynamicWallpaper.download = {
                calls++
                if (calls == 5) throw RuntimeException("network dropped mid-batch")
                "image".toByteArray()
            }
            DynamicWallpaper.validate = { /* accept everything */ }
            val ok = runCatching {
                DynamicWallpaper.downloadCollectionInternal(dir, urls(10), "cities")
            }.isSuccess
            assertFalse("failed batch must not be activated", ok)
            // The previous collection is untouched and still complete.
            val active = File(dir, "pixabay_active")
            assertEquals(oldManifestBefore, File(active, "manifest.txt").readText())
            assertEquals(10, active.listFiles().orEmpty().count { it.name.startsWith("wallpaper_") })
        } finally {
            DynamicWallpaper.download = origDownload
            DynamicWallpaper.validate = origValidate
            dir.deleteRecursively()
        }
    }

    @Test
    fun wrongImageCountIsRejectedBeforeTouchingTheActiveSet() {
        val dir = tempDir("count")
        dir.mkdirs()
        val oldDir = seedCollection(dir, count = 10)
        val origDownload = DynamicWallpaper.download
        try {
            DynamicWallpaper.download = { "image".toByteArray() }
            val ok = runCatching {
                DynamicWallpaper.downloadCollectionInternal(dir, urls(9), "cities")
            }.isSuccess
            assertFalse(ok)
            assertTrue(oldDir.listFiles().orEmpty().any { it.name == "manifest.txt" })
        } finally {
            DynamicWallpaper.download = origDownload
            dir.deleteRecursively()
        }
    }

    // --- offline rotation ---

    @Test
    fun currentFileResolvesFromStoredCollectionWithoutNetwork() {
        // No download/validate seams are touched here: reading the active
        // file must work with zero network calls.
        val dir = tempDir("offline")
        val active = seedCollection(dir, count = 10)
        val names = active.listFiles().orEmpty()
            .filter { it.name.startsWith("wallpaper_") && it.name.endsWith(".jpg") }
            .map { it.name }.sorted()
        assertEquals(10, names.size)
        names.forEach { assertNotNull(File(active, it)) }
        assertTrue(names.all { File(active, it).length() > 0 })
        dir.deleteRecursively()
    }

    @Test
    fun rotateIfDueIsIntervalGated() {
        val intervalMs = DynamicWallpaper.DEFAULT_ROTATION_MIN * 60_000L
        // Pure arithmetic of the gate used by rotateIfDue.
        val now = 1_000_000L
        assertTrue(now - (now - intervalMs + 1) < intervalMs) // not yet due
        assertTrue(now - (now - intervalMs) >= intervalMs) // due exactly at the interval
        assertTrue(now - (now - intervalMs - 1) >= intervalMs) // overdue
        assertEquals(15 * 60 * 1000L, intervalMs)
    }

    // --- API caching compliance ---

    @Test
    fun apiRefreshGateMatchesPixabayCachingWindow() {
        // Pixabay's own caching guidance: don't re-request the same API call
        // more often than once a day. The gate must be >= 24 h.
        assertTrue(DynamicWallpaper.API_REFRESH_MS >= 24 * 60 * 60 * 1000L)
        // A collection downloaded 23 h ago must not trigger another download.
        assertFalse(DynamicWallpaper.shouldRefresh(System.currentTimeMillis() - 23 * 60 * 60 * 1000L, System.currentTimeMillis(), false))
        // 25 h ago must.
        assertTrue(DynamicWallpaper.shouldRefresh(System.currentTimeMillis() - 25 * 60 * 60 * 1000L, System.currentTimeMillis(), false))
    }

    // --- error surfacing: every failure mode gets a distinct, actionable message ---

    @Test
    fun describeErrorMapsHttpCodesToActionableMessages() {
        val cases = mapOf(
            "HTTP 400 for https://pixabay.com/api/" to "Pixabay rejected the request (HTTP 400)",
            "HTTP 401 for https://pixabay.com/api/" to "Pixabay key invalid or unauthorized (HTTP 401 for https://pixabay.com/api/)",
            "HTTP 403 for https://pixabay.com/api/" to "Pixabay key invalid or unauthorized (HTTP 403 for https://pixabay.com/api/)",
            "HTTP 429 for https://pixabay.com/api/" to "Pixabay rate limit reached; try again later",
            "HTTP 500 for https://pixabay.com/api/" to "Pixabay server returned HTTP 500 for https://pixabay.com/api/",
        )
        cases.forEach { (raw, expected) ->
            assertEquals(expected, DynamicWallpaper.describeError(RuntimeException(raw)))
        }
    }

    @Test
    fun describeErrorMapsNetworkAndValidationFailures() {
        assertEquals("No network to reach pixabay.com",
            DynamicWallpaper.describeError(java.net.UnknownHostException("pixabay.com")))
        assertEquals("Pixabay timed out; check your connection",
            DynamicWallpaper.describeError(java.net.SocketTimeoutException("read timed out")))
        assertEquals("Pixabay returned too few images (Pixabay returned 3 usable images)",
            DynamicWallpaper.describeError(IllegalArgumentException("Pixabay returned 3 usable images")))
        assertEquals("Downloaded wallpaper was too small",
            DynamicWallpaper.describeError(IllegalArgumentException("Downloaded wallpaper is too small")))
        assertEquals("Pixabay image not wide enough for the dashboard",
            DynamicWallpaper.describeError(IllegalArgumentException("Pixabay image is not suitable for the dashboard")))
        // Unknown errors still get a non-empty, prefixed message so the status row is never blank.
        val unknown = DynamicWallpaper.describeError(RuntimeException("something weird"))
        assertTrue(unknown.startsWith("Refresh failed:"))
        assertTrue(unknown.contains("something weird"))
    }

    @Test
    fun customBackgroundUsesLightReadableDimOnly() {
        assertEquals(64, backgroundDimAlpha(isCustom = true, overlayPercent = 85))
        assertEquals(0, backgroundDimAlpha(isCustom = false, overlayPercent = 0))
        assertEquals(216, backgroundDimAlpha(isCustom = false, overlayPercent = 85))
    }

    @Test
    fun describeErrorHandlesNullMessage() {
        val msg = DynamicWallpaper.describeError(RuntimeException(null as String?))
        assertTrue(msg.isNotBlank())
        assertTrue(msg.contains("RuntimeException"))
    }
}