package de.daniel.sensorapp

import de.daniel.sensorapp.brain.AIResponse
import de.daniel.sensorapp.brain.LevelAudio
import de.daniel.sensorapp.brain.LevelJudge
import de.daniel.sensorapp.brain.Measure
import de.daniel.sensorapp.brain.Phrases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class LevelAudioTest {

    init {
        Phrases.load(File("src/main/assets/sprueche.txt").readText())
    }

    private fun clipId(reply: AIResponse): String? =
        reply.voiceAsset?.removePrefix("waage/")?.removeSuffix(".mp3")

    private fun assertClip(reply: AIResponse, vararg ids: String) {
        val id = clipId(reply)
        assertNotNull("Keine Aufnahme: ${reply.text}", id)
        assertTrue("Unerwartete Aufnahme $id", id in ids)
        assertEquals(LevelAudio.clips.getValue(id!!).transcript, reply.text)
    }

    @Test fun manifestMatchesCatalogAndAssets() {
        val rows = parseCsv(File("src/main/assets/waage/audio_manifest.csv").readText())
        assertEquals(65, rows.size)
        assertEquals(rows.map { it.getValue("ID") }.toSet(), LevelAudio.clips.keys)
        for (row in rows) {
            val clip = LevelAudio.clips.getValue(row.getValue("ID"))
            assertEquals(row.getValue("Transkription"), clip.transcript)
            assertEquals(row.getValue("Intensitaet").toInt(), clip.intensity)
            assertEquals(row.getValue("Modus") == "RATED_R", clip.ratedOnly)
            assertEquals("waage/${clip.id}.mp3", clip.asset)
            val file = File("src/main/assets/${clip.asset}")
            assertTrue("Fehlende Aufnahme: ${file.path}", file.isFile)
            assertTrue("Leere Aufnahme: ${file.path}", file.length() > 1000)
        }
        val assets = File("src/main/assets/waage")
            .listFiles { file -> file.extension.equals("mp3", ignoreCase = true) }
            .orEmpty().map { it.nameWithoutExtension }.toSet()
        assertEquals(LevelAudio.clips.keys, assets)
        assertEquals(
            setOf("A01", "A08", "A15", "A28", "A40", "A42", "A47", "A50", "A51", "A55", "A56"),
            LevelAudio.clips.values.filter { it.ratedOnly }.map { it.id }.toSet()
        )
        // A42 ist laut Manifest in Wortlaut/Auslöser unklar und wird nicht automatisch abgespielt.
        assertEquals(setOf("A42"), LevelAudio.clips.values.filter { !it.auto }.map { it.id }.toSet())
    }

    @Test fun everyAutoClipIsAssignedAndA42NeverPlays() {
        val picked = mutableSetOf<String>()
        for (ratedR in listOf(false, true)) {
            val audio = LevelAudio(Random(7))
            for (trigger in LevelAudio.triggers) for (stage in 1..3) {
                audio.reset()
                repeat(80) { audio.pick(trigger, stage, ratedR)?.let { clip -> picked += clip.id } }
            }
        }
        assertEquals(LevelAudio.clips.values.filter { it.auto }.map { it.id }.toSet(), picked)
        assertFalse("A42 darf nicht automatisch laufen", "A42" in picked)
    }

    @Test fun normalModeNeverPlaysRatedOnlyClips() {
        val audio = LevelAudio(Random(1))
        for (trigger in LevelAudio.triggers) for (stage in 1..3) {
            audio.reset()
            repeat(60) {
                val clip = audio.pick(trigger, stage, ratedR = false)
                if (clip != null) assertFalse("${clip.id} bei $trigger/$stage im Normalmodus", clip.ratedOnly)
            }
        }
        audio.reset()
        assertNull(audio.pick("FALL", 1, ratedR = false))
        assertNull(audio.pick("VERLOREN", 1, ratedR = false))
    }

    @Test fun ratedRModeMixesHardAndNormalClips() {
        val audio = LevelAudio(Random(2))
        val normal = listOf("A05", "A09", "A10", "A14", "A17", "A18", "A20", "A26", "A29", "A30", "A35").toSet()
        val stage3 = mutableSetOf<String>()
        repeat(40) { audio.pick("SCHIEF", 3, ratedR = true)?.let { stage3 += it.id } }
        assertEquals(normal + setOf("A08", "A15", "A56"), stage3)
        assertFalse("A42 darf nicht automatisch laufen", "A42" in stage3)

        audio.reset()
        assertEquals("A40", audio.pick("FALL", 1, ratedR = true)?.id)
        audio.reset()
        assertEquals("A50", audio.pick("VERLOREN", 1, ratedR = true)?.id)
        audio.reset()
        val lot = (1..12).mapNotNull { audio.pick("LOT", 1, ratedR = true)?.id }.toSet()
        assertEquals(setOf("A16", "A19", "A51"), lot)
        audio.reset()
        val shake = (1..12).mapNotNull { audio.pick("SCHUETTELN", 1, ratedR = true)?.id }.toSet()
        assertTrue(shake.containsAll(setOf("A28", "A55")))
    }

    @Test fun variantsDoNotRepeatAndTwinsStayApart() {
        val audio = LevelAudio(Random(3))
        var previous: String? = null
        repeat(30) {
            val id = audio.pick("RECHTS", 1, ratedR = false)!!.id
            assertTrue(id in setOf("A32", "A37", "A54"))
            if (previous != null) {
                assertTrue("Direkte Wiederholung: $id", id != previous)
                assertTrue("Dublette direkt hintereinander: $previous -> $id", setOf(previous, id) != setOf("A32", "A37"))
            }
            previous = id
        }
    }

    @Test fun judgeUsesAudioAndKeepsDirectionsApart() {
        val j = LevelJudge(Random(4))
        val start = j.start(0)
        assertClip(start, "A25", "A13", "A11", "A89", "A90")

        val first = j.update(Measure(8f), 9000)!!
        assertClip(first, "A04", "A06", "A21", "A22", "A23", "A31")
        val right = j.update(Measure(8f, side = 4f), 18_000)!!
        assertClip(right, "A32", "A37", "A54")
        assertTrue(right.text.endsWith("rechts!") || right.text.endsWith("links!"))

        val jl = LevelJudge(Random(4))
        jl.start(0)
        jl.update(Measure(8f), 9000)
        assertClip(jl.update(Measure(8f, side = -4f), 18_000)!!, "A02", "A84", "A85", "A86")
    }

    @Test fun judgeEscalatesIntoRatedRClipsAtStageThree() {
        val j = LevelJudge(Random(5))
        j.start(0, ratedR = true)
        val ids = (1..24).map { clipId(j.update(Measure(8f), it * 9000L)!!)!! }
        assertTrue(ids.take(5).none { LevelAudio.clips.getValue(it).ratedOnly })
        assertTrue(ids[6] in setOf("A03", "A07", "A34", "A36", "A39", "A01"))
        val expected = setOf(
            "A08", "A15", "A56",
            "A05", "A09", "A10", "A14", "A17", "A18", "A20", "A26", "A29", "A30", "A35"
        )
        val schiEF = setOf("A04", "A06", "A21", "A22", "A23", "A31") + expected
        // LANGE (alle 60 s) läuft parallel; die ersten fünf SCHIEF-Antworten sind Stufe 1/2.
        val stage3 = ids.filter { it in schiEF }.drop(5)
        assertEquals(expected, stage3.toSet())
    }

    @Test fun missingAudioFallsBackToTts() {
        val j = LevelJudge(Random(1))
        j.start(0)
        assertClip(j.update(Measure(80f), 8000)!!, "A04", "A06", "A21", "A22", "A23", "A31")
        val extreme = j.update(Measure(80f), 10_000)!!
        assertNull(extreme.voiceAsset)
        assertTrue(extreme.text in Phrases.get("WAAGE_EXTREM", "1").map { it.replace("{grad}", "80") })

        val fall = j.update(Measure(80f, falls = 1), 12_000)!!
        assertNull(fall.voiceAsset)
        assertTrue(fall.text in Phrases.get("WAAGE_FALL", "1"))
    }

    private fun parseCsv(text: String): List<Map<String, String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        val source = text.removePrefix("\uFEFF")
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < source.length && source[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else quoted = false
                } else field.append(c)
            } else when (c) {
                '"' -> quoted = true
                ',' -> {
                    row.add(field.toString())
                    field.setLength(0)
                }
                '\r' -> {}
                '\n' -> {
                    row.add(field.toString())
                    field.setLength(0)
                    if (row.any { it.isNotEmpty() }) rows.add(row.toList())
                    row.clear()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row.toList())
        }
        val header = rows.first()
        return rows.drop(1).map { values -> header.indices.associate { header[it] to (values.getOrNull(it) ?: "") } }
    }
}
