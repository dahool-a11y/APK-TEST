package de.daniel.sensorapp.brain

import de.daniel.sensorapp.SensorState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.random.Random

enum class Stimulus { SHAKE, TILT, DARK, BRIGHT, NEAR, LOUD, SPIN, FAST, ALTITUDE, STROKE, POKE, BORED,
    HIT, FALL, FACEDOWN, ACCEL, BRAKE, MOVED, WALK, BATTERY_LOW, BATTERY_FULL, PLUGGED, UNPLUGGED,
    PHONE_HOT, RAIN, SNOW, STORM, COLD, HEAT, OFFLINE, HEADPHONES, NIGHT, MORNING, MAGNET }

/** Stimmung mit Gedächtnis, jeweils 0..1. */
data class Mood(val anger: Float = 0f, val fear: Float = 0f, val affection: Float = 0f)

/**
 * Emotionssystem ohne Android-Abhängigkeit. Jeder Reiz hat eine eigene "Hitze", die bei
 * Wiederholung oder Dauer steigt und langsam abklingt. Liefert nur Daten (AIResponse).
 */
class EmotionEngine(private val random: Random = Random.Default, private val persona: () -> String = { "frech" }) {

    var mood = Mood()
        private set

    private val heat = mutableMapOf<Stimulus, Float>()
    private val heatTime = mutableMapOf<Stimulus, Long>()
    private val since = mutableMapOf<Stimulus, Long>()      // aktive Zustände
    private val lastFired = mutableMapOf<Stimulus, Long>()
    private val lastLine = mutableMapOf<String, String>()
    private var moodTime = 0L
    private var lastSpoke = -100_000L
    private var lastActivity = -1L
    private var pressureRef = 0f
    private var prev: SensorState? = null
    private var stepRef = 0
    private var latRef: Double? = null
    private var lonRef = 0.0
    private var info = SensorState()
    private var touchX = 0f
    private var touchY = 0f
    private var path = 0f
    private var stroke = 0f
    private val taps = mutableListOf<Long>()

