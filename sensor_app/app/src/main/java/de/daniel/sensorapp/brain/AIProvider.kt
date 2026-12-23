package de.daniel.sensorapp.brain

import de.daniel.sensorapp.SensorState

/** Strukturiertes Antwortobjekt. Das Gehirn liefert nur Daten, keine Audio- oder Animationsaufrufe. */
data class AIResponse(
    val text: String,
    val emotion: String = "neutral",     // happy, surprised, annoyed, curious, sad, neutral
    val intensity: Float = 0.5f,
    val speakingStyle: String = "neutral",
    val mouthAnimation: String = "speaking",
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    /** Optionaler MP3-Asset (z. B. "waage/A25.mp3"); ist er gesetzt, wird die Aufnahme statt TTS abgespielt. */
    val voiceAsset: String? = null
)

/** Eine Schnittstelle für alle Gehirne (lokal, Qwen, Groq, Gemini ...). */
interface AIProvider {
    val name: String
    val isFree: Boolean

    /** Antwort auf gesprochenen oder getippten Text, mit aktuellem Sensorzustand als Kontext. */
    suspend fun respond(userText: String, sensors: SensorState, history: List<String>): AIResponse
}
