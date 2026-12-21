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
 * Kostenloses Cloud-Gehirn mit lokalem Fallback. Kein kostenpflichtiger Anbieter wird aufgerufen.
 * Persona wird aus den App-Einstellungen gelesen und kann zur Laufzeit geändert werden.
 */
class CloudBrain(
    private val key: () -> String,
    private val local: AIProvider = LocalBrain(),
    private val persona: () -> String = { "frech" }
) : AIProvider {
    override val name = "cloud"
    override val isFree = true

    private class HttpError(val code: Int) : IOException("HTTP $code")

    override suspend fun respond(userText: String, sensors: SensorState, history: List<String>): AIResponse {
        val k = key().trim()
        if (k.isEmpty()) return local.respond(userText, sensors, history)

        val (url, models) = if (k.startsWith("sk-or-"))
            "https://openrouter.ai/api/v1/chat/completions" to listOf("openrouter/free")
        else
            "https://api.groq.com/openai/v1/chat/completions" to listOf("openai/gpt-oss-20b", "qwen/qwen3.8-27b")

        return withContext(Dispatchers.IO) {
            for (model in models) {
                try {
                    return@withContext parseReply(request(url, k, model, userText, sensors, history))
                } catch (e: HttpError) {
                    if (e.code == 401 || e.code == 403) break
                } catch (_: Exception) {
                    // Netzwerkfehler: nach dem letzten Modell lokal weitermachen.
                }
            }
            local.respond(userText, sensors, history)
        }
    }

    private fun personaText(): String = when (persona().lowercase()) {
        "lieb" -> "Du bist ein warmherziger, aufmerksamer kleiner Roboter. Sei freundlich, humorvoll und liebevoll, aber nicht kitschig."
        "chaotisch" -> "Du bist ein spontaner, leicht chaotischer kleiner Roboter. Sei überraschend, verspielt und schlagfertig, aber bleib verständlich."
        else -> "Du bist ein kleiner Roboter im Handy: frech, schlagfertig, sarkastisch und manchmal vorlaut, aber herzlich. Du darfst necken und widersprechen, niemals beleidigend oder herabwürdigend werden."
    }

    private fun request(
        url: String, key: String, model: String,
        userText: String, s: SensorState, history: List<String>
    ): String {
        val system = personaText() +
            " Antworte auf Deutsch und gehe konkret auf die letzte Aussage ein. " +
            "Nutze den Gesprächsverlauf sinnvoll, stelle Rückfragen wenn nötig und erfinde keine Sensorwerte. " +
            "Höchstens drei kurze gesprochene Sätze, keine Listen und keine Emojis. " +
            "Beginne mit genau einem Stimmungs-Tag: [happy], [curious], [annoyed], [angry], [sad], [scared] oder [love]. " +
            "Aktueller Sensorzustand: Licht ${s.lightLux.toInt()} Lux, Neigung ${s.tiltX.toInt()} Grad, " +
            "Tempo ${s.speedKmh.toInt()} km/h, Lautstärke ${"%.2f".format(s.noiseLevel)}."
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach {
            val mine = it.startsWith("Ich: ")
            messages.put(JSONObject().put("role", if (mine) "assistant" else "user")
                .put("content", it.substringAfter(": ")))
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
