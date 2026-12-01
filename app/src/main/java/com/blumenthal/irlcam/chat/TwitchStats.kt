package com.blumenthal.irlcam.chat

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Zuschauer, Follower und Abos über die Twitch-API. Nur im Hintergrund aufrufen. */
object TwitchStats {
    data class Stats(
        val viewers: Int? = null,
        val followers: Int? = null,
        val subs: Int? = null,
        val problem: String = ""
    )

    fun fetch(auth: TwitchAuth, clientId: String, channel: String, wantSubs: Boolean): Stats {
        if (channel.isEmpty()) return Stats(problem = "Kein Kanalname eingetragen.")
        return try {
            val (login, token) = auth.credentials() ?: return Stats(problem = "Bitte bei Twitch anmelden.")
            fun get(path: String): Pair<Int, JSONObject?> {
                val connection = URL("https://api.twitch.tv/helix/$path").openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Client-Id", clientId)
                connection.setRequestProperty("Authorization", "Bearer $token")
                return try {
                    val status = connection.responseCode
                    status to if (status == 200) JSONObject(connection.inputStream.bufferedReader().readText()) else null
                } finally {
                    connection.disconnect()
                }
            }

            val (status, users) = get("users?login=$channel")
            if (users == null) return Stats(problem = "Twitch-Abfrage abgelehnt ($status). Client-ID prüfen.")
            val id = users.getJSONArray("data").optJSONObject(0)?.getString("id")
                ?: return Stats(problem = "Kanal $channel nicht gefunden.")

            val viewers = get("streams?user_login=$channel").second?.let {
                it.getJSONArray("data").optJSONObject(0)?.optInt("viewer_count") ?: 0
            }
            val followers = get("channels/followers?broadcaster_id=$id&first=1").second?.optInt("total")

            var subs: Int? = null
            var problem = ""
            if (wantSubs) {
                if (!login.equals(channel, ignoreCase = true)) {
                    problem = "Abos gibt es nur für den eigenen Kanal (angemeldet als $login)."
                } else {
                    val (code, json) = get("subscriptions?broadcaster_id=$id&first=1")
                    subs = json?.optInt("total")
                    if (code == 401) problem = "Für Abos einmal abmelden und neu anmelden."
                    else if (subs == null) problem = "Abos nicht abrufbar ($code). Nur ab Affiliate."
                }
            }
            Stats(viewers, followers, subs, problem)
        } catch (e: Exception) {
            Stats(problem = "Twitch nicht erreichbar.")
        }
    }
}
