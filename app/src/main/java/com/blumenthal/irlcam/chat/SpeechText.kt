package com.blumenthal.irlcam.chat

/** Entscheidet, was vorgelesen wird. Ohne Android-Abhängigkeiten. */
object SpeechText {
    private val bots = setOf("nightbot", "streamelements", "streamlabs", "moobot", "fossabot", "wizebot")
    private val links = Regex("""(https?://|www\.)\S+""", RegexOption.IGNORE_CASE)

    fun prepare(message: ChatMessage, withName: Boolean): String? {
        if (message.user.lowercase() in bots) return null
        val raw = withoutEmotes(message.text, message.emotes).trim()
        if (raw.startsWith("!")) return null
        val text = raw.replace(links, "Link").take(200).trim()
        if (text.isEmpty()) return null
        return if (withName) "${message.name.replace('_', ' ')} sagt: $text" else text
    }

    /** Entfernt die Emote-Namen (Positionen in Code Points), damit das TTS sie nicht vorliest. */
    fun withoutEmotes(text: String, emotes: List<Emote>): String {
        if (emotes.isEmpty()) return text
        val points = text.codePoints().toArray()
        val skip = BooleanArray(points.size)
        for (emote in emotes) for (i in emote.start..minOf(emote.end, points.size - 1)) if (i >= 0) skip[i] = true
        val out = StringBuilder()
        for (i in points.indices) if (!skip[i]) out.appendCodePoint(points[i])
        return out.toString().replace(Regex("\\s+"), " ")
    }
}
