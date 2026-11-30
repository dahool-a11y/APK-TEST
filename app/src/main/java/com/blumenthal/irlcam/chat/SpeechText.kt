package com.blumenthal.irlcam.chat

/** Entscheidet, was vorgelesen wird. Ohne Android-Abhängigkeiten. */
object SpeechText {
    private val bots = setOf("nightbot", "streamelements", "streamlabs", "moobot", "fossabot", "wizebot")
    private val links = Regex("""(https?://|www\.)\S+""", RegexOption.IGNORE_CASE)

    fun prepare(message: ChatMessage, withName: Boolean): String? {
        if (message.user.lowercase() in bots) return null
        val raw = message.text.trim()
        if (raw.startsWith("!")) return null
        val text = raw.replace(links, "Link").take(200).trim()
        if (text.isEmpty()) return null
        return if (withName) "${message.name.replace('_', ' ')} sagt: $text" else text
    }
}
