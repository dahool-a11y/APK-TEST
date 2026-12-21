package de.daniel.sensorapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Liest alle verfügbaren Sensoren aus und meldet Änderungen und Ereignisse.
 * Fehlende Sensoren und nicht erteilte Standortberechtigungen werden übersprungen.
 */
class SensorHub(
    context: Context,
    private val onState: (SensorState) -> Unit
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sm = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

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
        try { lm.removeUpdates(locationListener) } catch (_: SecurityException) { }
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
                val tiltX = atan2(x, sqrt(y * y + z * z)) * 180f / Math.PI.toFloat()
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
                val heading = (atan2(event.values[1], event.values[0]) * 180f / Math.PI.toFloat() + 360f) % 360f
                update { it.copy(heading = heading) }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun update(change: (SensorState) -> SensorState) {
        state = change(state)
        onState(state)
    }

    private fun startLocation() {
        val fine = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return

        val provider = if (fine) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
        try {
            if (lm.isProviderEnabled(provider)) {
                lm.requestLocationUpdates(provider, 2000L, 2f, locationListener)
            }
        } catch (_: SecurityException) { }
    }
}
