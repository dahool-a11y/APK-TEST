package de.daniel.sensorapp

import de.daniel.sensorapp.brain.EmotionEngine
import de.daniel.sensorapp.brain.Phrases
import de.daniel.sensorapp.brain.Stimulus
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class EmotionEngineTest {
    private val calm = SensorState(lightLux = 200f)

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
        assertTrue(r.text in Phrases.combo(Stimulus.TILT, setOf(Stimulus.DARK, Stimulus.TILT))!!)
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
