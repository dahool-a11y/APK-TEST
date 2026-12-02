package com.blumenthal.irlcam.chat

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Legt Kanalpunkte-Belohnungen im eigenen Kanal an und löscht sie. Nur im Hintergrund aufrufen. */
object TwitchRewards {
    class Result(val id: String? = null, val error: String = "")

    private fun call(method: String, url: String, clientId: String, token: String, body: JSONObject? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.requestMethod = method
        connection.setRequestProperty("Client-Id", clientId)
        connection.setRequestProperty("Authorization", "Bearer $token")
        return try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            status to (stream?.bufferedReader()?.readText().orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    /** (Kanal-ID, Token) oder ein Fehlertext. */
    private fun prepare(auth: TwitchAuth, clientId: String, channel: String): Pair<Pair<String, String>?, String> {
        val (login, token) = auth.credentials() ?: return null to "Bitte bei Twitch anmelden."
        if (!login.equals(channel, ignoreCase = true)) return null to "Belohnungen gibt es nur im eigenen Kanal (angemeldet als $login)."
        val (status, text) = call("GET", "https://api.twitch.tv/helix/users?login=$channel", clientId, token)
        if (status != 200) return null to "Twitch lehnt ab (HTTP $status). Client-ID prüfen."
        val id = JSONObject(text).getJSONArray("data").optJSONObject(0)?.getString("id")
            ?: return null to "Kanal nicht gefunden."
        return (id to token) to ""
    }

    private fun explain(status: Int, text: String): String {
        val message = runCatching { JSONObject(text).optString("message") }.getOrDefault("")
        return when {
            status == 401 -> "Berechtigung fehlt: im Setup einmal abmelden und neu anmelden."
            status == 403 -> "Nur ab Affiliate oder Partner möglich."
            message.contains("DUPLICATE", ignoreCase = true) -> "Eine Belohnung mit diesem Namen gibt es schon."
            else -> "Twitch meldet HTTP $status. $message".trim()
        }
    }

    fun create(auth: TwitchAuth, clientId: String, channel: String, title: String, cost: Int): Result {
        return try {
            val (ready, problem) = prepare(auth, clientId, channel)
            if (ready == null) return Result(error = problem)
            val (id, token) = ready
            val body = JSONObject().put("title", title).put("cost", cost).put("is_enabled", true)
            val (status, text) = call("POST", "https://api.twitch.tv/helix/channel_points/custom_rewards?broadcaster_id=$id", clientId, token, body)
            if (status == 200) Result(id = JSONObject(text).getJSONArray("data").getJSONObject(0).getString("id"))
            else Result(error = explain(status, text))
        } catch (e: Exception) {
            Result(error = "Twitch nicht erreichbar.")
        }
    }

    /** Leerer Text = gelöscht (oder gab es bei Twitch nicht mehr). */
    fun delete(auth: TwitchAuth, clientId: String, channel: String, rewardId: String): String {
        return try {
            val (ready, problem) = prepare(auth, clientId, channel)
            if (ready == null) return problem
            val (id, token) = ready
            val (status, text) = call("DELETE", "https://api.twitch.tv/helix/channel_points/custom_rewards?broadcaster_id=$id&id=$rewardId", clientId, token)
            if (status == 204 || status == 404) "" else explain(status, text)
        } catch (e: Exception) {
            "Twitch nicht erreichbar."
        }
    }
}
