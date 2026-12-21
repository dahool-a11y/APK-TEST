package de.daniel.sensorapp

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.daniel.sensorapp.brain.AIResponse
import de.daniel.sensorapp.brain.EmotionEngine
import de.daniel.sensorapp.voice.VoiceIn
import de.daniel.sensorapp.voice.XiaozhiClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
    val xiaozhiConnected: Boolean = false
)

class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = kotlinx.coroutines.flow.MutableStateFlow(UiState())
    val ui: kotlinx.coroutines.flow.StateFlow<UiState> = _ui.asStateFlow()
    private val main = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var quietUntil = 0L
    private var thinking = false
    private var buttonPressed = false
    private val emotions = EmotionEngine()
    private var ticker: kotlinx.coroutines.Job? = null

    private val xiaozhi = XiaozhiClient(
        onText = { text, emotion ->
            main.post {
                _ui.value = _ui.value.copy(
                    face = AIResponse(text, emotion.ifBlank { "neutral" }, 0.85f)
                )
            }
        },
        onSpeaking = { speaking ->
            main.post {
                _ui.value = _ui.value.copy(talking = speaking)
                if (speaking) {
                    thinking = false
                    ears.pause()
                } else {
                    ears.resume()
                }
            }
        },
        onStatus = { status, connected ->
            main.post {
                _ui.value = _ui.value.copy(xiaozhiStatus = status, xiaozhiConnected = connected)
            }
        },
        onError = { message ->
            main.post {
                thinking = false
                ears.resume()
                _ui.value = _ui.value.copy(
                    xiaozhiStatus = message,
                    face = AIResponse(message, "confused", 0.75f)
                )
            }
        },
        sensorContext = { sensorSummary() },
        persona = { _ui.value.persona },
        setPersona = { setPersona(it) }
    )

    private val sensors = SensorHub(app, onState = { s ->
        _ui.value = _ui.value.copy(sensors = s)
        feel()
    })

    private val ears = VoiceIn(
        app,
        onText = { text -> onUserSpoke(text) },
        onLevel = { level -> sensors.setNoise(level) },
        onListening = { on -> _ui.value = _ui.value.copy(listening = on) },
        onSpeechStart = { hush(4_000) }
    )

    init {
        val saved = prefs.getString("persona", "frech") ?: "frech"
        _ui.value = _ui.value.copy(
            persona = saved.takeIf { it in setOf("frech", "lieb", "chaotisch") } ?: "frech"
        )
    }

    fun xiaozhiUrl(): String = prefs.getString("xiaozhi_url", "wss://ws.xiaozhi.ai") ?: "wss://ws.xiaozhi.ai"
    fun xiaozhiToken(): String = prefs.getString("xiaozhi_token", "") ?: ""

    fun connectXiaozhi(url: String = xiaozhiUrl(), token: String = xiaozhiToken()) {
        val cleanUrl = url.trim()
        prefs.edit().putString("xiaozhi_url", cleanUrl)
            .putString("xiaozhi_token", token.trim()).apply()
        xiaozhi.connect(cleanUrl, token.trim(), deviceId(), clientId())
    }

    private fun deviceId(): String {
        val existing = prefs.getString("xiaozhi_device_id", null)
        if (!existing.isNullOrBlank()) return existing
        val raw = UUID.randomUUID().toString().replace("-", "").take(12)
        val generated = raw.chunked(2).joinToString(":") { it.uppercase() }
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
        val safe = value.takeIf { it in setOf("frech", "lieb", "chaotisch") } ?: "frech"
        prefs.edit().putString("persona", safe).apply()
        _ui.value = _ui.value.copy(persona = safe)
    }

    fun start() {
        sensors.start()
        ears.startContinuous()
        if (xiaozhiUrl().isNotBlank() && xiaozhiToken().isNotBlank() && !_ui.value.xiaozhiConnected) {
            connectXiaozhi()
        }
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                feel()
                delay(500)
            }
        }
    }

    fun stop() {
        ticker?.cancel()
        sensors.stop()
        ears.stop()
    }

    fun onTouch(x: Float, y: Float, down: Boolean, moving: Boolean) {
        sensors.setTouch(x, y, down)
        emotions.touch(x, y, down, moving, now())?.let {
            if (!_ui.value.talking && !thinking) present(it, askRemote = true)
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun feel() {
        val busy = _ui.value.talking || thinking || now() < quietUntil
        emotions.update(_ui.value.sensors, now(), busy)?.let {
            present(it, askRemote = true)
        }
    }

    private fun hush(ms: Long) {
        quietUntil = maxOf(quietUntil, now() + ms)
    }

    fun listen() {
        buttonPressed = true
        hush(15_000)
        ears.restart()
    }

    private fun onUserSpoke(text: String) {
        if (_ui.value.talking || thinking || (!buttonPressed && text.trim().split(Regex("\\s+")).size < 2)) return
        buttonPressed = false
        thinking = true
        hush(20_000)
        _ui.value = _ui.value.copy(
            heard = text,
            face = AIResponse("Moment, ich denke nach …", "curious", 0.6f)
        )
        ears.pause()
        if (!xiaozhi.sendText(text)) {
            thinking = false
            ears.resume()
            return
        }
        viewModelScope.launch {
            delay(25_000)
            if (thinking) {
                thinking = false
                ears.resume()
            }
        }
    }

    private fun present(reply: AIResponse, askRemote: Boolean = false) {
        _ui.value = _ui.value.copy(face = reply)
        if (askRemote && xiaozhi.isConnected()) {
            xiaozhi.sendText("Ein Ereignis am Smartphone: ${reply.text} Reagiere spontan darauf.")
        }
    }

    private fun sensorSummary(): String {
        val s = _ui.value.sensors
        return "Licht ${s.lightLux.toInt()} Lux, Neigung ${s.tiltX.toInt()}°/${s.tiltY.toInt()}°, " +
            "Geschwindigkeit ${s.speedKmh.toInt()} km/h, Schütteln ${"%.2f".format(s.shakeLevel)}, " +
            "Lautstärke ${"%.2f".format(s.noiseLevel)}."
    }

    override fun onCleared() {
        sensors.stop()
        ears.shutdown()
        xiaozhi.shutdown()
        super.onCleared()
    }
}
