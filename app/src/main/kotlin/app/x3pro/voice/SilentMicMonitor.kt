package app.x3pro.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log

/**
 * Offline wake-word gate: listens at 16 kHz mono, feeds frames to
 * [EnergyGate], and only reports a wake when energy clears the adaptive
 * threshold. The actual speech recognition is left to the on-device
 * recognizer (SpeechRecognizer) -- no cloud, no Gemini, no network.
 *
 * Off by default; requires RECORD_AUDIO. One thread, one AudioRecord,
 * stopped explicitly. Adapted from LUN-Gx3pro's SilentMicMonitor
 * (GPL-3.0, credits in docs/LUN_GX3PRO_COMPARATIVE_AUDIT.md).
 */
class SilentMicMonitor(
    private val context: Context,
    private val onWake: () -> Unit,
) {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    @Synchronized
    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "RECORD_AUDIO not granted; wake gate stays off")
            return
        }
        val rate = 16_000
        val buf = AudioRecord.getMinBufferSize(
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(rate / 4 * 2)
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buf,
            )
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord unavailable", e)
            return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            return
        }
        record = rec
        running = true
        thread = Thread {
            val ambient = ArrayDeque<Double>()
            val frame = ShortArray(rate / 4) // 250 ms frames
            rec.startRecording()
            while (running) {
                val n = rec.read(frame, 0, frame.size)
                if (n <= 0) continue
                val energy = EnergyGate.frameEnergy(frame.copyOf(n))
                if (EnergyGate.shouldWake(energy, ambient.toList())) {
                    Log.i(TAG, "Wake energy $energy above floor")
                    ambient.clear()
                    onWake()
                } else {
                    ambient.addLast(energy)
                    while (ambient.size > 40) ambient.removeFirst()
                }
            }
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }.apply { isDaemon = true; name = "wake-gate"; start() }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
        record = null
    }

    companion object { private const val TAG = "SilentMicMonitor" }
}
