package de.daniel.sensorapp

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.daniel.sensorapp.brain.AIResponse
import de.daniel.sensorapp.brain.EmotionEngine
import de.daniel.sensorapp.voice.XiaozhiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class UiState(
    val sensors: SensorState = SensorState(),
    val face: AIResponse = AIResponse("Hallo, ich bin bereit. Richte zuerst XIAOZHI ein.", "happy", 0.6f),
    val talking: Boolean = false,
    val listening: Boolean = false,
    val heard: String = "",
    val persona: String = "frech",
    val xiaozhiStatus: String = "Nicht verbunden",
    val xiaozhiDiagnostic: String = "",
    val xiaozhiConnected: Boolean = false,
    val activationCode: String = "",
    val activationMessage: String = "",
    val xiaozhiBusy: Boolean = false
)

class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val otaClient = XiaozhiOtaClient()
    private var activationChallenge: String = ""
    private var activationJob: Job? = null
    private var foreground = false
    private var quietUntil = 0L
    private val emotions = EmotionEngine()
    private var ticker: Job? = null

    private val xiaozhi = XiaozhiClient(
        context = app,
        onText = { text, emotion ->
            _ui.value = _ui.value.copy(face = AIResponse(text, emotion.ifBlank { "neutral" }, 0.85f))
        },
        onTranscript = { text ->
            _ui.value = _ui.value.copy(heard = text)
        },
        onSpeaking = { speaking ->
            _ui.value = _ui.value.copy(talking = speaking)
        },
        onListening = { listening ->
            _ui.value = _ui.value.copy(listening = listening)
        },
        onStatus = { status, connected ->
            _ui.value = _ui.value.copy(xiaozhiStatus = status, xiaozhiConnected = connected)
        },
        onError = { message ->
            // Keep diagnostics separate from the transient connection status; onClosed may
            // emit onStatus immediately after onError and must not hide the actual details.
            _ui.value = _ui.value.copy(
                xiaozhiDiagnostic = message,
                face = AIResponse(message, "confused", 0.75f)
            )
        },
        sensorContext = { sensorSummary() },
        persona = { _ui.value.persona },
        setPersona = { setPersona(it) }
    )

    private val sensors = SensorHub(app, onState = { state ->
        _ui.value = _ui.value.copy(sensors = state)
        feel()
    })

    init {
        val saved = prefs.getString("persona", "frech") ?: "frech"
        _ui.value = _ui.value.copy(
            persona = saved.takeIf { it in PERSONAS } ?: "frech"
        )
    }

    fun connectOfficialXiaozhi() {
        if (_ui.value.xiaozhiBusy) return
        activationJob?.cancel()
        activationChallenge = ""
        _ui.value = _ui.value.copy(activationCode = "", activationMessage = "", xiaozhiBusy = true, xiaozhiStatus = "Registriere Gerät beim offiziellen XIAOZHI-Dienst …", xiaozhiConnected = false)
        viewModelScope.launch {
            try {
                val config = withContext(Dispatchers.IO) { otaClient.fetchConfiguration(deviceId(), clientId()) }
                if (config.activationCode.isNotBlank()) {
                    activationChallenge = config.activationChallenge
                    if (activationChallenge.isBlank()) throw IllegalStateException("XIAOZHI lieferte keinen Aktivierungs-Challenge.")
                    _ui.value = _ui.value.copy(activationCode = config.activationCode, activationMessage = config.activationMessage.ifBlank { "Melde dich auf xiaozhi.me an und gib den sechsstelligen Code bei deinem Gerät ein." }, xiaozhiStatus = "Warte auf die Verknüpfung in deinem XIAOZHI-Konto …", xiaozhiBusy = false)
                    startActivationPolling()
                } else if (config.mqtt != null || config.websocketUrl.isNotBlank()) {
                    _ui.value = _ui.value.copy(activationCode = "", activationMessage = "", xiaozhiStatus = "XIAOZHI-Konfiguration erhalten", xiaozhiBusy = false)
                    connectXiaozhi(config)
                } else throw IllegalStateException("Der OTA-Dienst lieferte weder Aktivierungscode noch unterstützte Transport-Konfiguration.")
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(xiaozhiBusy = false, xiaozhiStatus = "XIAOZHI-Registrierung fehlgeschlagen: ${e.message ?: "Unbekannter Fehler"}")
            }
        }
    }

    private fun startActivationPolling() {
        if (activationChallenge.isBlank() || activationJob?.isActive == true) return
        activationJob = viewModelScope.launch {
            var attempts = 0
            while (isActive && attempts < 120) {
                delay(3000)
                attempts++
                try {
                    val activated = withContext(Dispatchers.IO) { otaClient.checkActivation(deviceId(), clientId(), activationChallenge) }
                    if (activated) {
                        _ui.value = _ui.value.copy(activationCode = "", activationMessage = "", xiaozhiBusy = true, xiaozhiStatus = "Gerät verknüpft. Lade Verbindung …")
                        val config = withContext(Dispatchers.IO) { otaClient.fetchConfiguration(deviceId(), clientId()) }
                        if (config.mqtt == null && config.websocketUrl.isBlank()) throw IllegalStateException("Keine MQTT- oder WebSocket-Konfiguration nach Aktivierung erhalten.")
                        activationChallenge = ""
                        _ui.value = _ui.value.copy(xiaozhiBusy = false, xiaozhiStatus = "Verbinde mit XIAOZHI …")
                        connectXiaozhi(config)
                        return@launch
                    }
                    _ui.value = _ui.value.copy(xiaozhiStatus = "Warte auf deine Eingabe auf xiaozhi.me … (Prüfung $attempts)")
                } catch (e: Exception) {
                    _ui.value = _ui.value.copy(xiaozhiStatus = "Aktivierungsprüfung fehlgeschlagen: ${e.message ?: "erneuter Versuch folgt"}")
                    delay(7000)
                }
            }
            if (isActive) _ui.value = _ui.value.copy(xiaozhiBusy = false, xiaozhiStatus = "Noch nicht verknüpft. Du kannst die Prüfung erneut starten.")
        }
    }

    fun checkOfficialActivation() {
        activationJob?.cancel()
        activationJob = null
        if (activationChallenge.isBlank()) connectOfficialXiaozhi() else startActivationPolling()
    }

    private fun connectXiaozhi(config: XiaozhiOtaClient.Configuration) {
        val mqtt = config.mqtt
        if (mqtt != null) {
            xiaozhi.connectMqtt(mqtt, deviceId(), clientId())
        } else {
            xiaozhi.connect(config.websocketUrl, config.websocketToken, deviceId(), clientId())
        }
    }

    private fun deviceId(): String {
        val existing = prefs.getString("xiaozhi_device_id", null)
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString().replace("-", "").take(12)
            .chunked(2).joinToString(":") { it.uppercase() }
        prefs.edit().putString("xiaozhi_device_id", generated).apply()
        return generated
    }

    private fun clientId(): String {
        val existing = prefs.getString("xiaozhi_client_id", null)
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString("xiaozhi_client_id", generated).apply()
        return generated
    }

    fun setPersona(value: String) {
        val safe = value.takeIf { it in PERSONAS } ?: "frech"
        prefs.edit().putString("persona", safe).apply()
        _ui.value = _ui.value.copy(persona = safe)
    }

    fun start() {
        foreground = true
        sensors.start()
        xiaozhi.setForeground(true)
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                feel()
                delay(500)
            }
        }
    }

    fun stop() {
        foreground = false
        ticker?.cancel()
        sensors.stop()
        xiaozhi.setForeground(false)
    }

    fun listen() {
        if (_ui.value.listening) {
            xiaozhi.stopListening()
        } else {
            xiaozhi.startListening()
        }
    }

    fun onTouch(x: Float, y: Float, down: Boolean, moving: Boolean) {
        sensors.setTouch(x, y, down)
        emotions.touch(x, y, down, moving, now())?.let { present(it) }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun feel() {
        val busy = _ui.value.talking || now() < quietUntil
        emotions.update(_ui.value.sensors, now(), busy)?.let { present(it) }
    }

    private fun present(reply: AIResponse) {
        _ui.value = _ui.value.copy(face = reply)
        quietUntil = maxOf(quietUntil, now() + 2500L)
    }

    private fun sensorSummary(): String {
        val s = _ui.value.sensors
        return "Licht ${s.lightLux.toInt()} Lux, Neigung ${s.tiltX.toInt()}°/${s.tiltY.toInt()}°, " +
            "Geschwindigkeit ${s.speedKmh.toInt()} km/h, Schütteln ${"%.2f".format(s.shakeLevel)}, " +
            "Lautstärke ${"%.2f".format(s.noiseLevel)}, Luftdruck ${"%.1f".format(s.pressure)} hPa, " +
            "Kompass ${s.heading.toInt()}°."
    }

    override fun onCleared() {
        sensors.stop()
        xiaozhi.shutdown()
        super.onCleared()
    }

    companion object {
        private val PERSONAS = setOf("frech", "lieb", "chaotisch")
    }
}
