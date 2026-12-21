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
    val rotation: Float = 0f         // Drehgeschwindigkeit, rad/s      // 0..1, Mikrofonpegel
)
