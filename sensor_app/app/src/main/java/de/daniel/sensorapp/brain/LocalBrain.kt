package de.daniel.sensorapp.brain

import de.daniel.sensorapp.SensorState

/**
 * Lokales Gehirn ohne Internet und ohne Schlüssel. Dient als Fallback und als Test
 * der Architektur. Ein späterer Anbieter (Qwen, Groq, Gemini) ersetzt nur diese Klasse.
 */
class LocalBrain : AIProvider {
    override val name = "lokal"
    override val isFree = true

    override suspend fun respond(userText: String, sensors: SensorState, history: List<String>): AIResponse {
        val t = userText.lowercase()
        return when {
            Regex("\\b(hallo|hi|hey)\\b").containsMatchIn(t) ->
                AIResponse("Hallo! Schön, dass du da bist.", "happy", 0.7f)
            t.contains("wie geht") ->
                AIResponse("Mir geht es gut. Ich fühle gerade ${lightWord(sensors)} und es ist ${noiseWord(sensors)}.", "curious", 0.5f)
            t.contains("licht") || t.contains("hell") || t.contains("dunkel") ->
                AIResponse("Gerade messe ich ${sensors.lightLux.toInt()} Lux. Das ist ${lightWord(sensors)}.", "curious", 0.5f)
            t.contains("wo bin") || t.contains("standort") ->
                AIResponse(
                    sensors.latitude?.let { "Ich bin ungefähr bei %.4f, %.4f.".format(it, sensors.longitude) }
                        ?: "Ich kenne gerade meinen Standort nicht.",
                    "curious", 0.4f
                )
            t.contains("druck") || t.contains("höhe") ->
                AIResponse("Der Luftdruck liegt bei %.0f hPa.".format(sensors.pressure), "neutral", 0.4f)
            t.contains("richtung") || t.contains("kompass") ->
                AIResponse("Ich zeige nach etwa %.0f Grad.".format(sensors.heading), "neutral", 0.4f)
            else ->
                AIResponse("Das habe ich gehört: \"$userText\". Ich bin noch sehr einfach, aber ich lerne.", "neutral", 0.4f)
        }
    }

    private fun lightWord(s: SensorState) = when {
        s.lightLux < 10f -> "dunkel"
        s.lightLux < 300f -> "gedämpft"
        else -> "hell"
    }

    private fun noiseWord(s: SensorState) = when {
        s.noiseLevel > 0.7f -> "ziemlich laut"
        s.noiseLevel > 0.3f -> "normal"
        else -> "ruhig"
    }
}