    /** Regelmäßig mit dem Sensorzustand aufrufen. busy = App spricht gerade (zählt, sagt aber nichts). */
    fun update(s: SensorState, now: Long, busy: Boolean = false): AIResponse? {
        info = s
        if (lastActivity < 0) lastActivity = now
        decayMood(now)
        val fired = mutableListOf<Pair<Stimulus, Boolean>>()   // Reiz, hält noch an

        fun condition(st: Stimulus, on: Boolean, repeatMs: Long, strength: Float, cooldown: Long) {
            if (!on) { since.remove(st); return }
            val started = since[st]
            val last = lastFired[st] ?: -100_000L
            if (started == null) {
                since[st] = now
                if (now - last >= cooldown) { fire(st, strength, now); fired += st to false }
            } else if (now - last >= repeatMs) {
                fire(st, strength, now); fired += st to true
            }
        }

        condition(Stimulus.SHAKE, s.shakeLevel > 0.55f, 3000, 0.6f + s.shakeLevel, 2000)
        condition(Stimulus.SPIN, s.rotation > 3.5f, 4000, 1f, 4000)
        condition(Stimulus.TILT, abs(s.tiltX) > 35f, 8000, 0.6f + abs(s.tiltX) / 90f, 4000)
        condition(Stimulus.DARK, s.lightLux in 0f..9f, 12000, 1f, 5000)
        condition(Stimulus.BRIGHT, s.lightLux > 5000f, 12000, 1f, 5000)
        condition(Stimulus.NEAR, s.proximityNear, 9000, 1f, 4000)
        condition(Stimulus.FAST, s.speedKmh > 30f, 30000, 0.5f + s.speedKmh / 100f, 30000)

        val long = 600_000L
        condition(Stimulus.FACEDOWN, s.faceDown, 20000, 1f, 5000)
        condition(Stimulus.MAGNET, s.magnet, 15000, 1f, 8000)
        condition(Stimulus.BATTERY_LOW, s.battery in 0..15 && s.charging == false, 180_000, 1.3f, 60000)
        condition(Stimulus.BATTERY_FULL, s.battery >= 100 && s.charging == true, long, 1f, long)
        condition(Stimulus.PHONE_HOT, s.phoneTemp >= 40f, 120_000, 1.3f, 60000)
        condition(Stimulus.OFFLINE, !s.online, 90000, 1f, 30000)
        condition(Stimulus.NIGHT, s.hour in 0..4, long, 1f, long)
        condition(Stimulus.MORNING, s.hour in 5..7, long * 3, 1f, long * 3)
        condition(Stimulus.STORM, s.weatherCode >= 95, long * 2, 1f, long)
        condition(Stimulus.SNOW, s.weatherCode in 71..77 || s.weatherCode in 85..86, long * 3, 1f, long * 2)
        condition(Stimulus.RAIN, s.weatherCode in 51..67 || s.weatherCode in 80..82, long * 3, 1f, long * 2)
        condition(Stimulus.COLD, s.outsideTemp?.let { it < 0f } == true, long * 3, 1f, long * 2)
        condition(Stimulus.HEAT, s.outsideTemp?.let { it > 27f } == true, long * 3, 1f, long * 2)

        fun event(st: Stimulus, on: Boolean, strength: Float = 1f) {
            if (on) { fire(st, strength, now); fired += st to false }
        }
        prev?.let { p ->
            event(Stimulus.HIT, s.hits > p.hits, 1.2f)
            event(Stimulus.FALL, s.falls > p.falls, 1.5f)
            event(Stimulus.ACCEL, s.accels > p.accels)
            event(Stimulus.BRAKE, s.brakes > p.brakes)
            event(Stimulus.PLUGGED, p.charging == false && s.charging == true)
            event(Stimulus.UNPLUGGED, p.charging == true && s.charging == false)
            event(Stimulus.HEADPHONES, p.headphones == false && s.headphones == true)
        }
        prev = s
        if (s.steps - stepRef >= 40) { stepRef = s.steps; event(Stimulus.WALK, true) }
        val lat = s.latitude
        val lon = s.longitude
        if (lat != null && lon != null) {
            val old = latRef
            if (old == null) { latRef = lat; lonRef = lon }
            else if (hypot((lat - old) * 111_000, (lon - lonRef) * 111_000 * cos(lat * PI / 180)) > 1000) {
                latRef = lat; lonRef = lon
                event(Stimulus.MOVED, true)
            }
        }

        if (s.pressure > 0f) {
            if (pressureRef == 0f) pressureRef = s.pressure
            if (abs(s.pressure - pressureRef) > 0.6f) {
                pressureRef = s.pressure
                fire(Stimulus.ALTITUDE, 1f, now); fired += Stimulus.ALTITUDE to false
            }
        }
        if (fired.isEmpty() && now - lastActivity > 45_000) {
            lastActivity = now
            fire(Stimulus.BORED, 1f, now); fired += Stimulus.BORED to false
        }

        if (fired.isEmpty()) return null
        if (fired.any { it.first != Stimulus.BORED }) lastActivity = now
        if (busy || now - lastSpoke < 8000) return null

        // Stürze und Schläge gehen allem anderen vor
        val (top, still) = fired.maxByOrNull {
            (heat[it.first] ?: 0f) + when (it.first) { Stimulus.FALL -> 100f; Stimulus.HIT -> 50f; else -> 0f }
        } ?: return null
        lastSpoke = now
        val others = since.keys + fired.map { it.first }
        val combo = Phrases.combo(top, others)
        return if (combo != null) say("combo-$combo", phrasePool(combo, "1"), level(top, now).coerceAtLeast(2))
        else reply(top, level(top, now), still)
    }

    /** Berührung: Streicheln macht anhänglich, wiederholtes Antippen nervt. */
    fun touch(x: Float, y: Float, down: Boolean, moving: Boolean, now: Long): AIResponse? {
        if (down && !moving) { touchX = x; touchY = y; path = 0f; return null }
        val d = hypot(x - touchX, y - touchY)
        touchX = x; touchY = y; path += d
        lastActivity = now
        decayMood(now)
        if (down) {
            stroke += d
            if (stroke < 900f) return null
            stroke = 0f
            fire(Stimulus.STROKE, 1f, now)
            return speakNow(Stimulus.STROKE, now)
        }
        if (path > 40f) return null
        taps.removeAll { now - it > 3000 }
        taps += now
        if (taps.size < 3) return null
        taps.clear()
        fire(Stimulus.POKE, 1f, now)
        return speakNow(Stimulus.POKE, now)
    }

    /** Nette oder gemeine Worte verändern die Stimmung. */
    fun hear(text: String, now: Long): AIResponse? {
        decayMood(now)
        lastActivity = now
        val t = text.lowercase()
        val nice = listOf("lieb", "süß", "danke", "toll", "schön", "mag dich", "entschuldig", "tut mir leid")
        val mean = listOf("blöd", "dumm", "doof", "halt die klappe", "sei still", "hässlich", "nervst")
        return when {
            mean.any { it in t } -> {
                mood = mood.copy(anger = cap(mood.anger + 0.3f), affection = cap(mood.affection - 0.3f))
                say("mean", phrasePool("GEMEIN", "${tier(mood.anger) + 1}"), tier(mood.anger) + 1)
            }
            nice.any { it in t } -> {
                mood = mood.copy(anger = cap(mood.anger - 0.3f), affection = cap(mood.affection + 0.25f))
                say("nice", phrasePool("NETT", "${tier(mood.affection) + 1}"), tier(mood.affection) + 1)
            }
            else -> null
        }
    }

