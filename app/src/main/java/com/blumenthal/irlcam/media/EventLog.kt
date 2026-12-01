package com.blumenthal.irlcam.media

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Die letzten Ereignisse im Speicher, zum Kopieren für die Fehlersuche. Keine Schlüssel eintragen! */
object EventLog {
    private const val LIMIT = 300
    private val entries = ArrayDeque<String>()

    @Synchronized
    fun add(text: String) {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.GERMANY).format(Date())
        entries.addLast("$time $text")
        while (entries.size > LIMIT) entries.removeFirst()
    }

    @Synchronized
    fun text(): String = entries.joinToString("\n")

    @Synchronized
    fun size(): Int = entries.size
}
