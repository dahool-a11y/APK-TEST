package de.daniel.sensorapp

/** Gemeinsamer Zustand aller Sensoren, aus dem die UI und die Reaktionen lesen. */
data class SensorState(
    val tiltX: Float = 0f,          // Neigung links/rechts, aus Beschleunigung
    val tiltY: Float = 0f,          // Neigung vor/zurück
    val shakeLevel: Float = 0f,     // 0..1, Stärke der letzten Schüttelbewegung
    val lightLux: Float = -1f,       // Umgebungshelligkeit
    val proximityNear: Boolean = false,
    val pressure: Float = 0f,       // hPa, Barometer
    val heading: Float = 0f,        // Grad, Kompass
    val latitude: Double? = null,
    val longitude: Double? = null,
    val speedKmh: Float = 0f,
    val touchX: Float = 0f,
    val touchY: Float = 0f,
    val touching: Boolean = false,
    val noiseLevel: Float = 0f,
    val gx: Float = 0f,
    val gy: Float = 0f,
    val gz: Float = 9.81f,
    val hits: Int = 0,               // Zähler Schläge
    val falls: Int = 0,              // Zähler freier Fall
    val steps: Int = 0,
    val accels: Int = 0,
    val brakes: Int = 0,
    val faceDown: Boolean = false,
    val magnet: Boolean = false,
    val battery: Int = -1,
    val charging: Boolean? = null,
    val phoneTemp: Float = 0f,
    val online: Boolean = true,
    val headphones: Boolean? = null,
    val hour: Int = -1,
    val outsideTemp: Float? = null,
    val weatherCode: Int = -1,
    val rotation: Float = 0f         // Drehgeschwindigkeit, rad/s      // 0..1, Mikrofonpegel
)
