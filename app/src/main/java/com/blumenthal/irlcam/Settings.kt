package com.blumenthal.irlcam

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/** Alle Einstellungen, nur lokal auf dem Handy gespeichert. */
/** Öffentliche Client-ID der bei Twitch registrierten Anwendung "IRL Cam 2" (Typ: öffentlich, ohne Secret). */
const val DEFAULT_CLIENT_ID = "bp7ln9lt5lbvvxsc4cqc0gfyz90tcy"

class Settings(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("irlcam", Context.MODE_PRIVATE)
    val logoFile = File(context.filesDir, "logo.png")

    private fun string(key: String, default: String = "") = prefs.getString(key, default) ?: default

    val cameraAddress get() = string("cameraAddress")
    val wifiSsid get() = string("wifiSsid")
    val wifiPassword get() = string("wifiPassword")
    val phoneIp get() = string("phoneIp").trim()
    val fullHd get() = prefs.getBoolean("fullHd", false)
    val streamKey get() = string("streamKey").trim()
    val useSrt get() = prefs.getBoolean("useSrt", false)
    val srtUrl get() = string("srtUrl").trim()
    val soundVolume get() = (string("soundVolume", "80").toIntOrNull() ?: 80).coerceIn(0, 100)

    class Reward(val local: String, val id: String, val title: String, val cost: Int)

    var rewards: List<Reward>
        get() = runCatching {
            val array = org.json.JSONArray(string("rewards", "[]"))
            (0 until array.length()).map {
                val o = array.getJSONObject(it)
                Reward(o.getString("local"), o.getString("id"), o.getString("title"), o.getInt("cost"))
            }
        }.getOrDefault(emptyList())
        set(value) {
            val array = org.json.JSONArray()
            value.forEach {
                array.put(org.json.JSONObject().put("local", it.local).put("id", it.id).put("title", it.title).put("cost", it.cost))
            }
            prefs.edit().putString("rewards", array.toString()).apply()
        }
    val testMode get() = prefs.getBoolean("testMode", true)
    val bitrateKbps get() = (string("bitrate", "3500").toIntOrNull() ?: 3500).coerceIn(800, 6000)
    /** Feinabgleich: positiv = Ton später, negativ = Ton früher. */
    /** Zusätzlicher Ton-Versatz, solange keine Vorschau läuft (Bildschirm aus). */
    val screenOffOffsetMs get() = (prefs.getString("screenOffOffset", "")?.trim()?.toIntOrNull() ?: 0).coerceIn(-500, 1000)
    val brbEnabled get() = prefs.getBoolean("brbEnabled", true)
    val brbText get() = string("brbText", "Bin gleich zurück").trim().ifEmpty { "Bin gleich zurück" }
    val batteryWarning get() = prefs.getBoolean("batteryWarning", true)
    /** Gewählte Sprachausgabe (Paketname) und Stimme; leer = Standard des Handys. */
    val ttsEngine get() = string("ttsEngine")
    val ttsVoice get() = string("ttsVoice")
    val batteryLimit get() = (string("batteryLimit", "20").trim().toIntOrNull() ?: 20).coerceIn(5, 50)
    val audioOffsetMs get() = (prefs.getString("audioOffset", "")?.trim()?.toIntOrNull() ?: 0).coerceIn(-500, 1000)
    val showDiagnostics get() = prefs.getBoolean("diagnostics", false)
    val bufferMs get() = (string("bufferMs", "500").toIntOrNull() ?: 500).coerceIn(0, 2000)
    val cameraBitrateKbps get() =
        string("cameraBitrate").toIntOrNull()?.coerceIn(1500, 8000) ?: if (fullHd) 6000 else 4000
    val channel get() = string("channel").trim().removePrefix("#").lowercase().filter { it.isLetterOrDigit() || it == '_' }
    /** Eigene Client-ID (optional); leer = die in der App eingebaute. */
    val clientId get() = string("clientId").trim().ifEmpty { DEFAULT_CLIENT_ID }

    val logoEnabled get() = prefs.getBoolean("logoEnabled", false)
    val logoPosition get() = prefs.getInt("logoPosition", 2)
    val logoWidth get() = (string("logoWidth", "15").toIntOrNull() ?: 15).coerceIn(5, 100)
    val textEnabled get() = prefs.getBoolean("textEnabled", false)
    val text get() = string("text")
    val textPosition get() = prefs.getInt("textPosition", 0)
    val clockEnabled get() = prefs.getBoolean("clockEnabled", false)
    val clockPosition get() = prefs.getInt("clockPosition", 1)
    val chatOverlay get() = prefs.getBoolean("chatOverlay", false)
    val chatPosition get() = prefs.getInt("chatPosition", 3)

    /** Zufälliger Schlüssel, damit nur unsere Kamera an die App senden kann. */
    val cameraKey: String
        get() = prefs.getString("cameraKey", null) ?: buildString {
            repeat(6) { append("abcdefghjkmnpqrstuvwxyz23456789".random()) }
        }.also { prefs.edit().putString("cameraKey", it).apply() }
}
