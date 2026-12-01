package com.blumenthal.irlcam.media

/**
 * Gleicht die stoßweise Zustellung über WLAN aus: Jedes Paket bekommt anhand
 * seines Kamera-Zeitstempels einen Ausgabezeitpunkt, um [delayMs] verzögert.
 * Bild und Ton nutzen dieselbe Uhr und bleiben dadurch synchron.
 */
class PlayoutClock {
    @Volatile var delayMs = 500

    private var offset: Long? = null // lokale Zeit minus Kamerazeit (ns)
    private var usedDelay = -1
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
        // Erstes Paket, neue Puffer-Einstellung oder Zeitsprung: neu ausrichten
        if (current == null || usedDelay != delayMs || timestamp + current - now < -2000 * MS || timestamp + current - now > delay + 3000 * MS) {
            current = now - timestamp + delay
            usedDelay = delayMs
            windowStart = now
            minMargin = Long.MAX_VALUE
        }
        val due = timestamp + current
        minMargin = minOf(minMargin, due - now)
        // Alle 5 s nachregeln (Kamera- und Handy-Uhr laufen nie exakt gleich)
        if (now - windowStart >= 5000 * MS) {
            if (minMargin < 0) current += minOf(-minMargin, 100 * MS)
            else if (minMargin > delay + 100 * MS) current -= (minMargin - delay) / 2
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
