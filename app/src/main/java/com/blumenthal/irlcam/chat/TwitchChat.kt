package com.blumenthal.irlcam.chat

import java.io.BufferedReader
import java.io.IOException
import java.io.Writer
import java.net.InetSocketAddress
import java.net.Socket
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
    private val listener: Listener,
    private val connect: () -> Pair<Socket, () -> Socket> = ::connectTwitch,
    private val pingAfterMs: Long = 8_000,
    private val deadAfterMs: Long = 16_000
) {
    interface Listener {
        fun onMessage(message: ChatMessage)
        fun onDelete(messageId: String?, user: String?) // beides null = Chat geleert
        fun onStatus(text: String)
        fun onLog(text: String) {}
    }

    @Volatile private var running = false
    // Die rohe TCP-Verbindung: ihr Schließen beendet auch bei Funkloch sofort das Lesen
    @Volatile private var socket: Socket? = null
    @Volatile private var writer: Writer? = null
    @Volatile private var lastReceived = 0L
    @Volatile var login: String? = null
        private set
    private val sender = Executors.newSingleThreadExecutor()
    private val wake = Object()
    private var wakeRequested = false

    val canSend: Boolean
        get() = login != null && writer != null

    fun start() {
        running = true
        thread(name = "twitch-chat") {
            var delay = FIRST_DELAY
            while (running) {
                var joined = false
                try {
                    session { joined = true }
                } catch (e: Exception) {
                    if (running) listener.onLog("Chat getrennt: ${e.javaClass.simpleName} ${e.message}")
                    if (running) listener.onStatus("Chat getrennt, verbinde neu …")
                }
                writer = null
                runCatching { socket?.close() }
                socket = null
                if (!running) break
                if (joined) delay = FIRST_DELAY
                synchronized(wake) {
                    if (!wakeRequested) wake.wait(delay)
                    delay = if (wakeRequested) FIRST_DELAY else (delay * 2).coerceAtMost(MAX_DELAY)
                    wakeRequested = false
                }
            }
        }
        // Wächter: bei Stille nachfragen, ohne Antwort neu verbinden
        thread(name = "twitch-watchdog", isDaemon = true) {
            while (running) {
                Thread.sleep(pingAfterMs / 4)
                val current = socket ?: continue
                val silent = (System.nanoTime() - lastReceived) / 1_000_000
                if (silent > deadAfterMs) {
                    if (!current.isClosed) listener.onLog("Chat: keine Antwort seit ${silent / 1000} s")
                    runCatching { current.close() }
                }
                else if (silent > pingAfterMs) runCatching { send("PING :irlcam") }
            }
        }
    }

    /** Nach einem Netzwechsel: alte Verbindung verwerfen und sofort neu aufbauen. */
    fun reconnectNow() {
        listener.onLog("Chat: Netzwechsel, verbinde neu")
        synchronized(wake) {
            wakeRequested = true
            wake.notifyAll()
        }
        val current = socket
        thread { runCatching { current?.close() } }
    }

    private fun session(onJoined: () -> Unit) {
        val auth = runCatching { credentials() }.getOrNull()
        val (raw, secure) = connect()
        lastReceived = System.nanoTime()
        socket = raw
        if (!running) return
        val s = secure()
        val reader: BufferedReader = s.getInputStream().bufferedReader()
        val out = s.getOutputStream().writer()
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
            val text = reader.readLine() ?: throw IOException("Verbindung beendet")
            lastReceived = System.nanoTime()
            val line = IrcParser.parse(text) ?: continue
            when (line.command) {
                "PING" -> send("PONG :${line.params.lastOrNull().orEmpty()}")
                "JOIN" -> if (line.prefix.startsWith("justinfan") || line.prefix.substringBefore('!') == login) {
                    onJoined()
                    listener.onStatus("Chat verbunden: #$channel" + if (login == null) " (nur lesen)" else "")
                }
                "PRIVMSG" -> {
                    ThirdPartyEmotes.ensure(line.tags["room-id"])
                    IrcParser.toChatMessage(line)?.let { listener.onMessage(ThirdPartyEmotes.annotate(it)) }
                }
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
                listener.onMessage(ThirdPartyEmotes.annotate(ChatMessage("", me, me, clean, "")))
            }.onFailure { listener.onStatus("Senden fehlgeschlagen") }
        }
    }

    fun stop() {
        running = false
        writer = null
        synchronized(wake) { wake.notifyAll() }
        sender.shutdown()
        val s = socket
        thread { runCatching { s?.close() } }
    }

    private companion object {
        const val FIRST_DELAY = 1_000L
        const val MAX_DELAY = 5_000L
    }
}

private const val HOST = "irc.chat.twitch.tv"
private const val PORT = 6697

/** TCP-Verbindung mit Zeitlimit; der zweite Teil legt TLS darüber. */
private fun connectTwitch(): Pair<Socket, () -> Socket> {
    val raw = Socket()
    try {
        raw.connect(InetSocketAddress(HOST, PORT), 6_000)
    } catch (e: Exception) {
        raw.close()
        throw e
    }
    return raw to {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val tls = factory.createSocket(raw, HOST, PORT, true) as SSLSocket
        tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        tls.startHandshake()
        tls
    }
}
