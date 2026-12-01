package com.blumenthal.irlcam.media

/**
 * Gleicht die stoßweise Zustellung über WLAN aus: Jedes Paket bekommt anhand
 * seines Kamera-Zeitstempels einen Ausgabezeitpunkt, um [delayMs] verzögert.
 * Bild und Ton nutzen dieselbe Uhr und bleiben dadurch synchron.
 */
class PlayoutClock(private val log: (String) -> Unit = {}) {
    @Volatile var delayMs = 500

    private var offset: Long? = null // lokale Zeit minus Kamerazeit (ns)
    private var usedDelay = -1
    private var lateSince = 0L
    private var windowStart = 0L
    private var minMargin = Long.MAX_VALUE

    @Synchronized
    fun reset() {
        offset = null
    }

    /** @return Zeitpunkt (System.nanoTime), zu dem das Paket ausgegeben werden soll. */
    @Synchronized
    fun schedule(timestampMs: Long, now: Long = System.nanoTime()): Long {
        val timestamp = timestampMs * MS
        val delay = delayMs * MS
        var current = offset
        // Nach einem Funkloch kommen die Pakete gebündelt und verspätet an: Sie werden sofort
        // ausgegeben. Neu ausgerichtet wird erst, wenn die Verspätung anhält.
        var jumped = false
        if (current != null && usedDelay == delayMs) {
            val margin = (timestamp + current - now) / MS
            if (margin >= -2000) lateSince = 0 else if (lateSince == 0L) lateSince = now
            jumped = margin > delayMs + 3000 || (lateSince != 0L && now - lateSince > 3000 * MS)
            if (jumped) log("Uhr neu ausgerichtet (Abweichung $margin ms)")
        }
        // Erstes Paket, neue Puffer-Einstellung oder Zeitsprung: neu ausrichten
        if (current == null || usedDelay != delayMs || jumped) {
            current = now - timestamp + delay
            usedDelay = delayMs
            lateSince = 0
            windowStart = now
            minMargin = Long.MAX_VALUE
        }
        val due = timestamp + current
        // Nachzügler aus einem Funkloch zählen nicht, sonst wüchse die Verzögerung
        if (due - now > -300 * MS) minMargin = minOf(minMargin, due - now)
        // Alle 5 s nachregeln (Kamera- und Handy-Uhr laufen nie exakt gleich)
        if (now - windowStart >= 5000 * MS) {
            var shift = 0L
            if (minMargin == Long.MAX_VALUE) shift = 0L
            else if (minMargin < 0) shift = minOf(-minMargin, 100 * MS)
            else if (minMargin > delay + 100 * MS) shift = -(minMargin - delay) / 2
            current += shift
            if (shift / MS > 20 || shift / MS < -20) log("Uhr nachgeregelt um ${shift / MS} ms")
            windowStart = now
            minMargin = Long.MAX_VALUE
        }
        offset = current
        return due
    }

    private companion object {
        const val MS = 1_000_000L
    }
}
