package app.x3pro.diagnostics

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Writes timestamped lines to ONE shared, app-wide log file (no more
 * separate `aa-session-*.log` / `car-session-*.log` / `usb-sniff-*.log`
 * files that needed merging to read side by side) -- every subsystem's
 * [DiagnosticLogger] instance, whatever [tag] it's constructed with, writes
 * into the same rotating current file, each line prefixed with that tag.
 * Purely a diagnostic tool -- nothing it writes is consumed by the app
 * itself.
 */
class DiagnosticLogger(private val context: Context, private val tag: String) {

    fun log(line: String) = write(context, System.currentTimeMillis(), "[$tag] $line")

    /** Logs [bytes] as a classic hex+ASCII dump, [direction] e.g. "RX"/"TX". */
    fun logBytes(direction: String, bytes: ByteArray, length: Int) {
        // Cap the dump: a 16 KB USB chunk used to become one ~50 KB log line,
        // and String.format per byte dominated the hot read path.
        val n = minOf(length, MAX_HEX_DUMP_BYTES)
        val hex = StringBuilder(n * 3)
        val ascii = StringBuilder(n)
        for (i in 0 until n) {
            val b = bytes[i]
            hex.append(HEX_CHARS[(b.toInt() shr 4) and 0xF]).append(HEX_CHARS[b.toInt() and 0xF]).append(' ')
            ascii.append(if (b in 0x20..0x7e) b.toInt().toChar() else '.')
        }
        val suffix = if (length > n) " (+${length - n} more)" else ""
        log("$direction ($length bytes): $hex|$ascii$suffix")
    }

    fun latestLogFile(): File = flushedCurrentFile(context)

    /** Builds a share-sheet [Intent] for the current log file. */
    fun shareLatestIntent(): Intent = shareFileIntent(latestLogFile())

    fun shareFileIntent(file: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Copies [file] into the public Downloads collection via MediaStore --
     * no WRITE_EXTERNAL_STORAGE permission needed (scoped storage, API 29+,
     * same as this app's minSdk), and unlike the share-sheet export this
     * lands directly in the Downloads app/folder with nothing further to
     * tap. Returns the saved file's display name, or null on failure.
     */
    fun saveToDownloads(file: File): String? {
        // Make sure the writer thread has created/flushed the file first.
        if (!file.exists()) flushedCurrentFile(context)
        val name = "X3Pro-${file.name}"
        val resolver = context.contentResolver
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, mimeOf(file.name))
        }
        val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return runCatching {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            name
        }.getOrNull()
    }

    companion object {
        /** MediaStore MIME for a file name; .zip for bundles, plain text otherwise. */
        internal fun mimeOf(fileName: String): String =
            if (fileName.endsWith(".zip", ignoreCase = true)) "application/zip" else "text/plain"

        private const val MAX_BYTES_PER_FILE = 4L * 1024 * 1024 // 4 MiB, then roll over
        private const val MAX_LOG_FILES = 10 // keep the newest 10 rolled files; older ones are deleted
        private const val MAX_HEX_DUMP_BYTES = 512
        private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
        private val TIMESTAMP_FORMAT = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US)

        // One thread owns the file and callers only enqueue, so the AA receive loop
        // never waits on disk. The fields below are touched on that thread only.
        // Bounded: a slow disk must not grow memory without limit; drop with a marker instead.
        private val writer = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            java.util.concurrent.ArrayBlockingQueue(4096),
            { r -> Thread(r, "DiagnosticLogger").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
        )
        private val dropped = java.util.concurrent.atomic.AtomicLong(0)

        @Volatile
        private var currentFileRef: File? = null
        private var out: Writer? = null
        private var bytesWritten = 0L

        private fun logDir(context: Context): File =
            File(context.getExternalFilesDir(null) ?: context.filesDir, "logs").apply { mkdirs() }

        // The active file is renamed instead of deleted so the writer keeps
        // appending to it; the rename itself is the rotation point.
        private fun currentFile(context: Context): File {
            val existing = currentFileRef
            if (existing != null && out != null && bytesWritten <= MAX_BYTES_PER_FILE) return existing
            out?.close()
            out = null
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(logDir(context), "x3pro-$stamp.log")
        // Bound storage: keep only the newest 10 rolled files. Without
        // this the logs directory grows without limit on a long-lived
        // install.
        logDir(context).listFiles()?.sortedByDescending { it.name }?.drop(MAX_LOG_FILES)?.forEach { it.delete() }
            out = BufferedWriter(FileWriter(file, true))
            bytesWritten = file.length()
            return file.also { currentFileRef = it }
        }

        private fun write(context: Context, timeMs: Long, line: String) {
            try {
                writer.execute {
                runCatching {
                val droppedCount = dropped.getAndSet(0)
                if (droppedCount > 0) {
                    currentFile(context)
                    val marker = "${TIMESTAMP_FORMAT.format(Date(timeMs))}  [log] dropped $droppedCount lines (queue full)\n"
                    out?.write(marker); bytesWritten += marker.length; out?.flush()
                }
                currentFile(context)
                val text = "${TIMESTAMP_FORMAT.format(Date(timeMs))}  $line\n"
                out?.write(text)
                bytesWritten += text.length
                // Flush every line, not just when the queue drains: the
                // self-logcat capture writes continuously, so a crash used to
                // lose exactly its last seconds -- what diagnostics exist for.
                out?.flush()
                }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                dropped.incrementAndGet()
            }
        }

        private fun flushedCurrentFile(context: Context): File =
            runCatching { writer.submit<File> { currentFile(context).also { out?.flush() } }.get(2, TimeUnit.SECONDS) }
                .getOrElse { currentFileRef ?: File(logDir(context), "x3pro.log") }

        /**
         * Deletes every log file and starts fresh on the next write. The
         * writer thread closes and forgets the current file first, so the
         * delete can't race an open handle and the next write can't reopen a
         * deleted file (which used to defeat the size cap).
         */
        fun clearAll(context: Context) {
            runCatching {
                writer.submit {
                    runCatching { out?.close() }
                    out = null
                    currentFileRef = null
                    bytesWritten = 0L
                    logDir(context).listFiles()?.forEach { it.delete() }
                }.get(2, TimeUnit.SECONDS)
            }
        }
    }
}
