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
import de.daniel.sensorapp.brain.LevelJudge
import de.daniel.sensorapp.brain.Measure
import kotlin.math.abs
import de.daniel.sensorapp.brain.Reading
import de.daniel.sensorapp.brain.reading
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
    val mouthLevel: Float = 0f,
    val listening: Boolean = false,
    val heard: String = "",
    val persona: String = "frech",
    val samsungVoice: Boolean = false,
    val level: Reading? = null          // gesetzt = Wasserwaagen-Modus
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
    private val emotions = EmotionEngine(persona = { _ui.value.persona })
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
        // Befehle schon beim Teilergebnis ausführen, nicht erst am Satzende
        onPartial = { text -> if (_ui.value.level != null) command(text) },
        onLevel = { level -> sensors.setNoise(level) },
        onListening = { on -> _ui.value = _ui.value.copy(listening = on) },
        onSpeechStart = { hush(4_000) }
    )

    private val voice = VoiceOut(
        app,
        onSpeakingChanged = { speaking ->
            main.post {
                _ui.value = _ui.value.copy(talking = speaking, mouthLevel = if (speaking) _ui.value.mouthLevel else 0f)
                if (speaking) ears.pause() else ears.resume()
            }
        },
        onAudioLevel = { level ->
            main.post { _ui.value = _ui.value.copy(mouthLevel = level) }
        }
    )

    private var weatherJob: Job? = null
    private val judge = LevelJudge()

    /** Vom Bildschirm gemeldet: Oberkante zeigt nach rechts. */
    var flipped = false

    fun startLevel() {
        if (_ui.value.level != null) return
        _ui.value = _ui.value.copy(level = currentReading(), heard = "")
        present(judge.start(now(), _ui.value.sensors.falls, _ui.value.sensors.hits, ratedR()))
    }

    fun stopLevel() {
        if (_ui.value.level == null) return
        _ui.value = _ui.value.copy(level = null)
        hush(8_000)
        present(judge.end())
    }

    private fun rawReading(): Reading {
        val s = _ui.value.sensors
        return reading(s.gx, s.gy, s.gz, flipped)
    }

    private fun currentReading(): Reading {
        val r = rawReading()
        val key = if (r.flat) "flat" else "edge"
        return r.copy(x = r.x - prefs.getFloat(key + "X", 0f), y = r.y - prefs.getFloat(key + "Y", 0f))
    }

    /** Aktuelle Lage als gerade merken (gleicht Kamerahöcker und Sensorfehler aus). */
    fun calibrate() {
        val r = rawReading()
        val key = if (r.flat) "flat" else "edge"
        prefs.edit().putFloat(key + "X", r.x).putFloat(key + "Y", r.y).apply()
        present(judge.calibrated())
    }

    /** Sprachbefehle für die Wasserwaage. */
    private fun command(text: String): Boolean {
        val t = text.lowercase()
        val level = _ui.value.level != null
        val named = "wasserwaage" in t || "wasser waage" in t
        val quit = Regex("(fertig|beenden|\\bstopp?\\b|\\bschluss\\b|\\bende\\b|\\bnormal|waage aus)").containsMatchIn(t)
        when {
            level && quit -> stopLevel()
            level && listOf("kalibrier", "nullen").any { it in t } -> calibrate()
            !level && named -> startLevel()
            else -> return false
        }
        return true
    }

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
        _ui.value = _ui.value.copy(talking = false, mouthLevel = 0f)
        ears.restart()
    }

    fun onTouch(x: Float, y: Float, down: Boolean, moving: Boolean) {
        sensors.setTouch(x, y, down)
        if (_ui.value.level != null) return
        emotions.touch(x, y, down, moving, now())?.let {
            if (!_ui.value.talking && !thinking) present(it)
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun hush(ms: Long) {
        quietUntil = maxOf(quietUntil, now() + ms)
    }

    private fun feel() {
        if (_ui.value.level != null) {
            val r = currentReading()
            _ui.value = _ui.value.copy(level = r)
            val s = _ui.value.sensors
            val measure = Measure(
                off = r.off,
                side = if (r.flat) 0f else r.x,
                rotation = s.rotation,
                shake = s.shakeLevel,
                portrait = abs(s.gy) > abs(s.gx) + 3f && abs(s.gy) > abs(s.gz),
                faceDown = s.faceDown,
                dark = s.lightLux in 0f..9f,
                charging = s.charging == true,
                falls = s.falls,
                hits = s.hits
            )
            judge.update(measure, now(), busy = _ui.value.talking || now() < quietUntil, ratedR = ratedR())?.let { present(it) }
            return
        }
        val busy = _ui.value.talking || thinking || now() < quietUntil
        emotions.update(_ui.value.sensors, now(), busy)?.let { present(it) }
    }

    private fun onUserSpoke(text: String) {
        if (command(text)) return
        if (_ui.value.level != null) {
            if (!_ui.value.talking) judge.talkBack(text, now(), ratedR())?.let { present(it) }
            return
        }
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

    private fun ratedR() = _ui.value.persona == "rated_r"

    private fun present(reply: AIResponse) {
        _ui.value = _ui.value.copy(face = reply)
        val clip = reply.voiceAsset
        if (clip != null && voice.playClip(clip, reply.text, reply.speed, reply.pitch)) {
            ears.pause()
            return
        }
        if (voice.speak(reply.text, reply.speed, reply.pitch)) ears.pause()
    }

    override fun onCleared() {
        sensors.stop()
        ears.shutdown()
        voice.shutdown()
        super.onCleared()
    }
}
