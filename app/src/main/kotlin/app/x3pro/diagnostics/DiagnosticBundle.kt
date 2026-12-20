package app.x3pro.diagnostics

import android.content.Context
import app.x3pro.BuildConfig
import app.x3pro.connection.ConnectionStateHolder
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * One zip for support: the latest log file, the live connection snapshot,
 * the perf readout, the last crash trace, and the last trip totals. All five
 * are assembled from data the app already keeps; nothing here reads the
 * network.
 */
object DiagnosticBundle {

    /** Writes the bundle zip into [dir]; returns it. [text] is assembled by the caller (testable). */
    fun write(context: Context, dir: File, text: String): File {
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(dir, "x3pro-diagnostics-$stamp.zip")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("report.txt"))
            zip.write(text.toByteArray())
            zip.closeEntry()
            // The log file rides along uncompressed so its bytes are byte-identical.
            val log = DiagnosticLogger(context, "app").latestLogFile()
            if (log.exists() && log.length() > 0) {
                zip.putNextEntry(ZipEntry("logs/${log.name}"))
                log.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return file
    }

    /** The text report: connection snapshot, perf summary, crash trace, trip. Pure, no I/O. */
    fun reportText(snapshotText: String, perf: String, crashTrace: String?, tripLine: String): String =
        buildString {
            appendLine("X3Pro diagnostics ${BuildConfig.VERSION_NAME}")
            appendLine("Generated ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine()
            appendLine("== Connection ==")
            appendLine(snapshotText)
            appendLine()
            appendLine("== Performance ==")
            appendLine(perf)
            appendLine()
            appendLine("== Last crash ==")
            appendLine(crashTrace ?: "none")
            appendLine()
            appendLine("== Last trip ==")
            appendLine(tripLine)
        }

    /** Live snapshot text (ConnectionStateHolder) and trip line (TripLogger), read-only. */
    fun liveText(): Pair<String, String> {
        val s = ConnectionStateHolder.snapshot
        val snap = buildString {
            appendLine("phase: ${s.phase}")
            appendLine("link: ${s.link} / wireless: ${s.wireless}")
            appendLine("accessory: ${s.accessoryManufacturer ?: "?"}/${s.accessoryModel ?: "?"}")
            appendLine("carName: ${s.carName ?: "?"}")
            appendLine("screen: ${s.carScreenWidth}x${s.carScreenHeight}")
            appendLine("bytes: read ${s.bytesRead} written ${s.bytesWritten}")
            appendLine("reconnectAttempts: ${s.reconnectAttempts}")
            appendLine("lastError: ${s.lastError ?: "none"}")
        }
        val t = TripLogger.summary()
        val trip = if (t.hasData) {
            "${"%.1f".format(t.distanceM / 1000.0)} km, ${t.durationMs / 60000} min, " +
                "avg ${"%.0f".format(t.avgKmh)} km/h, max ${"%.0f".format(t.maxKmh)} km/h"
        } else "no trip recorded"
        return snap to trip
    }
}