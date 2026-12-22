package de.daniel.sensorapp

import android.os.Build
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Official XiaoZhi OTA provisioning for an Android-based virtual device.
 * Firmware download/update is intentionally not requested by this app.
 */
class XiaozhiOtaClient {
    data class Configuration(
        val activationCode: String = "",
        val activationMessage: String = "",
        val websocketUrl: String = "",
        val websocketToken: String = "",
        val activationChallenge: String = ""
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    fun fetchConfiguration(deviceId: String, clientId: String): Configuration {
        val body = JSONObject()
            .put("version", 2)
            .put("language", "de-DE")
            .put("mac_address", deviceId)
            .put("uuid", clientId)
            .put("chip_model_name", Build.HARDWARE.ifBlank { "android" })
            .put("application", JSONObject()
                .put("name", "sensor-assistent")
                .put("version", "0.3.0"))
            .put("board", JSONObject()
                .put("type", "sensor-assistent-android")
                .put("name", "Sensor-Assistent Android")
                .put("manufacturer", Build.MANUFACTURER))
            .put("protocol", JSONObject().put(
                "features",
                JSONObject()
                    .put("mcp", true)
                    .put("mcp_20260728", true)
                    .put("udp_probe", false)
                    .put("aec", false)
                    .put("glyph_push", false)
            ))

        val json = post(OTA_URL, body, deviceId, clientId, allowPending = false)
            ?: throw IOException("Der OTA-Dienst hat keine Konfiguration zurückgegeben.")
        val activation = json.optJSONObject("activation")
        val websocket = json.optJSONObject("websocket")
        return Configuration(
            activationCode = activation?.optString("code").orEmpty(),
            activationMessage = activation?.optString("message").orEmpty(),
            websocketUrl = websocket?.optString("url").orEmpty(),
            websocketToken = websocket?.optString("token").orEmpty(),
            activationChallenge = activation?.optString("challenge").orEmpty()
        )
    }

    /** HTTP 202 means pending; HTTP 200 means the account binding is complete. */
    fun checkActivation(deviceId: String, clientId: String, challenge: String): Boolean {
        // Activation-Version 1 does not send the challenge in the request body.
        // The challenge is used by v2 only together with a provisioned serial/HMAC proof.
        val response = post("${OTA_URL}activate", JSONObject(), deviceId, clientId, allowPending = true)
            ?: return false
        return true
    }

    private fun post(
        url: String,
        json: JSONObject,
        deviceId: String,
        clientId: String,
        allowPending: Boolean
    ): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("Device-Id", deviceId)
            .header("Client-Id", clientId)
            .header("User-Agent", "Sensor-Assistent-Android/0.3.0")
            .header("Accept-Language", "de-DE")
            .header("Activation-Version", "1")
            .header("Content-Type", "application/json")
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        http.newCall(request).execute().use { response ->
            if (allowPending && response.code == 202) return null
            val text = response.body?.string().orEmpty()
            if (allowPending && response.code != 200) {
                throw IOException("Aktivierung erwartet HTTP 200, erhalten: ${response.code}${if (text.isBlank()) "" else ": ${text.take(240)}"}")
            }
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}${if (text.isBlank()) "" else ": ${text.take(240)}"}")
            }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    companion object {
        private const val OTA_URL = "https://api.tenclass.net/xiaozhi/ota/"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
