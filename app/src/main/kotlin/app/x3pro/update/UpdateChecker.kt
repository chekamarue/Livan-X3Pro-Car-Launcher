package app.x3pro.update

import app.x3pro.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub Releases (the only distribution channel -- CI publishes
 * every v* tag) for a newer release than the running build. Plain
 * URLConnection, no new dependency; any failure just reads as "no update
 * available" since the caller only ever shows a button when [UpdateInfo]
 * comes back non-null.
 */
object UpdateChecker {

    private const val API = "https://api.github.com/repos/chekamarue/Livan-X3Pro-Launcher_1.0.5/releases/latest"

    /** The published release when it's newer than this build, else null (or on any error). */
    fun check(): UpdateInfo? = runCatching {
        val conn = (URL(API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)
        val tag = json.optString("tag_name")
        // Releases are tagged "v1.0.6" for versionName "1.0.6".
        if (tag.removePrefix("v") != BuildConfig.VERSION_NAME) {
            UpdateInfo(tag.removePrefix("v"), json.optString("html_url").ifEmpty { API })
        } else null
    }.getOrNull()
}

/** A GitHub release newer than the running build. [version] is the tag without its "v" prefix. */
data class UpdateInfo(val version: String, val url: String)