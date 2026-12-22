package de.daniel.sensorapp.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Stimme: nur Audioerzeugung, kennt kein LLM. Nutzt die kostenlose Android-Sprachausgabe.
 * Ein späterer Anbieter (Edge-TTS, CosyVoice, Qwen-TTS) übernimmt dieselbe Aufrufform.
 */
class VoiceOut(private val context: Context, private val onSpeakingChanged: (Boolean) -> Unit) {

    companion object {
        const val SAMSUNG = "com.samsung.SMT"
    }

    @Volatile private var ready = false
    private var tts: TextToSpeech? = null

    /** engine = null nimmt die im System eingestellte Stimme. */
    fun use(engine: String?) {
        tts?.stop()
        tts?.shutdown()
        ready = false
        onSpeakingChanged(false)
        val listener = TextToSpeech.OnInitListener { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) tts?.language = Locale.GERMANY
        }
        tts = if (engine == null) TextToSpeech(context, listener) else TextToSpeech(context, listener, engine)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = onSpeakingChanged(true)
            override fun onDone(utteranceId: String?) = onSpeakingChanged(false)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = onSpeakingChanged(false)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = onSpeakingChanged(false)
        })
    }

    fun hasSamsung(): Boolean = tts?.engines?.any { it.name == SAMSUNG } == true

    fun speak(text: String, speed: Float = 1.0f, pitch: Float = 1.0f): Boolean {
        val engine = tts ?: return false
        if (!ready) return false
        engine.setSpeechRate(speed)
        engine.setPitch(pitch)
        return engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, text.hashCode().toString()) == TextToSpeech.SUCCESS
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
