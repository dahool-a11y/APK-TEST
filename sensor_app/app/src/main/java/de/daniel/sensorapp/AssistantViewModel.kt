package de.daniel.sensorapp

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.daniel.sensorapp.brain.AIResponse
import de.daniel.sensorapp.brain.CloudBrain
import de.daniel.sensorapp.brain.EmotionEngine
import de.daniel.sensorapp.brain.Phrases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import de.daniel.sensorapp.voice.VoiceIn
import de.daniel.sensorapp.voice.VoiceOut
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UiState(
    val sensors: SensorState = SensorState(),
    val face: AIResponse = AIResponse("Hallo, ich bin bereit.", "happy", 0.6f),
    val talking: Boolean = false,
    val listening: Boolean = false,
    val heard: String = "",
    val persona: String = "frech",
    val samsungVoice: Boolean = false
)

/** Verbindet Sensoren, Gehirn, Stimme und Gehör. Während die App spricht, hört sie nicht zu. */
class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _ui = MutableStateFlow(
        UiState(
            persona = prefs.getString("persona", "frech") ?: "frech",
            samsungVoice = prefs.getBoolean("samsung", false)
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val emotions = EmotionEngine()
    private val brain = CloudBrain({ apiKey() }, { _ui.value.persona })
    private val history = mutableListOf<String>()
    private var ticker: Job? = null
    private var quietUntil = 0L
    private var thinking = false
    private var buttonPressed = false

    private val sensors = SensorHub(app, onState = { state ->
        _ui.value = _ui.value.copy(sensors = state)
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

    private var weatherJob: Job? = null

    init {
        Phrases.load(app.assets.open("sprueche.txt").bufferedReader().use { it.readText() })
        voice.use(engine(_ui.value.samsungVoice))
    }

    private fun engine(samsung: Boolean) = if (samsung) VoiceOut.SAMSUNG else null

    fun hasSamsungVoice() = voice.hasSamsung()

    fun setSamsungVoice(samsung: Boolean) {
        prefs.edit().putBoolean("samsung", samsung).apply()
        _ui.value = _ui.value.copy(samsungVoice = samsung)
        voice.use(engine(samsung))
    }

    fun testVoice() = present(AIResponse("So klinge ich jetzt. Besser?", "happy", 0.7f))

    fun apiKey(): String = prefs.getString("key", "") ?: ""

    fun saveApiKey(key: String) {
        prefs.edit().putString("key", key.trim()).apply()
    }

    fun setPersona(value: String) {
        prefs.edit().putString("persona", value).apply()
        _ui.value = _ui.value.copy(persona = value)
    }

    fun start() {
        sensors.start()
        ears.startContinuous()
        weatherJob?.cancel()
        weatherJob = viewModelScope.launch {
            while (isActive) {
                val s = _ui.value.sensors
                val w = if (s.latitude != null && s.longitude != null)
                    withContext(Dispatchers.IO) { Weather.fetch(s.latitude, s.longitude) } else null
                if (w != null) sensors.setWeather(w.first, w.second)
                delay(if (w != null) 900_000L else 10_000L)
            }
        }
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                sensors.poll()
                feel()
                delay(500)
            }
        }
    }

    fun stop() {
        ticker?.cancel()
        weatherJob?.cancel()
        sensors.stop()
        ears.stop()
        voice.stop()
    }

    /** Knopf: App unterbrechen und zuhören. */
    fun listen() {
        buttonPressed = true
        hush(15_000)
        voice.stop()
        _ui.value = _ui.value.copy(talking = false)
        ears.restart()
    }

    fun onTouch(x: Float, y: Float, down: Boolean, moving: Boolean) {
        sensors.setTouch(x, y, down)
        emotions.touch(x, y, down, moving, now())?.let {
            if (!_ui.value.talking && !thinking) present(it)
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun hush(ms: Long) {
        quietUntil = maxOf(quietUntil, now() + ms)
    }

    private fun feel() {
        val busy = _ui.value.talking || thinking || now() < quietUntil
        emotions.update(_ui.value.sensors, now(), busy)?.let { present(it) }
    }

    private fun onUserSpoke(text: String) {
        // Rauschen und Einwortfetzen ignorieren
        if (_ui.value.talking || thinking || (!buttonPressed && text.trim().split(" ").size < 2)) return
        buttonPressed = false
        thinking = true
        hush(20_000)
        _ui.value = _ui.value.copy(heard = text)
        viewModelScope.launch {
            val reply = emotions.hear(text, now())
                ?: brain.respond(text, _ui.value.sensors, history.takeLast(10))
            history += "Du: $text"
            history += "Ich: ${reply.text}"
            thinking = false
            hush(15_000)
            present(reply)
        }
    }

    private fun present(reply: AIResponse) {
        _ui.value = _ui.value.copy(face = reply)
        if (voice.speak(reply.text, reply.speed, reply.pitch)) ears.pause()
    }

    override fun onCleared() {
        sensors.stop()
        ears.shutdown()
        voice.shutdown()
        super.onCleared()
    }
}
