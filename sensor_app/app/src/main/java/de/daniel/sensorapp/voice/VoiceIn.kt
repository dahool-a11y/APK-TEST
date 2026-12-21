package de.daniel.sensorapp.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Gehör: Spracherkennung mit dem Android-System (kostenlos, ohne Schlüssel).
 * Hört dauerhaft zu, indem sie nach jedem Satz oder Fehler neu startet.
 * Liefert Text und den Pegel für die Lautstärke-Sensorik.
 */
class VoiceIn(
    private val context: Context,
    private val onText: (String) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onListening: (Boolean) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private val main = Handler(Looper.getMainLooper())

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /** Dauerhaft zuhören, bis stop() aufgerufen wird. */
    fun startContinuous() {
        running = true
        listenOnce()
    }

    fun listenOnce() {
        if (!available()) {
            onListening(false)
            return
        }
        val rec = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onListening(true)
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) = onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() = onListening(false)
            override fun onError(error: Int) {
                onLevel(0f)
                onListening(false)
                restartLater()
            }
            override fun onResults(results: Bundle?) {
                onListening(false)
                results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.let(onText)
                restartLater()
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.GERMAN.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        rec.startListening(intent)
    }

    private fun restartLater() {
        if (!running) return
        main.postDelayed({ if (running) listenOnce() }, 400L)
    }

    fun stop() {
        running = false
        recognizer?.stopListening()
    }

    fun shutdown() {
        stop()
        recognizer?.destroy()
        recognizer = null
    }
}
