package app.x3pro.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Toast
import app.x3pro.settings.AppSettings
import java.util.Locale

/**
 * Car-side voice control (v1.18.0). Recognises one utterance with Android's
 * built-in SpeechRecognizer and routes it through [VoiceCommands].
 *
 * "Tap" mode is what always works: the mic tile calls [listenFromCar].
 * "Always listening" additionally needs a wake-word engine; without one the
 * setting still shows the mic tile, so the feature degrades to tap-to-talk
 * instead of silently doing nothing.
 *
 * Commands act on what the session already exposes: tile actions open apps,
 * [app.x3pro.media.MediaQueue] handles transport, and a navigate command
 * opens the map -- the only new plumbing is asking a tile to open.
 */
object VoiceControl {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    /** True while a recognition pass is active, so a second tap is ignored. */
    var listening: Boolean = false
        private set

    /**
     * Opens the microphone once. [onCommand] receives the parsed command;
     * [openTile] opens a car tile by its English label (the tile list is the
     * app catalogue, so module toggles are already respected).
     */
    fun listenFromCar(
        context: Context,
        onCommand: (VoiceCommands.Command) -> Unit,
        onDone: () -> Unit = {},
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Toast.makeText(context, app.x3pro.R.string.car_voice_unavailable, Toast.LENGTH_SHORT).show()
            onDone()
            return
        }
        if (listening) return
        listening = true
        main.post {
            stopRecognizer()
            val rec = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = rec
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    finish(onDone)
                    onCommand(VoiceCommands.Command.Unknown(""))
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    finish(onDone)
                    onCommand(VoiceCommands.parse(text))
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            runCatching { rec.startListening(intent) }
                .onFailure { finish(onDone) }
        }
    }

    /** Speaks [text] when the "spoken replies" setting is on. */
    fun say(context: Context, text: String) {
        if (text.isBlank() || !AppSettings.voiceConfirmations(context)) return
        main.post {
            val engine = tts ?: TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) tts?.language = Locale.getDefault()
            }.also { tts = it }
            runCatching { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "x3pro-voice") }
        }
    }

    fun release() {
        listening = false
        stopRecognizer()
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun finish(onDone: () -> Unit) {
        listening = false
        main.post { stopRecognizer() }
        onDone()
    }

    private fun stopRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
