package de.daniel.sensorapp

import de.daniel.sensorapp.brain.parseReply
import org.junit.Assert.assertEquals
import org.junit.Test

class ParseReplyTest {
    @Test fun splitsMoodAndRemovesThinking() {
        val r = parseReply("<think>hm</think>[love] Na gut, du darfst bleiben.")
        assertEquals("love", r.emotion)
        assertEquals("Na gut, du darfst bleiben.", r.text)
    }
}
