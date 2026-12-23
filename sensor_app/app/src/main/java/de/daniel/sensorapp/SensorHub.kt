package de.daniel.sensorapp

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.SystemClock
import java.util.Calendar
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
    private var lastHit = 0L
    private var fallStart = 0L
    private var lastSpeed = 0f
    private var lastSpeedTime = 0L
    private var batteryRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            update {
                it.copy(
                    battery = if (level < 0) -1 else level * 100 / scale,
                    charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                    phoneTemp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
                )
            }
        }
    }
    private val locationListener = LocationListener { loc: Location ->
        val speed = loc.speed * 3.6f
        val t = SystemClock.elapsedRealtime()
        val dt = (t - lastSpeedTime) / 1000f
        val change = if (lastSpeedTime > 0 && dt in 0.5f..5f) (speed - lastSpeed) / dt else 0f
        lastSpeed = speed
        lastSpeedTime = t
        update {
            it.copy(
                latitude = loc.latitude, longitude = loc.longitude, speedKmh = speed,
                accels = it.accels + if (change > 8f && speed > 15f) 1 else 0,
                brakes = it.brakes + if (change < -11f && lastSpeed + 11f > 15f) 1 else 0
            )
        }
    }

    fun start() {
        listOf(
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_LIGHT,
            Sensor.TYPE_PROXIMITY, Sensor.TYPE_PRESSURE, Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_STEP_DETECTOR
        ).forEach { type ->
            sm.getDefaultSensor(type)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        startLocation()
        appContext.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batteryRegistered = true
    }

    /** Werte ohne eigene Meldung: Netz, Kopfhörer, Uhrzeit. Regelmäßig aufrufen. */
    fun poll() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val phones = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        }
        update {
            it.copy(
                online = cm.activeNetwork != null,
                headphones = phones,
                hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            )
        }
    }

    fun setWeather(temp: Float, code: Int) {
        update { it.copy(outsideTemp = temp, weatherCode = code) }
    }

    fun stop() {
        sm.unregisterListener(this)
        if (batteryRegistered) appContext.unregisterReceiver(batteryReceiver)
        batteryRegistered = false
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
                // Schlag: kurze, harte Spitze. Freier Fall: fast keine Schwerkraft.
                val force = sqrt(x * x + y * y + z * z)
                val t = SystemClock.elapsedRealtime()
                var hit = 0
                var fall = 0
                if (force > 30f && t - lastHit > 1000) { hit = 1; lastHit = t }
                if (force < 2.5f) {
                    if (fallStart == 0L) fallStart = t
                    else if (fallStart > 0 && t - fallStart > 150) { fall = 1; fallStart = -1 }
                } else fallStart = 0L
                update {
                    it.copy(
                        tiltX = tiltX, tiltY = tiltY, shakeLevel = shake,
                        // Geglättet, damit die Wasserwaage nicht zappelt
                        gx = it.gx * 0.85f + x * 0.15f, gy = it.gy * 0.85f + y * 0.15f, gz = it.gz * 0.85f + z * 0.15f,
                        hits = it.hits + hit, falls = it.falls + fall, faceDown = z < -8.5f
                    )
                }
            }
            Sensor.TYPE_GYROSCOPE -> {
                val v = event.values
                update { it.copy(rotation = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])) }
            }
            Sensor.TYPE_STEP_DETECTOR -> update { it.copy(steps = it.steps + 1) }
            Sensor.TYPE_LIGHT -> update { it.copy(lightLux = event.values[0]) }
            Sensor.TYPE_PROXIMITY ->
                update { it.copy(proximityNear = event.values[0] < event.sensor.maximumRange) }
            Sensor.TYPE_PRESSURE -> update { it.copy(pressure = event.values[0]) }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val heading = (atan2(event.values[1], event.values[0]) * 180f / Math.PI.toFloat() + 360f) % 360f
                val v = event.values
                val strength = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                update { it.copy(heading = heading, magnet = strength > 150f) }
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
                lm.requestLocationUpdates(provider, 1000L, 0f, locationListener)
            }
        } catch (_: SecurityException) { }
    }
}
