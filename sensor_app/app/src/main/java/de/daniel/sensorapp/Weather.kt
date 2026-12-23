package de.daniel.sensorapp

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Aktuelles Wetter von Open-Meteo (gratis, ohne Schlüssel). Der Standort wird nur grob übertragen. */
object Weather {
    fun fetch(lat: Double, lon: Double): Pair<Float, Int>? = try {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code",
            lat, lon
        )
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        try {
            val now = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONObject("current")
            now.getDouble("temperature_2m").toFloat() to now.getInt("weather_code")
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }
}
