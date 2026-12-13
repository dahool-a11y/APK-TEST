package com.blumenthal.irlcam.chat

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Liest Chatnachrichten mit der Sprachausgabe des Handys vor. */
class ChatSpeaker(context: Context, engine: String = "", private val voiceName: String = "") {
    private val pending = AtomicInteger()
    private var ready = false
    private var counter = 0
    private lateinit var tts: TextToSpeech
    var problem: String? = null
        private set

    init {
        tts = TextToSpeech(context.applicationContext, { status ->
            if (status != TextToSpeech.SUCCESS) {
                problem = if (engine.isEmpty()) "Sprachausgabe nicht verfügbar" else "Gewählte Sprachausgabe nicht verfügbar (Einstellungen)"
            } else if (tts.setLanguage(Locale.GERMANY) < TextToSpeech.LANG_AVAILABLE) {
                problem = "Deutsche Stimme fehlt (Handy-Einstellungen: Text-in-Sprache)"
            } else {
                if (voiceName.isNotEmpty()) {
                    runCatching { tts.voices?.firstOrNull { it.name == voiceName }?.let { tts.voice = it } }
                }
                ready = true
            }
        }, engine.ifEmpty { null })
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                pending.decrementAndGet()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                pending.decrementAndGet()
            }
        })
    }

    fun speak(message: ChatMessage, withName: Boolean) {
        if (!ready) return
        // Bei schnellem Chat nicht minutenlang hinterherhinken
        if (pending.get() >= 4) return
        val text = SpeechText.prepare(message, withName) ?: return
        pending.incrementAndGet()
        if (tts.speak(text, TextToSpeech.QUEUE_ADD, null, "chat${counter++}") != TextToSpeech.SUCCESS) {
            pending.decrementAndGet()
        }
    }

    /** Eigene Durchsage der App (kein Chat). false, wenn die Stimme noch nicht bereit ist. */
    fun announce(text: String): Boolean {
        if (!ready) return false
        pending.incrementAndGet()
        if (tts.speak(text, TextToSpeech.QUEUE_ADD, null, "app${counter++}") != TextToSpeech.SUCCESS) {
            pending.decrementAndGet()
            return false
        }
        return true
    }

    fun stop() {
        tts.stop()
        pending.set(0)
    }

    /** Gibt die Sprachausgabe frei (vor dem Wechsel der Stimme). */
    fun shutdown() {
        runCatching { tts.stop() }
        runCatching { tts.shutdown() }
    }
}
