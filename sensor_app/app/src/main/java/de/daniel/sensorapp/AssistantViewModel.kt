package de.daniel.sensorapp

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.daniel.sensorapp.brain.AIProvider
import de.daniel.sensorapp.brain.AIResponse
import de.daniel.sensorapp.brain.LocalBrain
import de.daniel.sensorapp.brain.SensorEvent
import de.daniel.sensorapp.voice.VoiceIn
import de.daniel.sensorapp.voice.VoiceOut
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
    val brainName: String = "lokal"
)

/**
 * Verbindet Sensoren, Gehirn, Stimme und Gehör. Während die App spricht, hört sie nicht zu,
 * damit sie nicht auf sich selbst reagiert.
 */
class AssistantViewModel(app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val brain: AIProvider = LocalBrain()
    private val history = mutableListOf<String>()

    private val sensors = SensorHub(
        app,
        onState = { s -> _ui.value = _ui.value.copy(sensors = s) },
        onEvent = { ev -> onSensorEvent(ev) }
    )

    private val ears = VoiceIn(
        app,
        onText = { text -> onUserSpoke(text) },
        onLevel = { level -> sensors.setNoise(level) },
        onListening = { on -> _ui.value = _ui.value.copy(listening = on) }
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
    }

    fun stop() {
        sensors.stop()
        ears.stop()
    }

    fun onTouch(x: Float, y: Float, down: Boolean) = sensors.setTouch(x, y, down)

    fun listen() = ears.listenOnce()

    private fun onUserSpoke(text: String) {
        // Rauschen und Einwortfetzen ignorieren
        if (_ui.value.talking || text.trim().split(" ").size < 2) return
        _ui.value = _ui.value.copy(heard = text)
        viewModelScope.launch {
            val reply = brain.respond(text, _ui.value.sensors, history.takeLast(10))
            history += "Du: $text"
            history += "Ich: ${reply.text}"
            present(reply)
        }
    }

    private fun onSensorEvent(event: SensorEvent) {
        if (_ui.value.talking) return
        val reply = brain.reactTo(event, _ui.value.sensors) ?: return
        present(reply)
    }

    /** Gesicht zeigt die Emotion, Stimme spricht den Text. */
    private fun present(reply: AIResponse) {
        _ui.value = _ui.value.copy(face = reply)
        voice.speak(reply.text, speed = 1.0f, pitch = 1.0f)
    }

    override fun onCleared() {
        sensors.stop()
        ears.shutdown()
        voice.shutdown()
        super.onCleared()
    }
}
