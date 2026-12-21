package app.x3pro.update

import app.x3pro.BuildConfig
import app.x3pro.net.HttpGet
import org.json.JSONObject

/**
 * Checks GitHub Releases (the only distribution channel -- CI publishes
 * every v* tag) for a newer release than the running build. Plain
 * URLConnection, no new dependency; any failure just reads as "no update
 * available" since the caller only ever shows a button when [UpdateInfo]
 * comes back non-null.
 */
object UpdateChecker {

    private const val API = "https://api.github.com/repos/chekamarue/Livan-X3Pro-Car-Launcher/releases/latest"

    /** The published release when it's newer than this build, else null (or on any error). */
    fun check(): UpdateInfo? = runCatching {
        val body = HttpGet.text(API, connectMs = 5_000, readMs = 5_000, maxBytes = 512 * 1024, accept = "application/vnd.github+json")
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