package app.x3pro.podcast

import android.content.Context
import app.x3pro.net.HttpGet
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object PodcastFeedCache {
    private const val PREF = "podcast_feed_cache"
    private const val SIX_HOURS_MS = 6L * 60 * 60 * 1000

    fun text(context: Context, url: String, maxAgeMs: Long = SIX_HOURS_MS): String {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val cached = runCatching { JSONObject(prefs.getString(url, null).orEmpty()) }.getOrNull()
        val file = File(File(context.cacheDir, "podcast-feeds").apply { mkdirs() }, sha256(url) + ".xml")
        val now = System.currentTimeMillis()
        if (cached != null && file.exists() && now - cached.optLong("time") < maxAgeMs) return file.readText()
        val response = HttpGet.textResponse(
            url,
            connectMs = 10_000,
            readMs = 20_000,
            maxBytes = 8 * 1024 * 1024,
            accept = "application/rss+xml, application/xml, text/xml",
            followRedirects = true,
            headers = buildMap {
                cached?.optString("etag")?.takeIf(String::isNotBlank)?.let { put("If-None-Match", it) }
                cached?.optString("lastModified")?.takeIf(String::isNotBlank)?.let { put("If-Modified-Since", it) }
            },
        )
        if (response.code == 304 && file.exists()) {
            prefs.edit().putString(url, JSONObject(cached?.toString() ?: "{}").put("time", now).toString()).apply()
            return file.readText()
        }
        if (response.code !in 200..299) error("HTTP ${response.code}")
        file.writeText(response.body)
        prune(prefs, file.parentFile)
        prefs.edit().putString(url, JSONObject()
            .put("time", now)
            .put("etag", response.etag.orEmpty())
            .put("lastModified", response.lastModified.orEmpty())
            .toString()).apply()
        return response.body
    }

    /** Keep at most 8 feed files and drop pref entries whose file is gone. */
    private fun prune(prefs: android.content.SharedPreferences, dir: File?) {
        val files = dir?.listFiles()?.filter { it.extension == "xml" }.orEmpty()
            .sortedByDescending { it.lastModified() }
        files.drop(8).forEach { runCatching { it.delete() } }
        val editor = prefs.edit()
        var changed = false
        prefs.all.keys.forEach { key ->
            val entry = runCatching { JSONObject(prefs.getString(key, null).orEmpty()) }.getOrNull()
            if (entry != null && System.currentTimeMillis() - entry.optLong("time") > 24 * 60 * 60 * 1000L) {
                editor.remove(key); changed = true
            }
        }
        if (changed) editor.apply()
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
