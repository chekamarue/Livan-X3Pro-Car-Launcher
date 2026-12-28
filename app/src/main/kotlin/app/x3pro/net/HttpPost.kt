package app.x3pro.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The one HTTP POST the app needs (Valhalla routing): same fixed timeouts and
 * hard response cap as [HttpGet], but with a JSON body. Callers run this on
 * their own worker threads -- nothing here is main-thread-safe.
 */
internal object HttpPost {
    /** POSTs [json] as a JSON body and returns the response text. Throws [IOException] on non-2xx. */
    fun text(url: String, json: String, connectMs: Int, readMs: Int, maxBytes: Int): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "X3Pro/${app.x3pro.BuildConfig.VERSION_NAME}")
        }
        try {
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} for $url")
            return String(HttpGet.readCapped(conn, maxBytes), Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }
}