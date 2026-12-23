package de.daniel.sensorapp.brain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** Messwert in Bildschirm-Koordinaten (Querformat). x > 0: rechts höher, y > 0: oben höher. */
data class Reading(val flat: Boolean, val x: Float, val y: Float) {
    val off: Float get() = if (flat) sqrt(x * x + y * y) else abs(x)
}

/** gx/gy/gz = Schwerkraft in Gerätekoordinaten. flipped = Oberkante zeigt nach rechts. */
fun reading(gx: Float, gy: Float, gz: Float, flipped: Boolean): Reading {
    val deg = (180.0 / PI).toFloat()
    val sign = if (flipped) 1f else -1f
    return if (abs(gz) > max(abs(gx), abs(gy))) {
        Reading(true, atan2(sign * gy, abs(gz)) * deg, atan2(-sign * gx, abs(gz)) * deg)
    } else {
        Reading(false, atan2(sign * gy, abs(gx)) * deg, 0f)
    }
}

/** Was die Waage gerade über das Handy weiß. */
data class Measure(
    val off: Float,
    val side: Float = 0f,          // > 0: rechts höher, nur auf der Kante
    val rotation: Float = 0f,
    val shake: Float = 0f,
    val portrait: Boolean = false,
    val faceDown: Boolean = false,
    val dark: Boolean = false,
    val charging: Boolean = false,
    val falls: Int = 0,
    val hits: Int = 0
)

/** Entscheidet, wann und wie im Wasserwaagen-Modus gelästert wird. */
class LevelJudge(private val random: Random = Random.Default) {
    private val audio = LevelAudio(random)
    private val bags = mutableMapOf<String, MutableList<String>>()
    private val since = mutableMapOf<String, Long>()
    private val said = mutableMapOf<String, Long>()
    private var nextInsult = 0L
    private var startTime = 0L
    private var levelSince = -1L
    private var praised = false
    private var holdSaid = false
    private var everLevel = false
    private var insults = 0
    private var falls = 0
    private var hits = 0
    private var lastChat = -100_000L
    private var ratedR = false

    fun start(now: Long, falls: Int = 0, hits: Int = 0, ratedR: Boolean = false): AIResponse {
        since.clear()
        said.clear()
        audio.reset()
        this.ratedR = ratedR
        this.falls = falls
        this.hits = hits
        startTime = now
        nextInsult = now + 8000
        levelSince = -1
        praised = false
        holdSaid = false
        everLevel = false
        insults = 0
        return say("START", "annoyed")
    }

    fun end(): AIResponse = say("ENDE", "annoyed")

    fun calibrated(): AIResponse = say("NULL", "annoyed")

    /** Gerede des Users, das kein Befehl ist. */
    fun talkBack(text: String, now: Long, ratedR: Boolean = this.ratedR): AIResponse? {
        this.ratedR = ratedR
        val t = text.lowercase()
        val mean = listOf("blöd", "dumm", "doof", "arsch", "scheiß", "idiot", "klappe", "fresse", "fick").any { it in t }
        if (mean) return say("KONTER", "angry")
        if (t.split(" ").size < 3 || now - lastChat < 20_000) return null
        lastChat = now
        return say("GELABER", "annoyed")
    }

