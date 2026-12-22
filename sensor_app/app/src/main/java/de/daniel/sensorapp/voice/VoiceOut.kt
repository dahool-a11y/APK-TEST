package de.daniel.sensorapp.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Stimme: Android-TTS und vorproduzierte MP3-Sprüche (assets/waage/A01.mp3 ... A56.mp3).
 * TTS liefert zusätzlich die Energie der tatsächlich synthetisierten PCM-Audio-Chunks,
 * damit die Mundbewegung der gesprochenen Betonung folgen kann. Bei MP3-Aufnahmen
 * übernimmt ein weicher Mund-Rhythmus diese Aufgabe.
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
    @Volatile private var clipPlayer: MediaPlayer? = null
    private val mouth = Handler(Looper.getMainLooper())
    private var mouthStep = 0
    private val mouthTick = object : Runnable {
        override fun run() {
            if (clipPlayer == null) return
            onAudioLevel(0.35f + 0.45f * abs(sin(mouthStep * 0.55f)))
            mouthStep++
            mouth.postDelayed(this, 70L)
        }
    }

    /** engine = null nimmt die im System eingestellte Stimme. */
    fun use(engine: String?) {
        stopClip()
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

    /**
     * Spielt eine MP3 aus den Assets (z. B. "waage/A01.mp3").
     * Liefert false, wenn die Datei nicht gestartet werden konnte; dann sollte der Aufrufer auf TTS ausweichen.
     * Schlägt die Wiedergabe erst während des Abspielens fehl, wird automatisch [fallbackText] gesprochen.
     */
    fun playClip(assetPath: String, fallbackText: String = "", speed: Float = 1.0f, pitch: Float = 1.0f): Boolean {
        stopClip()
        tts?.stop()
        val file = try {
            copyAsset(assetPath)
        } catch (_: Exception) {
            return false
        }
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { finishClip() }
            player.setOnErrorListener { _, _, _ ->
                finishClip()
                if (fallbackText.isNotBlank()) {
                    if (!speak(fallbackText, speed, pitch)) onSpeakingChanged(false)
                } else onSpeakingChanged(false)
                true
            }
            player.prepare()
            clipPlayer = player
            player.start()
            mouthStep = 0
            onSpeakingChanged(true)
            mouth.post(mouthTick)
            true
        } catch (_: Exception) {
            if (clipPlayer === player) clipPlayer = null
            try {
                player.release()
            } catch (_: Exception) {
            }
            false
        }
    }

    fun speak(text: String, speed: Float = 1.0f, pitch: Float = 1.0f): Boolean {
        stopClip()
        val engine = tts ?: return false
        if (!ready) return false
        engine.setSpeechRate(speed)
        engine.setPitch(pitch)
        return engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, text.hashCode().toString()) == TextToSpeech.SUCCESS
    }

    fun stop() {
        stopClip()
        tts?.stop()
        onAudioLevel(0f)
    }

    fun shutdown() {
        stopClip(notify = false)
        tts?.stop()
        tts?.shutdown()
        tts = null
        onAudioLevel(0f)
    }

    private fun copyAsset(assetPath: String): File {
        val dir = File(context.cacheDir, "waage_voice").apply { mkdirs() }
        val file = File(dir, assetPath.substringAfterLast('/'))
        context.assets.open(assetPath).use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        return file
    }

    private fun finishClip() {
        mouth.removeCallbacks(mouthTick)
        val player = clipPlayer
        clipPlayer = null
        if (player != null) {
            try {
                player.release()
            } catch (_: Exception) {
            }
        }
        onAudioLevel(0f)
        onSpeakingChanged(false)
    }

    private fun stopClip(notify: Boolean = true) {
        mouth.removeCallbacks(mouthTick)
        val player = clipPlayer
        clipPlayer = null
        if (player != null) {
            try {
                player.stop()
            } catch (_: Exception) {
            }
            try {
                player.release()
            } catch (_: Exception) {
            }
            onAudioLevel(0f)
            if (notify) onSpeakingChanged(false)
        }
    }
}
