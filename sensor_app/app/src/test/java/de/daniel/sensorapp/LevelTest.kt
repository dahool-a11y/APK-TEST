package de.daniel.sensorapp

import de.daniel.sensorapp.brain.LevelJudge
import de.daniel.sensorapp.brain.Phrases
import de.daniel.sensorapp.brain.reading
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LevelTest {
    init { Phrases.load(java.io.File("src/main/assets/sprueche.txt").readText()) }

    @Test fun anglesOnEdgeAndFlat() {
        val level = reading(9.81f, 0f, 0f, flipped = false)
        assertFalse(level.flat)
        assertEquals(0f, level.off, 0.01f)
        // Oberkante links, Unterkante (rechts) angehoben
        assertTrue(reading(9.8f, -0.5f, 0f, flipped = false).x > 2f)
        assertTrue(reading(0f, 0f, 9.81f, flipped = false).flat)
    }

    @Test fun insultsEscalateThenPraiseThenComplain() {
        val j = LevelJudge(Random(1))
        j.start(0)
        var last = ""
        for (i in 1..6) last = j.update(8f, i * 8000L)!!.text
        assertTrue(last in Phrases.get("WAAGE_SCHIEF", "3").map { it.replace("{grad}", "8") })
        assertNull(j.update(0.2f, 60_000))
        assertTrue(j.update(0.2f, 62_500)!!.text in Phrases.get("WAAGE_LOT", "1"))
        assertTrue(j.update(5f, 63_000)!!.text in Phrases.get("WAAGE_VERLOREN", "1"))
    }
}
