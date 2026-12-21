package de.daniel.sensorapp

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Liest alle verfügbaren Sensoren aus und meldet Änderungen und Ereignisse.
 * Fehlende Sensoren werden still übersprungen.
 */
class SensorHub(
    context: Context,
    private val onState: (SensorState) -> Unit
) : SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private var state = SensorState()
    private var lastAccel = floatArrayOf(0f, 0f, 0f)
    private var shakeAvg = 0f
    private val locationListener = LocationListener { loc: Location ->
        update { it.copy(latitude = loc.latitude, longitude = loc.longitude, speedKmh = loc.speed * 3.6f) }
    }

    fun start() {
        listOf(
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_LIGHT,
            Sensor.TYPE_PROXIMITY, Sensor.TYPE_PRESSURE, Sensor.TYPE_MAGNETIC_FIELD
        ).forEach { type ->
            sm.getDefaultSensor(type)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        startLocation()
    }

    fun stop() {
        sm.unregisterListener(this)
        lm.removeUpdates(locationListener)
    }

    fun setNoise(level: Float) {
        update { it.copy(noiseLevel = level) }
    }

    fun setTouch(x: Float, y: Float, down: Boolean) {
        update { it.copy(touchX = x, touchY = y, touching = down) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
                // Seitliche Schräglage: aufrecht oder flach gehalten ergibt 0
                val tiltX = atan2(x, sqrt(y * y + z * z)) * 180f / Math.PI.toFloat()
                // Vor/zurück relativ zur normalen Handhaltung
                val tiltY = atan2(y, z) * 180f / Math.PI.toFloat() - 60f
                val delta = abs(x - lastAccel[0]) + abs(y - lastAccel[1]) + abs(z - lastAccel[2])
                lastAccel = floatArrayOf(x, y, z)
                shakeAvg = shakeAvg * 0.9f + delta * 0.1f
                val shake = (shakeAvg / 8f).coerceIn(0f, 1f)
                update { it.copy(tiltX = tiltX, tiltY = tiltY, shakeLevel = shake) }
            }
            Sensor.TYPE_GYROSCOPE -> {
                val v = event.values
                update { it.copy(rotation = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])) }
            }
            Sensor.TYPE_LIGHT -> update { it.copy(lightLux = event.values[0]) }
            Sensor.TYPE_PROXIMITY ->
                update { it.copy(proximityNear = event.values[0] < event.sensor.maximumRange) }
            Sensor.TYPE_PRESSURE -> update { it.copy(pressure = event.values[0]) }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val h = (atan2(event.values[1], event.values[0]) * 180f / Math.PI.toFloat() + 360f) % 360f
                update { it.copy(heading = h) }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun update(change: (SensorState) -> SensorState) {
        state = change(state)
        onState(state)
    }

    @Suppress("MissingPermission")
    private fun startLocation() {
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 2f, locationListener)
        }
    }
}
