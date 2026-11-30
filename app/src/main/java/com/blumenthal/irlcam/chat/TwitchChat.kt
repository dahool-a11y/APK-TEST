package com.blumenthal.irlcam.chat

import java.io.BufferedReader
import java.io.Writer
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/**
 * Twitch-Chat über IRC. Ohne Token nur lesend (anonym).
 * Alle Callbacks kommen aus einem Hintergrund-Thread.
 */
class TwitchChat(
    private val channel: String,
    private val credentials: () -> Pair<String, String>?, // (Login, Token)
    private val listener: Listener
) {
    interface Listener {
        fun onMessage(message: ChatMessage)
        fun onDelete(messageId: String?, user: String?) // beides null = Chat geleert
        fun onStatus(text: String)
    }

    @Volatile private var running = false
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var writer: Writer? = null
    @Volatile var login: String? = null
        private set
    private val sender = Executors.newSingleThreadExecutor()

    val canSend: Boolean
        get() = login != null && writer != null

    fun start() {
        running = true
        thread(name = "twitch-chat") {
            var delay = 2_000L
            while (running) {
                try {
                    session()
                    delay = 2_000L
                } catch (e: Exception) {
                    if (running) listener.onStatus("Chat getrennt: ${e.message}")
                }
                writer = null
                runCatching { socket?.close() }
                if (running) {
                    Thread.sleep(delay)
                    delay = (delay * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    private fun session() {
        val auth = runCatching { credentials() }.getOrNull()
        val s = SSLSocketFactory.getDefault().createSocket("irc.chat.twitch.tv", 6697) as SSLSocket
        s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        s.soTimeout = 360_000 // Twitch pingt etwa alle 5 Minuten
        socket = s
        if (!running) return
        s.startHandshake()
        val reader: BufferedReader = s.inputStream.bufferedReader()
        val out = s.outputStream.writer()
        writer = out
        login = auth?.first
        send("CAP REQ :twitch.tv/tags twitch.tv/commands")
        if (auth != null) {
            send("PASS oauth:${auth.second}")
            send("NICK ${auth.first}")
        } else {
            send("NICK justinfan${(10000..99999).random()}")
        }
        send("JOIN #$channel")
        while (running) {
            val raw = reader.readLine() ?: throw java.io.IOException("Verbindung beendet")
            val line = IrcParser.parse(raw) ?: continue
            when (line.command) {
                "PING" -> send("PONG :${line.params.lastOrNull().orEmpty()}")
                "JOIN" -> if (line.prefix.startsWith("justinfan") || line.prefix.substringBefore('!') == login) {
                    listener.onStatus("Chat verbunden: #$channel" + if (login == null) " (nur lesen)" else "")
                }
                "PRIVMSG" -> IrcParser.toChatMessage(line)?.let(listener::onMessage)
                "CLEARMSG" -> listener.onDelete(line.tags["target-msg-id"], null)
                "CLEARCHAT" -> listener.onDelete(null, line.params.getOrNull(1))
                "NOTICE" -> listener.onStatus(line.params.lastOrNull().orEmpty())
                "RECONNECT" -> return
            }
        }
    }

    private fun send(text: String) {
        val out = writer ?: return
        synchronized(out) {
            out.write(text + "\r\n")
            out.flush()
        }
    }

    fun say(text: String) {
        val me = login ?: return
        val clean = text.replace('\r', ' ').replace('\n', ' ').take(450)
        sender.execute {
            runCatching {
                send("PRIVMSG #$channel :$clean")
                // Twitch schickt eigene Nachrichten nicht zurück
                listener.onMessage(ChatMessage("", me, me, clean, ""))
            }.onFailure { listener.onStatus("Senden fehlgeschlagen") }
        }
    }

    fun stop() {
        running = false
        writer = null
        sender.shutdown()
        val s = socket
        thread { runCatching { s?.close() } }
    }
}
