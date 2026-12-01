package com.blumenthal.irlcam.overlay

/** Platzhalter in der Texteinblendung, z. B. "{follower} Follower". */
object Variables {
    val LEGEND = listOf(
        "{bitrate}" to "Upload zu Twitch in kbps (0 = offline)",
        "{dauer}" to "Zeit seit Streamstart (Std:Min)",
        "{zuschauer}" to "aktuelle Zuschauer (im Testmodus 0)",
        "{follower}" to "Follower des Kanals",
        "{abos}" to "Abos (nur eigener Kanal, ab Affiliate)"
    )
    private val TWITCH = listOf("{zuschauer}", "{follower}", "{abos}")
    private val PATTERN = Regex("\\{([a-zA-Z]+)\\}")

    fun usesTwitch(text: String): Boolean = TWITCH.any { text.contains(it, ignoreCase = true) }

    /** Unbekannte Platzhalter bleiben stehen, damit Tippfehler auffallen. */
    fun fill(text: String, value: (String) -> String?): String =
        PATTERN.replace(text) { value(it.groupValues[1].lowercase()) ?: it.value }

    fun duration(millis: Long): String {
        val minutes = millis.coerceAtLeast(0) / 60_000
        return "%d:%02d".format(minutes / 60, minutes % 60)
    }
}
