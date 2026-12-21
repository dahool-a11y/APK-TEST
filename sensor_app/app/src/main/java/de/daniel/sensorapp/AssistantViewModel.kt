package de.daniel.sensorapp

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.daniel.sensorapp.brain.AIProvider
import de.daniel.sensorapp.brain.AIResponse
import de.daniel.sensorapp.brain.CloudBrain
import de.daniel.sensorapp.brain.EmotionEngine
import de.daniel.sensorapp.voice.VoiceIn
import de.daniel.sensorapp.voice.VoiceOut
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class UiState(
    val sensors: SensorState = SensorState(),
    val face: AIResponse = AIResponse("Hallo, ich bin bereit.", "happy", 0.6f),
    val talking: Boolean = false,
    val listening: Boolean = false,
    val heard: String = "",
    val brainName: String = "lokal",
    val persona: String = "frech"
)

class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()
    private val main = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val brain: AIProvider = CloudBrain({ apiKey() }, persona = { _ui.value.persona })
    private var quietUntil = 0L
    private var thinking = false
    private var buttonPressed = false
    private val history = mutableListOf<String>()
    private val emotions = EmotionEngine()
    private var ticker: Job? = null

    fun apiKey(): String = prefs.getString("key", "") ?: ""
    fun saveApiKey(key: String) { prefs.edit().putString("key", key.trim()).apply() }

    fun setPersona(value: String) {
        val safe = value.takeIf { it in setOf("frech", "lieb", "chaotisch") } ?: "frech"
        prefs.edit().putString("persona", safe).apply()
        _ui.value = _ui.value.copy(persona = safe)
    }

    init {
        val saved = prefs.getString("persona", "frech") ?: "frech"
        _ui.value = _ui.value.copy(persona = saved.takeIf { it in setOf("frech", "lieb", "chaotisch") } ?: "frech")
    }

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

    private val voice = VoiceOut(app) { speaking ->
        main.post {
            _ui.value = _ui.value.copy(talking = speaking)
            if (speaking) ears.pause() else ears.resume()
        }
    }

    fun start() {
        sensors.start()
        ears.startContinuous()
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) { feel(); delay(500) }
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
            if (!_ui.value.talking && !thinking) present(it)
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun feel() {
        val busy = _ui.value.talking || thinking || now() < quietUntil
        emotions.update(_ui.value.sensors, now(), busy)?.let { present(it) }
    }

    private fun hush(ms: Long) { quietUntil = maxOf(quietUntil, now() + ms) }

    fun listen() {
        buttonPressed = true
        hush(15_000)
        voice.stop()
        _ui.value = _ui.value.copy(talking = false)
        ears.restart()
    }

    private fun onUserSpoke(text: String) {
        if (_ui.value.talking || thinking || (!buttonPressed && text.trim().split(Regex("\\s+")).size < 2)) return
        buttonPressed = false
        thinking = true
        hush(20_000)
        _ui.value = _ui.value.copy(heard = text)
        viewModelScope.launch {
            try {
                val reply = emotions.hear(text, now())
                    ?: brain.respond(text, _ui.value.sensors, history.takeLast(12))
                history += "Du: $text"
                history += "Ich: ${reply.text}"
                while (history.size > 24) history.removeAt(0)
                hush(15_000)
                present(reply)
            } catch (_: Exception) {
                present(AIResponse("Hoppla, da ist mir kurz das Gehirn abgestürzt. Sag's nochmal.", "confused"))
            } finally {
                thinking = false
            }
        }
    }

    private fun present(reply: AIResponse) {
        _ui.value = _ui.value.copy(face = reply)
        voice.speak(reply.text, speed = reply.speed, pitch = reply.pitch)
    }

    override fun onCleared() {
        sensors.stop()
        ears.shutdown()
        voice.shutdown()
        super.onCleared()
    }
}
