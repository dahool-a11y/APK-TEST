package de.daniel.sensorapp

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import de.daniel.sensorapp.brain.SensorEvent as SensorEventKind
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Liest alle verfügbaren Sensoren aus und meldet Änderungen und Ereignisse.
 * Fehlende Sensoren werden still übersprungen.
 */
class SensorHub(
    context: Context,
    private val onState: (SensorState) -> Unit,
    private val onEvent: (SensorEventKind) -> Unit
) : SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private var state = SensorState()
    private var lastAccel = floatArrayOf(0f, 0f, 0f)
    private var shakeAvg = 0f
    private var wasDark = false
    private var wasBright = false
    private var wasNear = false
    private var wasTilted = false
    private var lastShakeEvent = 0L
    private var lastTiltEvent = 0L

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
                val tiltX = atan2(x, z) * 180f / Math.PI.toFloat()
                val tiltY = atan2(y, z) * 180f / Math.PI.toFloat()
                val delta = abs(x - lastAccel[0]) + abs(y - lastAccel[1]) + abs(z - lastAccel[2])
                lastAccel = floatArrayOf(x, y, z)
                shakeAvg = shakeAvg * 0.9f + delta * 0.1f
                val shake = (shakeAvg / 8f).coerceIn(0f, 1f)
                val tilted = abs(tiltX) > 35f || abs(tiltY) > 35f
                update { it.copy(tiltX = tiltX, tiltY = tiltY, shakeLevel = shake) }
                if (shake > 0.6f && System.currentTimeMillis() - lastShakeEvent > 3000) {
                    lastShakeEvent = System.currentTimeMillis()
                    onEvent(SensorEventKind.SHAKE)
                }
                if (tilted && !wasTilted && System.currentTimeMillis() - lastTiltEvent > 6000) {
                    lastTiltEvent = System.currentTimeMillis()
                    onEvent(SensorEventKind.TILTED)
                }
                wasTilted = tilted
            }
            Sensor.TYPE_LIGHT -> {
                val lux = event.values[0]
                update { it.copy(lightLux = lux) }
                val dark = lux < 10f
                val bright = lux > 2000f
                if (dark && !wasDark) onEvent(SensorEventKind.DARK)
                if (bright && !wasBright) onEvent(SensorEventKind.BRIGHT)
                wasDark = dark; wasBright = bright
            }
            Sensor.TYPE_PROXIMITY -> {
                val near = event.values[0] < event.sensor.maximumRange
                update { it.copy(proximityNear = near) }
                if (near && !wasNear) onEvent(SensorEventKind.NEAR)
                if (!near && wasNear) onEvent(SensorEventKind.FAR)
                wasNear = near
            }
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
