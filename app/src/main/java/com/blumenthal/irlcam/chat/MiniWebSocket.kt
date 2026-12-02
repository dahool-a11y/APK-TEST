package com.blumenthal.irlcam.chat

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Kleiner WebSocket-Client (nur wss, nur Text), damit keine zusätzliche Bibliothek nötig ist. */
class MiniWebSocket(private val url: String, private var readTimeoutMs: Int) {
    private var socket: Socket? = null
    private lateinit var input: InputStream
    private lateinit var output: OutputStream
    private val random = SecureRandom()

    fun connect() {
        val uri = URI(url)
        val host = uri.host
        val port = if (uri.port > 0) uri.port else 443
        val raw = Socket()
        raw.connect(InetSocketAddress(host, port), 10_000)
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
        socket = ssl
        ssl.soTimeout = 10_000
        ssl.startHandshake()
        input = BufferedInputStream(ssl.inputStream)
        output = ssl.outputStream
        val key = Base64.encodeToString(ByteArray(16).also(random::nextBytes), Base64.NO_WRAP)
        val path = uri.rawPath.orEmpty().ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
        output.write(
            ("GET $path HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray()
        )
        output.flush()
        val status = readLine()
        check(status.contains(" 101")) { "WebSocket abgelehnt: $status" }
        while (readLine().isNotEmpty()) Unit
        ssl.soTimeout = readTimeoutMs
    }

    fun setTimeout(ms: Int) {
        readTimeoutMs = ms
        runCatching { socket?.soTimeout = ms }
    }

    /** Nächste Textnachricht; null, wenn die Gegenseite schließt. */
    fun readText(): String? {
        var message: ByteArrayOutputStream? = null
        while (true) {
            val b0 = input.read()
            if (b0 < 0) return null
            val b1 = readByte()
            val fin = (b0 and 0x80) != 0
            val opcode = b0 and 0x0F
            var length = (b1 and 0x7F).toLong()
            if (length == 126L) length = ((readByte() shl 8) or readByte()).toLong()
            else if (length == 127L) {
                length = 0
                repeat(8) { length = (length shl 8) or readByte().toLong() }
            }
            require(length in 0..1_000_000) { "Nachricht zu groß" }
            val mask = if ((b1 and 0x80) != 0) ByteArray(4) { readByte().toByte() } else null
            val payload = ByteArray(length.toInt())
            var read = 0
            while (read < payload.size) {
                val n = input.read(payload, read, payload.size - read)
                if (n < 0) return null
                read += n
            }
            if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            when (opcode) {
                8 -> return null
                9 -> send(10, payload)
                1, 0 -> {
                    if (opcode == 1) message = ByteArrayOutputStream()
                    message?.write(payload)
                    if (fin && message != null) return message.toString("UTF-8")
                }
            }
        }
    }

    fun close() {
        runCatching { socket?.close() }
    }

    @Synchronized
    private fun send(opcode: Int, payload: ByteArray) {
        val frame = ByteArrayOutputStream()
        frame.write(0x80 or opcode)
        val size = payload.size
        when {
            size < 126 -> frame.write(0x80 or size)
            size < 65536 -> { frame.write(0x80 or 126); frame.write(size shr 8); frame.write(size and 0xFF) }
            else -> { frame.write(0x80 or 127); repeat(4) { frame.write(0) }; for (s in intArrayOf(24, 16, 8, 0)) frame.write((size shr s) and 0xFF) }
        }
        val mask = ByteArray(4).also(random::nextBytes)
        frame.write(mask)
        for (i in payload.indices) frame.write(payload[i].toInt() xor mask[i % 4].toInt())
        output.write(frame.toByteArray())
        output.flush()
    }

    private fun readByte(): Int {
        val b = input.read()
        if (b < 0) throw java.io.EOFException()
        return b
    }

    private fun readLine(): String {
        val line = StringBuilder()
        while (true) {
            val c = readByte()
            if (c == '\n'.code) break
            if (c != '\r'.code) line.append(c.toChar())
        }
        return line.toString()
    }
}
