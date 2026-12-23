package de.daniel.sensorapp

import de.daniel.sensorapp.brain.AIResponse
import de.daniel.sensorapp.brain.LevelAudio
import de.daniel.sensorapp.brain.LevelJudge
import de.daniel.sensorapp.brain.Measure
import de.daniel.sensorapp.brain.Phrases
import de.daniel.sensorapp.brain.reading
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LevelTest {
    init { Phrases.load(java.io.File("src/main/assets/sprueche.txt").readText()) }

    private fun clipId(reply: AIResponse): String? =
        reply.voiceAsset?.removePrefix("waage/")?.removeSuffix(".mp3")

    private fun assertClip(reply: AIResponse, vararg ids: String) {
        val id = clipId(reply)
        assertNotNull("Keine Aufnahme: ${reply.text}", id)
        assertTrue("Unerwartete Aufnahme $id", id in ids)
        assertEquals(LevelAudio.clips.getValue(id!!).transcript, reply.text)
    }

    @Test fun anglesOnEdgeAndFlat() {
        val level = reading(9.81f, 0f, 0f, flipped = false)
        assertFalse(level.flat)
        assertEquals(0f, level.off, 0.01f)
        // Oberkante links, Unterkante (rechts) angehoben
        assertTrue(reading(9.8f, -0.5f, 0f, flipped = false).x > 2f)
        assertTrue(reading(0f, 0f, 9.81f, flipped = false).flat)
    }

    private fun all(name: String, level: Int = 1, grad: Int = 1) =
        Phrases.get("WAAGE_$name", "$level").map { it.replace("{grad}", "$grad") }

    @Test fun insultsEscalateThenPraiseThenComplain() {
        val j = LevelJudge(Random(1))
        j.start(0)
        var last: AIResponse? = null
        for (i in 1..6) last = j.update(Measure(8f), i * 9000L)!!
        // Stufe 3 hat im Normalmodus keine eigenen Aufnahmen und nutzt die deutlichen Sprüche.
        assertClip(last!!, "A05", "A09", "A10", "A14", "A17", "A18", "A20", "A26", "A29", "A30", "A35")
        assertNull(j.update(Measure(0.2f), 70_000))
        assertClip(j.update(Measure(0.2f), 72_500)!!, "A16", "A19")
        // Für VERLOREN gibt es nur eine RATED_R-Aufnahme, im Normalmodus also TTS.
        assertTrue(j.update(Measure(5f), 73_000)!!.text in all("VERLOREN"))
    }

    @Test fun staysQuietAfterSpeechButReportsFalls() {
        val j = LevelJudge(Random(1))
        j.start(0)
        assertNull(j.update(Measure(8f), 9000, busy = true))
        assertNull(j.update(Measure(8f), 12_000))
        assertNotNull(j.update(Measure(8f), 14_000))
        assertTrue(j.update(Measure(8f, falls = 1), 15_000, busy = true)!!.text in all("FALL"))
    }

    @Test fun wrongGripIsCalledOut() {
        val j = LevelJudge(Random(1))
        j.start(0)
        assertNull(j.update(Measure(80f, portrait = true), 1000))
        assertClip(j.update(Measure(80f, portrait = true), 3500)!!, "A49", "A33")
    }
}