    /** busy = App oder User spricht gerade. Dann wird nur bei Sturz oder Schlag dazwischengerufen. */
    fun update(m: Measure, now: Long, busy: Boolean = false, ratedR: Boolean = this.ratedR): AIResponse? {
        this.ratedR = ratedR
        val fell = m.falls > falls
        val hit = m.hits > hits
        falls = m.falls
        hits = m.hits
        if (fell || (hit && now - (said["SCHLAG"] ?: -100_000L) > 4000)) {
            val name = if (fell) "FALL" else "SCHLAG"
            said[name] = now
            nextInsult = now + 8000
            return say(name, "angry")
        }
        // Erst eine Pause, nachdem jemand gesprochen hat, damit Befehle durchkommen
        if (busy) {
            nextInsult = max(nextInsult, now + 5000)
            return null
        }

        var wrong = false
        fun problem(name: String, on: Boolean, after: Long, every: Long, emotion: String): AIResponse? {
            if (!on) {
                since.remove(name)
                return null
            }
            val start = since.getOrPut(name) { now }
            if (now - start < after || now - (said[name] ?: -100_000L) < every) return null
            said[name] = now
            nextInsult = now + 8000
            return say(name, emotion, off = m.off)
        }
        val problems = listOf<() -> AIResponse?>(
            { problem("UNTEN", m.faceDown, 1500, 9000, "angry") },
            { problem("SCHUETTELN", m.shake > 0.55f, 500, 8000, "angry") },
            { problem("HOCHKANT", m.portrait, 2000, 9000, "annoyed") },
            { problem("EXTREM", !m.portrait && !m.faceDown && m.off > 35f, 2000, 12000, "surprised") },
            { problem("ZAPPELN", m.rotation > 0.25f, 3000, 12000, "annoyed") },
            { problem("DUNKEL", m.dark, 2000, 45_000, "annoyed") },
            { problem("KABEL", m.charging, 3000, 600_000, "annoyed") }
        )
        for (check in problems) check()?.let { return it }
        // Bei falscher Haltung zählt der Messwert nicht
        wrong = m.faceDown || m.portrait

        if (!wrong && m.off <= 0.6f) {
            if (levelSince < 0) levelSince = now
            if (!praised && now - levelSince >= 2000) {
                praised = true
                everLevel = true
                holdSaid = false
                insults = 0
                return say(if (now - startTime < 10_000) "LOT_SCHNELL" else "LOT", "love")
            }
            if (praised && !holdSaid && now - levelSince >= 12_000) {
                holdSaid = true
                return say("LOT_HALTEN", "love")
            }
            return null
        }
        levelSince = -1
        if (wrong) return null
        if (praised) {
            if (m.off <= 1.5f) return null
            praised = false
            nextInsult = now + 8000
            return say("VERLOREN", "angry")
        }
        if (now < nextInsult) return null
        nextInsult = now + 8000
        if (!everLevel && now - startTime > 60_000 && now - (said["LANGE"] ?: -100_000L) > 60_000) {
            said["LANGE"] = now
            return say("LANGE", "angry")
        }
        if (m.off <= 2f) return say("KNAPP", "annoyed", off = m.off)
        insults++
        if (insults % 3 == 2 && m.side != 0f) return say(if (m.side > 0) "RECHTS" else "LINKS", "annoyed", off = m.off)
        val level = if (insults <= 2) 1 else if (insults <= 5) 2 else 3
        return say("SCHIEF", if (level == 1) "annoyed" else "angry", level, m.off)
    }

    /** Bevorzugt eine MP3-Aufnahme; ohne passende Aufnahme (oder im Normalmodus bei R-only) TTS. */
    private fun say(name: String, emotion: String, level: Int = 1, off: Float = 0f): AIResponse {
        val soft = emotion == "love"
        val speed = if (soft) 0.8f else 1.05f
        val pitch = if (soft) 0.95f else 0.9f
        audio.pick(name, level, ratedR)?.let { clip ->
            return AIResponse(clip.transcript, emotion, 0.9f, speed = speed, pitch = pitch, voiceAsset = clip.asset)
        }
        // TTS-Ersatz: Sprüche wie aus einem Beutel ziehen, erst wiederholen, wenn alle dran waren.
        val bag = bags.getOrPut("$name$level") { mutableListOf() }
        if (bag.isEmpty()) bag.addAll(Phrases.get("WAAGE_$name", "$level").shuffled(random))
        val line = bag.removeLastOrNull() ?: "Schief."
        val grad = max(1, off.roundToInt())
        return AIResponse(
            line.replace("{grad}", "$grad"), emotion, 0.9f, speed = speed, pitch = pitch
        )
    }
}
