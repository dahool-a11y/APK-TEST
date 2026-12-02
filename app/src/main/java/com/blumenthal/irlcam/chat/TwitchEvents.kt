package com.blumenthal.irlcam.chat

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Ereignisse des eigenen Kanals über Twitch EventSub (WebSocket): Follower, Abos, Bits, Raids, Kanalpunkte.
 * Alle Callbacks kommen aus einem Hintergrund-Thread.
 */
class TwitchEvents(
    private val auth: TwitchAuth,
    private val clientId: String,
    private val channel: String,
    private val listener: Listener
) {
    interface Listener {
        fun onEvent(kind: String, who: String, detail: String, id: String = "")
        fun onStatus(text: String)
        fun onLog(text: String)
    }

    @Volatile var running = false
        private set
    @Volatile private var socket: MiniWebSocket? = null
    private val seen = ArrayDeque<String>()
    @Volatile private var welcomed = false

    fun start() {
        running = true
        thread(name = "twitch-events", isDaemon = true) {
            var url = WS_URL
            var subscribe = true
            var delay = 2_000L
            while (running) {
                try {
                    val next = session(url, subscribe)
                    if (next != null) {
                        url = next
                        subscribe = false
                        continue
                    }
                } catch (e: Exception) {
                    if (running) listener.onLog("Ereignisse getrennt: ${e.javaClass.simpleName} ${e.message}")
                }
                url = WS_URL
                subscribe = true
                if (!running) break
                if (welcomed) delay = 2_000L
                welcomed = false
                listener.onStatus("Ereignisse: verbinde neu …")
                Thread.sleep(delay)
                delay = (delay * 2).coerceAtMost(30_000L)
            }
        }
    }

    fun stop() {
        running = false
        socket?.close()
    }

    /** Liefert die Adresse für einen Serverwechsel oder null bei Verbindungsende. */
    private fun session(url: String, subscribe: Boolean): String? {
        val ws = MiniWebSocket(url, 40_000)
        socket = ws
        ws.connect()
        try {
            while (running) {
                val text = ws.readText() ?: return null
                val json = JSONObject(text)
                val meta = json.getJSONObject("metadata")
                val payload = json.optJSONObject("payload")
                when (meta.getString("message_type")) {
                    "session_welcome" -> {
                        val session = payload!!.getJSONObject("session")
                        ws.setTimeout((session.optInt("keepalive_timeout_seconds", 10) + 8) * 1000)
                        welcomed = true
                        if (subscribe) {
                            if (!subscribeAll(session.getString("id"))) {
                                running = false
                                return null
                            }
                        }
                    }
                    "notification" -> {
                        val id = meta.optString("message_id")
                        if (id.isNotEmpty() && id in seen) continue
                        seen.addLast(id)
                        while (seen.size > 50) seen.removeFirst()
                        handle(payload!!)
                    }
                    "session_reconnect" -> return payload!!.getJSONObject("session").getString("reconnect_url")
                    "revocation" -> listener.onLog("Ereignis widerrufen: ${payload?.optJSONObject("subscription")?.optString("type")}")
                }
            }
        } finally {
            ws.close()
        }
        return null
    }

    private class Sub(val type: String, val version: String, val condition: JSONObject)

    private fun subscribeAll(sessionId: String): Boolean {
        val (login, token) = auth.credentials() ?: run {
            listener.onStatus("Ereignisse: bitte bei Twitch anmelden")
            return false
        }
        if (!login.equals(channel, ignoreCase = true)) {
            listener.onStatus("Ereignisse gibt es nur für den eigenen Kanal (angemeldet als $login)")
            return false
        }
        val id = userId(token) ?: run {
            listener.onStatus("Ereignisse: Kanal nicht gefunden")
            return false
        }
        fun broadcaster() = JSONObject().put("broadcaster_user_id", id)
        val subs = listOf(
            Sub("channel.follow", "2", broadcaster().put("moderator_user_id", id)),
            Sub("channel.subscribe", "1", broadcaster()),
            Sub("channel.subscription.message", "1", broadcaster()),
            Sub("channel.subscription.gift", "1", broadcaster()),
            Sub("channel.cheer", "1", broadcaster()),
            Sub("channel.raid", "1", JSONObject().put("to_broadcaster_user_id", id)),
            Sub("channel.channel_points_custom_reward_redemption.add", "1", broadcaster())
        )
        var ok = 0
        var denied = false
        for (sub in subs) {
            val code = create(token, sub, sessionId)
            if (code in 200..299) ok++ else {
                listener.onLog("Ereignis ${sub.type} nicht abonniert (HTTP $code)")
                if (code == 401 || code == 403) denied = true
            }
        }
        listener.onStatus(
            if (ok == 0) "Ereignisse: abgelehnt. Im Setup einmal abmelden und neu anmelden (neue Berechtigungen)"
            else "Ereignisse aktiv ($ok von ${subs.size})" + if (denied) ", einige brauchen Affiliate oder neue Anmeldung" else ""
        )
        return ok > 0
    }

    private fun userId(token: String): String? {
        val connection = URL("https://api.twitch.tv/helix/users?login=$channel").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Client-Id", clientId)
        connection.setRequestProperty("Authorization", "Bearer $token")
        return try {
            if (connection.responseCode != 200) null
            else JSONObject(connection.inputStream.bufferedReader().readText())
                .getJSONArray("data").optJSONObject(0)?.getString("id")
        } finally {
            connection.disconnect()
        }
    }

    private fun create(token: String, sub: Sub, sessionId: String): Int {
        val connection = URL("https://api.twitch.tv/helix/eventsub/subscriptions").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Client-Id", clientId)
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject()
            .put("type", sub.type)
            .put("version", sub.version)
            .put("condition", sub.condition)
            .put("transport", JSONObject().put("method", "websocket").put("session_id", sessionId))
        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    private fun handle(payload: JSONObject) {
        val type = payload.getJSONObject("subscription").getString("type")
        val e = payload.getJSONObject("event")
        val name = e.optString("user_name").ifEmpty { "Jemand" }
        val anonymous = e.optBoolean("is_anonymous")
        when (type) {
            "channel.follow" -> listener.onEvent("follow", name, "")
            "channel.subscribe" -> if (!e.optBoolean("is_gift")) listener.onEvent("sub", name, "")
            "channel.subscription.message" -> listener.onEvent("sub", name, "")
            "channel.subscription.gift" ->
                listener.onEvent("sub", if (anonymous) "Anonym" else name, "${e.optInt("total")} Geschenk-Abos")
            "channel.cheer" -> listener.onEvent("cheer", if (anonymous) "Anonym" else name, "${e.optInt("bits")} Bits")
            "channel.raid" ->
                listener.onEvent("raid", e.optString("from_broadcaster_user_name"), "${e.optInt("viewers")} Zuschauer")
            "channel.channel_points_custom_reward_redemption.add" ->
                listener.onEvent(
                    "redeem", name, e.optJSONObject("reward")?.optString("title").orEmpty(),
                    e.optJSONObject("reward")?.optString("id").orEmpty()
                )
        }
    }

    companion object {
        private const val WS_URL = "wss://eventsub.wss.twitch.tv/ws"
    }
}
