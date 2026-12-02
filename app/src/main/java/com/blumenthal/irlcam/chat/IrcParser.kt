package com.blumenthal.irlcam.chat

data class ChatMessage(val id: String, val user: String, val name: String, val text: String, val color: String,
    /** Hinweis der App (z. B. Alert), kein echter Chat: wird nicht vorgelesen und nicht ins Stream-Overlay gezeichnet. */
    val system: Boolean = false
)

data class IrcLine(
    val tags: Map<String, String>,
    val prefix: String,
    val command: String,
    val params: List<String>
)

object IrcParser {
    fun parse(raw: String): IrcLine? {
        var rest = raw
        val tags = HashMap<String, String>()
        if (rest.startsWith("@")) {
            val end = rest.indexOf(' ')
            if (end < 0) return null
            rest.substring(1, end).split(';').forEach {
                val parts = it.split('=', limit = 2)
                tags[parts[0]] = unescape(parts.getOrElse(1) { "" })
            }
            rest = rest.substring(end + 1)
        }
        var prefix = ""
        if (rest.startsWith(":")) {
            val end = rest.indexOf(' ')
            if (end < 0) return null
            prefix = rest.substring(1, end)
            rest = rest.substring(end + 1)
        }
        val trailingStart = rest.indexOf(" :")
        val head = if (trailingStart >= 0) rest.substring(0, trailingStart) else rest
        val params = head.split(' ').filter { it.isNotEmpty() }.toMutableList()
        if (params.isEmpty()) return null
        val command = params.removeAt(0)
        if (trailingStart >= 0) params.add(rest.substring(trailingStart + 2))
        return IrcLine(tags, prefix, command, params)
    }

    private fun unescape(value: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                out.append(
                    when (val n = value[++i]) {
                        's' -> ' '
                        ':' -> ';'
                        'r' -> '\r'
                        'n' -> '\n'
                        else -> n
                    }
                )
            } else if (c != '\\') out.append(c)
            i++
        }
        return out.toString()
    }

    fun toChatMessage(line: IrcLine): ChatMessage? {
        if (line.command != "PRIVMSG" || line.params.size < 2) return null
        val user = line.prefix.substringBefore('!')
        var text = line.params[1]
        if (text.startsWith("\u0001ACTION ")) text = text.removePrefix("\u0001ACTION ").removeSuffix("\u0001")
        return ChatMessage(
            id = line.tags["id"].orEmpty(),
            user = user,
            name = line.tags["display-name"].orEmpty().ifEmpty { user },
            text = text,
            color = line.tags["color"].orEmpty()
        )
    }
}
