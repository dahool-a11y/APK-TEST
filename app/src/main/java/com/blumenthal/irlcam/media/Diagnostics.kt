package com.blumenthal.irlcam.media

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Misst, wo das Kamerabild stockt: beim Empfang, in den Zeitstempeln der
 * Kamera oder bei der Ausgabe. [report] fasst den Abschnitt seit dem letzten
 * Aufruf zusammen.
 */
class Diagnostics {
    private var start = 0L
    private var arrived = 0
    private var rendered = 0
    private var late = 0
    private var maxArrivalGap = 0L
    private var maxRenderGap = 0L
    private var maxStamp = 0L
    private var equalStamps = 0
    private var headers = 0
    private var lastArrival = 0L
    private var lastRender = 0L
    private var lastStamp: Long? = null
    private var lastKey: Long? = null
    private var keyInterval = 0L

    // Aussetzer bleiben stehen, damit man sie in Ruhe ablesen kann
    private var dropCount = 0
    private var dropStart = 0L
    private var dropClock = 0L
    private var dropVideo = 0L
    private var dropAudio = 0L
    private var dropRender = 0L
    private var lastAudio = 0L

    @Synchronized
    fun reset(now: Long = System.nanoTime()) {
        lastArrival = 0
        lastRender = 0
        lastStamp = null
        lastKey = null
        keyInterval = 0
        lastAudio = 0
        dropCount = 0
        clear(now)
    }

    /** Die Ausgabe war absichtlich angehalten (z. B. Setup offen). */
    @Synchronized
    fun renderRestarted() {
        lastRender = 0
    }

    @Synchronized
    fun onAudio(now: Long = System.nanoTime(), clock: Long = System.currentTimeMillis()) {
        if (lastAudio != 0L && now - lastAudio > DROP) drop(now, clock, audio = now - lastAudio)
        lastAudio = now
    }

    private fun drop(now: Long, clock: Long, video: Long = 0, audio: Long = 0, render: Long = 0) {
        // Was innerhalb von 3 s passiert, gehört zum selben Aussetzer
        if (dropCount == 0 || now - dropStart > 3_000_000_000L) {
            dropCount++
            dropStart = now
            dropClock = clock
            dropVideo = 0
            dropAudio = 0
            dropRender = 0
        }
        dropVideo = maxOf(dropVideo, video / 1_000_000)
        dropAudio = maxOf(dropAudio, audio / 1_000_000)
        dropRender = maxOf(dropRender, render / 1_000_000)
    }

    @Synchronized
    fun onArrival(
        timestampMs: Long,
        keyFrame: Boolean,
        due: Long,
        now: Long = System.nanoTime(),
        clock: Long = System.currentTimeMillis()
    ) {
        if (lastArrival != 0L && now - lastArrival > DROP) drop(now, clock, video = now - lastArrival)
        arrived++
        if (due < now) late++
        if (lastArrival != 0L) maxArrivalGap = maxOf(maxArrivalGap, now - lastArrival)
        lastArrival = now
        lastStamp?.let {
            val step = timestampMs - it
            maxStamp = maxOf(maxStamp, step)
            if (step <= 2) equalStamps++
        }
        lastStamp = timestampMs
        if (keyFrame) {
            lastKey?.let { keyInterval = timestampMs - it }
            lastKey = timestampMs
        }
    }

    @Synchronized
    fun onHeader() {
        headers++
    }

    @Synchronized
    fun onRender(now: Long = System.nanoTime(), clock: Long = System.currentTimeMillis()) {
        if (lastRender != 0L && now - lastRender > DROP) drop(now, clock, render = now - lastRender)
        rendered++
        if (lastRender != 0L) maxRenderGap = maxOf(maxRenderGap, now - lastRender)
        lastRender = now
    }

    @Synchronized
    fun report(now: Long = System.nanoTime()): String {
        val seconds = ((now - start) / 1e9).coerceAtLeast(0.1)
        val text = "Eingang %.0f B/s, Lücke %d ms · Stempel max %d ms, doppelt %d · zu spät %d · Ausgabe %.0f B/s, Lücke %d ms · Keyframe %d ms · Kopfdaten %d"
            .format(
                arrived / seconds, maxArrivalGap / 1_000_000, maxStamp, equalStamps, late,
                rendered / seconds, maxRenderGap / 1_000_000, keyInterval, headers
            )
        clear(now)
        if (dropCount == 0) return text
        val time = SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date(dropClock))
        return "$text\nAussetzer: $dropCount, zuletzt $time (Bild-Eingang $dropVideo ms, Ton-Eingang $dropAudio ms, Ausgabe $dropRender ms)"
    }

    private fun clear(now: Long) {
        start = now
        arrived = 0
        rendered = 0
        late = 0
        maxArrivalGap = 0
        maxRenderGap = 0
        maxStamp = 0
        equalStamps = 0
        headers = 0
    }

    private companion object {
        const val DROP = 400_000_000L
    }
}
