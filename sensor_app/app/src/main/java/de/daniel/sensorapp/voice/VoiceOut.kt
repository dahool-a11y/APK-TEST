package de.daniel.sensorapp.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.sqrt

/**
 * Stimme: Android-TTS. Liefert zusätzlich die Energie der tatsächlich synthetisierten
 * PCM-Audio-Chunks, damit die Mundbewegung der gesprochenen Betonung folgen kann.
 */
class VoiceOut(
    private val context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onAudioLevel: (Float) -> Unit = {}
) {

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
        onAudioLevel(0f)
        val listener = TextToSpeech.OnInitListener { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) tts?.language = Locale.GERMANY
        }
        tts = if (engine == null) TextToSpeech(context, listener) else TextToSpeech(context, listener, engine)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                onSpeakingChanged(true)
            }

            override fun onDone(utteranceId: String?) {
                onAudioLevel(0f)
                onSpeakingChanged(false)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                onAudioLevel(0f)
                onSpeakingChanged(false)
            }

            override fun onAudioAvailable(utteranceId: String?, audio: ByteArray) {
                if (audio.size < 2) return
                val pcm = ByteBuffer.wrap(audio).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                var sum = 0.0
                while (pcm.hasRemaining()) {
                    val sample = pcm.get().toDouble() / Short.MAX_VALUE
                    sum += sample * sample
                }
                val rms = sqrt(sum / (audio.size / 2))
                // Normierung für übliche Sprachpegel; Stille bleibt nahezu geschlossen.
                onAudioLevel(((rms - 0.008) * 7.0).toFloat().coerceIn(0f, 1f))
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                onAudioLevel(0f)
                onSpeakingChanged(false)
            }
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
        onAudioLevel(0f)
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        onAudioLevel(0f)
    }
}
