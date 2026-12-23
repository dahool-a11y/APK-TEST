package de.daniel.sensorapp

import de.daniel.sensorapp.brain.EmotionEngine
import de.daniel.sensorapp.brain.Phrases
import de.daniel.sensorapp.brain.Stimulus
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class EmotionEngineTest {
    private val calm = SensorState(lightLux = 200f)

    init { Phrases.load(java.io.File("src/main/assets/sprueche.txt").readText()) }

    @Test fun everyStimulusHasThreeLevels() {
        for (st in Stimulus.values().filter { it != Stimulus.LOUD })
            for (level in 1..3) assertTrue("${st.name} $level", Phrases.has(st.name, "$level"))
    }

    @Test fun hitAndUnpluggingAreNoticed() {
        val e = EmotionEngine(Random(1))
        e.update(calm.copy(charging = true), 1000)
        assertTrue(e.update(calm.copy(charging = true, hits = 1), 10_000)!!.text in Phrases.get("HIT", "1"))
        assertTrue(e.update(calm.copy(charging = false, hits = 1), 20_000)!!.text in Phrases.get("UNPLUGGED", "1"))
    }

    @Test fun repeatedShakingEscalates() {
        val e = EmotionEngine(Random(1))
        var t = 1000L
        repeat(5) {
            e.update(calm.copy(shakeLevel = 0.9f), t)
            e.update(calm, t + 500)
            t += 3000
        }
        assertEquals(3, e.level(Stimulus.SHAKE, t))
        assertTrue(e.mood.anger > 0.5f)
    }

    @Test fun heatCoolsDown() {
        val e = EmotionEngine(Random(1))
        e.update(calm.copy(shakeLevel = 0.9f), 1000)
        assertEquals(1, e.level(Stimulus.SHAKE, 200_000))
    }

    @Test fun lastingDarknessIsMentionedAgain() {
        val e = EmotionEngine(Random(1))
        val dark = calm.copy(lightLux = 1f)
        assertNotNull(e.update(dark, 1000))
        assertNull(e.update(dark, 5000))
        assertNotNull(e.update(dark, 14_000))
    }

    @Test fun darkAndTiltedGivesComboLine() {
        val e = EmotionEngine(Random(1))
        e.update(calm.copy(lightLux = 1f), 1000)
        val r = e.update(calm.copy(lightLux = 1f, tiltX = 60f), 10_000)!!
        val name = Phrases.combo(Stimulus.TILT, setOf(Stimulus.DARK, Stimulus.TILT))!!
        assertTrue(r.text in Phrases.get(name, "1"))
    }

    @Test fun nothingIsSaidWhileBusyButItStillCounts() {
        val e = EmotionEngine(Random(1))
        assertNull(e.update(calm.copy(shakeLevel = 0.9f), 1000, busy = true))
        assertTrue(e.mood.anger > 0f)
    }

    @Test fun strokingCreatesAffection() {
        val e = EmotionEngine(Random(1))
        var t = 1000L
        e.touch(0f, 0f, down = true, moving = false, now = t)
        for (i in 1..40) {
            t += 100
            e.touch(if (i % 2 == 0) 0f else 300f, 0f, down = true, moving = true, now = t)
        }
        assertTrue(e.mood.affection > 0.5f)
    }
}
