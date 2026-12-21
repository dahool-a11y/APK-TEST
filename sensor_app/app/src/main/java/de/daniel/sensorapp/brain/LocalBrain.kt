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
            listOf("hallo", "hi", "hey").any { t.contains(it) } ->
                AIResponse("Hallo! Schön, dass du da bist.", "happy", 0.7f)
            t.contains("wie geht") ->
                AIResponse("Mir geht es gut. Ich fühle gerade ${lightWord(sensors)} und es ist ${noiseWord(sensors)}.", "curious", 0.5f)
            t.contains("licht") || t.contains("hell") || t.contains("dunkel") ->
                AIResponse("Gerade messe ich ${sensors.lightLux.toInt()} Lux. Das ist ${lightWord(sensors)}.", "curious", 0.5f)
            t.contains("wo bin") || t.contains("ort") ->
                AIResponse(
                    sensors.latitude?.let { "Ich bin ungefähr bei %.4f, %.4f.".format(it, sensors.longitude) }
                        ?: "Ich kenne gerade meinen Standort nicht.",
                    "curious", 0.4f
                )
            t.contains("druck") || t.contains("höhe") ->
                AIResponse("Der Luftdruck liegt bei %.0f hPa.".format(sensors.pressure), "neutral", 0.4f)
            t.contains("richtung") || t.contains("kompass") ->
                AIResponse("Ich zeige nach etwa %.0f Grad.".format(sensors.heading), "neutral", 0.4f)
            t.contains("danke") ->
                AIResponse("Gern geschehen!", "happy", 0.6f)
            else ->
                AIResponse("Das habe ich gehört: \"$userText\". Ich bin noch sehr einfach, aber ich lerne.", "neutral", 0.4f)
        }
    }

    override fun reactTo(event: SensorEvent, sensors: SensorState): AIResponse? = when (event) {
        SensorEvent.SHAKE -> AIResponse("Hey! Nicht so schütteln, mir wird schwindlig.", "surprised", 0.9f, mouthAnimation = "open")
        SensorEvent.DARK -> AIResponse("Es ist ziemlich dunkel hier. Soll ich leiser sein?", "curious", 0.5f)
        SensorEvent.BRIGHT -> AIResponse("Puh, jetzt ist es hell. Das blendet ein bisschen.", "annoyed", 0.5f)
        SensorEvent.NEAR -> AIResponse("Du bist sehr nah an meinem Sensor!", "surprised", 0.7f)
        SensorEvent.FAR -> AIResponse("Da bist du wieder.", "happy", 0.5f)
        SensorEvent.TILTED -> AIResponse("Whoa, mir wird gerade schief.", "surprised", 0.6f)
        SensorEvent.QUIET -> AIResponse("Ist es gerade ruhig, oder hörst du mir zu?", "curious", 0.4f)
        SensorEvent.LOUD -> AIResponse("Das ist ganz schön laut!", "annoyed", 0.7f)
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
