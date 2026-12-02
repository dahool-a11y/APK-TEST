package com.blumenthal.irlcam.chat

import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Twitch "Device Code Flow": Anmeldung ohne Passwort in der App. Nur im Hintergrund aufrufen. */
class TwitchAuth(private val prefs: SharedPreferences) {
    private val scopes = "chat:read chat:edit channel:read:subscriptions moderator:read:followers channel:read:redemptions channel:manage:redemptions bits:read"

    data class DeviceCode(val deviceCode: String, val userCode: String, val url: String, val interval: Int, val expiresIn: Int)

    fun requestDeviceCode(clientId: String): DeviceCode {
        val (status, json) = post("device", mapOf("client_id" to clientId, "scopes" to scopes))
        check(status == 200) { json.optString("message", "Fehler $status") }
        return DeviceCode(
            json.getString("device_code"),
            json.getString("user_code"),
            json.getString("verification_uri"),
            json.optInt("interval", 5),
            json.optInt("expires_in", 1800)
        )
    }

    /** true = angemeldet, false = noch nicht bestätigt. */
    fun pollToken(clientId: String, code: DeviceCode): Boolean {
        val (status, json) = post(
            "token",
            mapOf(
                "client_id" to clientId,
                "scopes" to scopes,
                "device_code" to code.deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
            )
        )
        if (status == 200) {
            store(json)
            val login = validate(json.getString("access_token")) ?: error("Token ungültig")
            // Der Kanal ist das angemeldete Konto: Ereignisse und Belohnungen gibt es nur dort
            prefs.edit().putString("chatLogin", login).putString("channel", login).apply()
            return true
        }
        val message = json.optString("message")
        check(message == "authorization_pending" || message == "slow_down") { message }
        return false
    }

    /** Liefert (Login, gültiges Token) oder null für anonymes Lesen. */
    @Synchronized // Chat und Statistik dürfen nicht gleichzeitig erneuern
    fun credentials(): Pair<String, String>? {
        val token = prefs.getString("chatToken", null) ?: return null
        validate(token)?.let { return it to token }
        val refresh = prefs.getString("chatRefresh", null) ?: return null
        val clientId = prefs.getString("clientId", "").orEmpty().trim().ifEmpty { com.blumenthal.irlcam.DEFAULT_CLIENT_ID }
        val (status, json) = post(
            "token",
            mapOf("client_id" to clientId, "grant_type" to "refresh_token", "refresh_token" to refresh)
        )
        if (status != 200) return null
        store(json)
        val newToken = json.getString("access_token")
        return validate(newToken)?.let { it to newToken }
    }

    fun logout() {
        prefs.edit().remove("chatToken").remove("chatRefresh").remove("chatLogin").apply()
    }

    private fun store(json: JSONObject) {
        prefs.edit()
            .putString("chatToken", json.getString("access_token"))
            .putString("chatRefresh", json.optString("refresh_token"))
            .apply()
    }

    private fun validate(token: String): String? {
        val connection = open("validate")
        connection.setRequestProperty("Authorization", "OAuth $token")
        return try {
            if (connection.responseCode != 200) null
            else JSONObject(connection.inputStream.bufferedReader().readText()).getString("login")
        } finally {
            connection.disconnect()
        }
    }

    private fun open(path: String): HttpURLConnection {
        val connection = URL("https://id.twitch.tv/oauth2/$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        return connection
    }

    private fun post(path: String, form: Map<String, String>): Pair<Int, JSONObject> {
        val connection = open(path)
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            val body = form.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
            connection.outputStream.use { it.write(body.toByteArray()) }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.readText().orEmpty()
            return status to JSONObject(text.ifEmpty { "{}" })
        } finally {
            connection.disconnect()
        }
    }
}
