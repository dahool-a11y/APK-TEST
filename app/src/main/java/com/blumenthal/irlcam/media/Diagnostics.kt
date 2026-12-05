package com.blumenthal.irlcam.media

/**
 * Misst, wo das Kamerabild stockt: beim Empfang, in den Zeitstempeln der
 * Kamera oder bei der Ausgabe. [report] fasst den Abschnitt seit dem letzten
 * Aufruf zusammen.
 */
class Diagnostics(private val log: (String) -> Unit = {}) {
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
    private var lastAudio = 0L

    // A/V-Messung: wie weit Ton und Bild beim Verlassen der Dekoder hinter dem Soll liegen
    private var audioSum = 0L
    private var shiftSum = 0L
    private var audioCount = 0
    private var inDecoderMax = 0
    private var videoSum = 0L
    private var videoCount = 0

    @Synchronized
    fun onAudioOut(lagNs: Long, shiftNs: Long, inDecoder: Int) {
        // Ausreißer nach Funklöchern würden den Mittelwert verfälschen
        if (lagNs < -1_000_000_000L || lagNs > 3_000_000_000L) return
        audioSum += lagNs
        shiftSum += shiftNs
        audioCount++
        inDecoderMax = maxOf(inDecoderMax, inDecoder)
    }

    @Synchronized
    fun onVideoOut(lagNs: Long) {
        if (lagNs < -1_000_000_000L || lagNs > 3_000_000_000L) return
        videoSum += lagNs
        videoCount++
    }

    /** Mittelwerte seit dem letzten Aufruf, null ohne Daten von Ton und Bild. */
    @Synchronized
    fun avReport(): String? {
        val text = if (audioCount == 0 || videoCount == 0) null else {
            val audio = audioSum / audioCount / 1_000_000
            val video = videoSum / videoCount / 1_000_000
            "AV-Messung: Ton $audio ms nach Soll (davon Wartezeit ${shiftSum / audioCount / 1_000_000} ms), " +
                "Bild $video ms, Ton minus Bild ${audio - video} ms, im Ton-Dekoder max $inDecoderMax Pakete"
        }
        clearAv()
        return text
    }

    private fun clearAv() {
        audioSum = 0
        shiftSum = 0
        audioCount = 0
        inDecoderMax = 0
        videoSum = 0
        videoCount = 0
    }

    @Synchronized
    fun reset(now: Long = System.nanoTime()) {
        clearAv()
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
    fun onAudio(now: Long = System.nanoTime()) {
        if (lastAudio != 0L && now - lastAudio > DROP) drop(now, audio = now - lastAudio)
        lastAudio = now
    }

    private fun drop(now: Long, video: Long = 0, audio: Long = 0, render: Long = 0) {
        // Was innerhalb von 3 s passiert, gehört zum selben Aussetzer
        if (dropCount == 0 || now - dropStart > 3_000_000_000L) {
            dropCount++
            dropStart = now
        }
        if (video > 0) log("Bild-Eingang ${video / 1_000_000} ms Pause")
        if (audio > 0) log("Ton-Eingang ${audio / 1_000_000} ms Pause")
        if (render > 0) log("Ausgabe ${render / 1_000_000} ms Pause")
    }

    @Synchronized
    fun onArrival(
        timestampMs: Long,
        keyFrame: Boolean,
        due: Long,
        now: Long = System.nanoTime()
    ) {
        if (lastArrival != 0L && now - lastArrival > DROP) drop(now, video = now - lastArrival)
        arrived++
        if (due < now) late++
        if (lastArrival != 0L) maxArrivalGap = maxOf(maxArrivalGap, now - lastArrival)
        lastArrival = now
        lastStamp?.let {
            val step = timestampMs - it
            if (step > 200 || step < 0) log("Zeitsprung im Bild: $step ms")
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
    fun onRender(now: Long = System.nanoTime()) {
        if (lastRender != 0L && now - lastRender > DROP) drop(now, render = now - lastRender)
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
        return "$text\nAussetzer: $dropCount (Details: Setup → Protokoll kopieren)"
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
