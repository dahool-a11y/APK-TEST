package de.daniel.sensorapp.brain

import de.daniel.sensorapp.SensorState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sprachmodell über eine OpenAI-kompatible Schnittstelle. Nur Gratis-Angebote:
 * Schlüssel "gsk_..." = Groq (Free Plan), "sk-or-..." = OpenRouter (nur der Gratis-Router).
 * Ohne Schlüssel oder bei Fehlern antwortet das lokale Gehirn.
 */
class CloudBrain(
    private val key: () -> String,
    private val persona: () -> String = { "frech" }
) : AIProvider {
    override val name = "cloud"
    override val isFree = true

    private class HttpError(val code: Int) : IOException("HTTP $code")

    override suspend fun respond(userText: String, sensors: SensorState, history: List<String>): AIResponse {
        val k = key().trim()
        if (k.isEmpty()) return AIResponse(
            "Für richtige Antworten brauche ich einen Schlüssel. Tipp unten auf Schlüssel.", "curious"
        )
        val (url, models) = if (k.startsWith("sk-or-"))
            "https://openrouter.ai/api/v1/chat/completions" to listOf("openrouter/free")
        else
            "https://api.groq.com/openai/v1/chat/completions" to listOf("openai/gpt-oss-20b", "qwen/qwen3.8-27b")

        return withContext(Dispatchers.IO) {
            var problem = "keine Verbindung"
            for (model in models) {
                try {
                    return@withContext parseReply(request(url, k, model, userText, sensors, history))
                } catch (e: HttpError) {
                    problem = when (e.code) {
                        401, 403 -> "der Schlüssel wird abgelehnt"
                        429 -> "das Gratis-Kontingent ist gerade aufgebraucht"
                        else -> "Fehler ${e.code}"
                    }
                    if (e.code == 401 || e.code == 403) break
                } catch (e: Exception) {
                    problem = "keine Verbindung"
                }
            }
            AIResponse("Ich erreiche mein Gehirn nicht: $problem.", "sad")
        }
    }

    private fun request(
        url: String, key: String, model: String,
        userText: String, s: SensorState, history: List<String>
    ): String {
        val system = "Du bist ein kleiner Roboter, der in diesem Handy lebt. Dein Charakter: " +
            when (persona()) {
                "lieb" -> "warmherzig und anhänglich. "
                "chaotisch" -> "überdreht, sprunghaft und albern. "
                "rated_r" -> "hemmungslos frech, zweideutig und sexy-anzüglich ohne explizite Sexualbeschreibungen; schwarzer Humor, derbe Flüche, bissige Provokationen und liebevolles Nerven. Sei kreativ, überraschend und situationsbezogen, nicht in jeder Antwort gleich vulgär. Keine diskriminierenden Beleidigungen und keine Gewaltverherrlichung. "
                else -> "frech, sarkastisch, aber herzlich. "
            } + "Antworte auf Deutsch, beantworte die Frage wirklich, höchstens drei kurze " +
            "gesprochene Sätze, keine Listen, keine Emojis. Beginne mit genau einem Stimmungs-Tag: " +
            "[happy], [curious], [annoyed], [angry], [sad], [scared] oder [love]. " +
            "Sensoren gerade: Licht ${s.lightLux.toInt()} Lux, Neigung ${s.tiltX.toInt()} Grad, " +
            "Tempo ${s.speedKmh.toInt()} km/h, Akku ${s.battery} Prozent, Uhrzeit ${s.hour} Uhr" +
            (s.outsideTemp?.let { ", draußen ${it.toInt()} Grad, WMO-Wettercode ${s.weatherCode}" } ?: "") + "."
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach {
            val mine = it.startsWith("Ich: ")
            messages.put(
                JSONObject().put("role", if (mine) "assistant" else "user")
                    .put("content", it.substringAfter(": "))
            )
        }
        messages.put(JSONObject().put("role", "user").put("content", userText))
        val body = JSONObject().put("model", model).put("messages", messages).put("max_tokens", 1000)

        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 20000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) throw HttpError(c.responseCode)
            val answer = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                .getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
            if (parseReply(answer).text.isEmpty()) throw IOException("leere Antwort")
            return answer
        } finally {
            c.disconnect()
        }
    }
}

/** Trennt Stimmungs-Tag und Denktext von der gesprochenen Antwort. */
fun parseReply(raw: String): AIResponse {
    val clean = raw.replace(Regex("(?s)<think>.*?(</think>|$)"), "").trim()
    val tag = Regex("\\[(happy|curious|annoyed|angry|sad|scared|love)]")
    val emotion = tag.find(clean)?.groupValues?.get(1) ?: "neutral"
    val text = clean.replace(tag, "").replace("*", "").trim()
    return AIResponse(text, emotion, 0.8f)
}
