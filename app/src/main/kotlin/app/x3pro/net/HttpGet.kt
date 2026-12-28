package app.x3pro.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The one HTTP GET the app's catalogue features use (radio, weather, Quran
 * catalogue, GitHub update check, Pixabay wallpaper API): fixed timeouts
 * and a hard cap on the response size so a malformed or hostile endpoint
 * can't make the caller read unbounded bytes into memory. Redirects are
 * refused by default (defensive against hostile endpoints), but trusted
 * CDN handoffs like Pixabay's image downloads need them followed -- see
 * [followRedirects]. Callers run this on their own worker threads --
 * nothing here is main-thread-safe.
 */
internal object HttpGet {
    data class TextResponse(val code: Int, val body: String, val etag: String?, val lastModified: String?)

    /** [maxBytes] caps the response size; throws [IOException] past it. */
    fun bytes(url: String, connectMs: Int, readMs: Int, maxBytes: Int, accept: String? = "application/json", followRedirects: Boolean = false, headers: Map<String, String> = emptyMap()): ByteArray =
        open(url, connectMs, readMs, accept, followRedirects, headers) { readCapped(it, maxBytes) }

    /** GETs [url] and returns its body as UTF-8 text. */
    fun text(url: String, connectMs: Int, readMs: Int, maxBytes: Int, accept: String? = "application/json", followRedirects: Boolean = false, headers: Map<String, String> = emptyMap()): String =
        String(bytes(url, connectMs, readMs, maxBytes, accept, followRedirects, headers), Charsets.UTF_8)

    fun textResponse(url: String, connectMs: Int, readMs: Int, maxBytes: Int, accept: String? = "application/json", followRedirects: Boolean = false, headers: Map<String, String> = emptyMap()): TextResponse =
        openAny(url, connectMs, readMs, accept, followRedirects, headers) { conn ->
            val code = conn.responseCode
            when {
                code == HttpURLConnection.HTTP_NOT_MODIFIED -> TextResponse(code, "", conn.getHeaderField("ETag"), conn.getHeaderField("Last-Modified"))
                code in 200..299 -> TextResponse(code, String(readCapped(conn, maxBytes), Charsets.UTF_8), conn.getHeaderField("ETag"), conn.getHeaderField("Last-Modified"))
                else -> TextResponse(code, "", conn.getHeaderField("ETag"), conn.getHeaderField("Last-Modified"))
            }
        }

    /** GETs [url]; on success passes the connection to [onOpen] and returns its result. */
    inline fun <T> open(url: String, connectMs: Int, readMs: Int, accept: String? = null, followRedirects: Boolean = false, headers: Map<String, String> = emptyMap(), onOpen: (HttpURLConnection) -> T): T =
        openAny(url, connectMs, readMs, accept, followRedirects, headers) { conn ->
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} for $url")
            onOpen(conn)
        }

    /** Same plumbing as [open], but lets callers handle non-2xx responses such as 304. */
    inline fun <T> openAny(url: String, connectMs: Int, readMs: Int, accept: String? = null, followRedirects: Boolean = false, headers: Map<String, String> = emptyMap(), onOpen: (HttpURLConnection) -> T): T {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            requestMethod = "GET"
            instanceFollowRedirects = followRedirects
            setRequestProperty("User-Agent", "X3Pro/${app.x3pro.BuildConfig.VERSION_NAME}")
            if (accept != null) setRequestProperty("Accept", accept)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            return onOpen(conn)
        } finally {
            conn.disconnect()
        }
    }

    /** Reads the body, refusing to buffer more than [maxBytes]. */
    internal fun readCapped(conn: HttpURLConnection, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        conn.inputStream.use { input ->
            val chunk = ByteArray(8192)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                if (out.size() + n > maxBytes) throw IOException("response exceeds ${maxBytes} bytes")
                out.write(chunk, 0, n)
            }
        }
        return out.toByteArray()
    }
}