    private fun speakNow(st: Stimulus, now: Long): AIResponse? {
        if (now - lastSpoke < 2000) return null
        lastSpoke = now
        return reply(st, level(st, now), false)
    }

    private fun fire(st: Stimulus, strength: Float, now: Long) {
        heat[st] = current(st, now) + strength
        heatTime[st] = now
        lastFired[st] = now
        var (a, f, z) = mood
        when (st) {
            Stimulus.SHAKE -> { a += 0.15f; f += 0.15f; z -= 0.1f }
            Stimulus.SPIN -> { f += 0.2f }
            Stimulus.TILT -> { f += 0.12f }
            Stimulus.DARK -> { f += 0.08f; a += 0.05f }
            Stimulus.BRIGHT -> { a += 0.1f }
            Stimulus.NEAR -> { a += 0.05f }
            Stimulus.LOUD -> { a += 0.15f; f += 0.05f }
            Stimulus.FAST -> { f += 0.1f }
            Stimulus.STROKE -> { z += 0.2f; a -= 0.2f; f -= 0.2f }
            Stimulus.POKE -> { a += 0.2f }
            Stimulus.BORED -> { z -= 0.05f }
            Stimulus.HIT -> { a += 0.3f; f += 0.15f; z -= 0.2f }
            Stimulus.FALL -> { f += 0.4f; a += 0.15f }
            Stimulus.BATTERY_LOW, Stimulus.STORM -> { f += 0.2f }
            Stimulus.PHONE_HOT, Stimulus.UNPLUGGED, Stimulus.FACEDOWN -> { a += 0.1f }
            Stimulus.PLUGGED -> { z += 0.15f; f -= 0.2f }
            else -> {}
        }
        mood = Mood(cap(a), cap(f), cap(z))
    }

    private fun current(st: Stimulus, now: Long): Float {
        val h = heat[st] ?: return 0f
        return h * 0.5f.pow((now - (heatTime[st] ?: now)) / 25_000f)
    }

    /** 1 = locker, 2 = genervt, 3 = eskaliert */
    fun level(st: Stimulus, now: Long): Int {
        val h = current(st, now)
        return when { h < 1.8f -> 1; h < 3.2f -> 2; else -> 3 }
    }

    private fun decayMood(now: Long) {
        if (moodTime > 0) {
            val k = 0.5f.pow((now - moodTime) / 45_000f)
            mood = Mood(mood.anger * k, mood.fear * k, mood.affection * k)
        }
        moodTime = now
    }

    private fun reply(st: Stimulus, level: Int, still: Boolean): AIResponse {
        val key = if (still && level < 3 && Phrases.has(st.name, "dauer")) "dauer" else "$level"
        val pool = phrasePool(st.name, key)
        return say("$st", pool, level)
    }


    private fun phrasePool(section: String, key: String): List<String> {
        if (persona() == "rated_r") {
            val adultSection = "RATED_R_" + section
            if (Phrases.has(adultSection, key) || Phrases.has(adultSection, "1")) return Phrases.get(adultSection, key)
            if (Phrases.has("RATED_R", key) || Phrases.has("RATED_R", "1")) return Phrases.get("RATED_R", key)
        }
        return Phrases.get(section, key)
    }

    private fun say(key: String, pool: List<String>, level: Int): AIResponse {
        val choices = pool.filter { it != lastLine[key] }.ifEmpty { pool }
        val line = if (choices.isEmpty()) "Hm." else choices[random.nextInt(choices.size)]
        lastLine[key] = line
        val text = line.replace("{akku}", "${info.battery}")
            .replace("{temp}", "${info.outsideTemp?.roundToInt() ?: 0}")
            .replace("{tempo}", "${info.speedKmh.roundToInt()}")
        val lv = level.coerceIn(1, 3)
        val (a, f, z) = mood
        val strength = 0.5f + 0.25f * lv
        return when {
            z > 0.3f && z >= a && z >= f -> AIResponse(text, "love", strength, "tender", speed = 0.9f, pitch = 1.15f)
            f > 0.3f && f >= a -> AIResponse(text, "scared", strength, "trembling", speed = 1.0f + 0.1f * lv, pitch = 1.1f + 0.1f * lv)
            a > 0.5f -> AIResponse(text, "angry", strength, "angry", speed = 1.0f + 0.08f * lv, pitch = 0.95f - 0.08f * lv)
            a > 0.2f -> AIResponse(text, "annoyed", strength, "sarcastic", speed = 0.95f, pitch = 0.95f)
            else -> AIResponse(text, "curious", strength)
        }
    }

    private fun tier(v: Float) = when { v < 0.35f -> 0; v < 0.65f -> 1; else -> 2 }
    private fun cap(v: Float) = v.coerceIn(0f, 1f)
}
