package de.daniel.sensorapp.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Stimme: nur Audioerzeugung, kennt kein LLM. Nutzt die kostenlose Android-Sprachausgabe.
 * Ein späterer Anbieter (Edge-TTS, CosyVoice, Qwen-TTS) übernimmt dieselbe Aufrufform.
 */
class VoiceOut(context: Context, private val onSpeakingChanged: (Boolean) -> Unit) {

    @Volatile private var ready = false
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) tts?.language = Locale.GERMAN
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = onSpeakingChanged(true)
            override fun onDone(utteranceId: String?) = onSpeakingChanged(false)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = onSpeakingChanged(false)
        })
    }

    fun speak(text: String, speed: Float = 1.0f, pitch: Float = 1.0f) {
        val engine = tts ?: return
        if (!ready) return
        engine.setSpeechRate(speed)
        engine.setPitch(pitch)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, text.hashCode().toString())
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
