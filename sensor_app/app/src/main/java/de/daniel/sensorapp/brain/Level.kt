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

/** Entscheidet, wann und wie im Wasserwaagen-Modus gelästert wird. */
class LevelJudge(private val random: Random = Random.Default) {
    private var nextInsult = 0L
    private var levelSince = -1L
    private var praised = false
    private var insults = 0
    private var last = ""

    fun start(now: Long): AIResponse {
        nextInsult = now + 7000
        levelSince = -1
        praised = false
        insults = 0
        return say("WAAGE_START", "1", "annoyed", 0f)
    }

    fun end(): AIResponse = say("WAAGE_ENDE", "1", "annoyed", 0f)

    fun update(off: Float, now: Long): AIResponse? {
        if (off <= 0.6f) {
            if (levelSince < 0) levelSince = now
            if (!praised && now - levelSince >= 2000) {
                praised = true
                insults = 0
                return say("WAAGE_LOT", "1", "happy", off)
            }
            return null
        }
        levelSince = -1
        if (praised && off > 1.5f) {
            praised = false
            nextInsult = now + 6000
            return say("WAAGE_VERLOREN", "1", "angry", off)
        }
        if (praised || now < nextInsult) return null
        nextInsult = now + 7000
        if (off <= 2f) return say("WAAGE_KNAPP", "1", "annoyed", off)
        insults++
        val level = if (insults <= 2) 1 else if (insults <= 4) 2 else 3
        return say("WAAGE_SCHIEF", "$level", if (level == 1) "annoyed" else "angry", off)
    }

    private fun say(section: String, key: String, emotion: String, off: Float): AIResponse {
        val pool = Phrases.get(section, key)
        val choices = pool.filter { it != last }.ifEmpty { pool }
        last = if (choices.isEmpty()) "Schief." else choices[random.nextInt(choices.size)]
        val grad = max(1, off.roundToInt())
        return AIResponse(last.replace("{grad}", "$grad"), emotion, 0.9f, speed = 1.05f, pitch = 0.9f)
    }
}
