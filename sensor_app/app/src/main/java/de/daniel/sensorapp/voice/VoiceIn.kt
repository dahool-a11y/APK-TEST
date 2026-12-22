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
 * Hört dauerhaft zu, pausiert aber, solange die App selbst spricht.
 */
class VoiceIn(
    private val context: Context,
    private val onText: (String) -> Unit,
    private val onPartial: (String) -> Unit = {},
    private val onLevel: (Float) -> Unit,
    private val onListening: (Boolean) -> Unit,
    private val onSpeechStart: () -> Unit = {}
) {
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var paused = false
    private val main = Handler(Looper.getMainLooper())

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startContinuous() {
        running = true
        paused = false
        listenOnce()
    }

    /** Stoppt das Zuhören, z. B. während die App spricht. Muss auf dem Hauptthread laufen. */
    fun pause() {
        paused = true
        recognizer?.cancel()
        onListening(false)
        onLevel(0f)
    }

    /** Startet das Zuhören nach einer Pause wieder. */
    fun resume() {
        paused = false
        if (running) main.postDelayed({ if (running && !paused) listenOnce() }, 600L)
    }

    /** Laufende Erkennung abbrechen und frisch zuhören. */
    fun restart() {
        paused = false
        recognizer?.cancel()
        main.postDelayed({ if (running && !paused) listenOnce() }, 300L)
    }

    fun listenOnce() {
        if (!available() || paused) {
            onListening(false)
            return
        }
        val rec = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onListening(true)
            override fun onBeginningOfSpeech() = onSpeechStart()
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
                if (!paused) {
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.let(onText)
                }
                restartLater()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (!paused) {
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.let(onPartial)
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.GERMAN.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        rec.startListening(intent)
    }

    private fun restartLater() {
        if (!running || paused) return
        main.postDelayed({ if (running && !paused) listenOnce() }, 400L)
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
