package com.blumenthal.irlcam.rtmp

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Winziger RTMP-Server, der genau EINEN Sender (die Kamera) annimmt.
 * Reines Java/Kotlin ohne Android-Abhängigkeiten.
 */
class RtmpServer(
    private val port: Int,
    private val streamKey: String,
    private val listener: Listener
) {
    interface Listener {
        fun onPublishStart()
        fun onVideo(data: ByteArray, timestampMs: Long)
        fun onAudio(data: ByteArray, timestampMs: Long)
        fun onPublishStop()
        fun onLog(message: String)
    }

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var client: Socket? = null
    private val lock = Any()
    private var publisher: Socket? = null

    /** Wirft eine IOException, wenn der Port belegt ist. */
    fun start() {
        if (serverSocket != null) return
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress(port))
        serverSocket = server
        thread(name = "rtmp-accept") {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                // Nur Geräte aus dem eigenen (privaten) Netz zulassen
                val address = socket.inetAddress
                if (!address.isSiteLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                    socket.close()
                    continue
                }
                thread(name = "rtmp-client") { Connection(socket).run() }
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        runCatching { client?.close() }
        serverSocket = null
        client = null
    }

    private class ChunkState {
        var timestamp = 0L
        var delta = 0L
        var length = 0
        var type = 0
        var streamId = 0
        var extended = false
        var buffer = ByteArray(0)
        var received = 0
    }

    private inner class Connection(private val socket: Socket) {
        private var inChunkSize = 128
        private val chunks = HashMap<Int, ChunkState>()
        private var windowSize = 2_500_000L
        private var bytesRead = 0L
        private var lastAck = 0L
        private lateinit var input: DataInputStream
        private lateinit var output: DataOutputStream

        fun run() {
            try {
                socket.soTimeout = 10_000
                socket.tcpNoDelay = true
                input = DataInputStream(Counting(BufferedInputStream(socket.getInputStream(), 65536)))
                output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                handshake()
                while (!socket.isClosed) readChunk()
            } catch (_: EOFException) {
                // Kamera hat die Verbindung beendet
            } catch (e: Exception) {
                listener.onLog("Kamera-Verbindung: ${e.message}")
            } finally {
                runCatching { socket.close() }
                synchronized(lock) {
                    if (publisher === socket) {
                        publisher = null
                        listener.onPublishStop()
                    }
                }
            }
        }

        private inner class Counting(private val source: InputStream) : InputStream() {
            override fun read(): Int = source.read().also { if (it >= 0) bytesRead++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                source.read(b, off, len).also { if (it > 0) bytesRead += it }
        }

        private fun handshake() {
            val version = input.readUnsignedByte()
            require(version == 3) { "Kein RTMP (Version $version)" }
            val c1 = ByteArray(1536).also { input.readFully(it) }
            output.writeByte(3)
            output.write(ByteArray(1536)) // S1
            output.write(c1)              // S2 = Echo von C1
            output.flush()
            input.readFully(ByteArray(1536)) // C2
        }

        private fun readChunk() {
            val first = input.readUnsignedByte()
            val format = first shr 6
            var id = first and 0x3F
            if (id == 0) id = 64 + input.readUnsignedByte()
            else if (id == 1) id = 64 + input.readUnsignedByte() + input.readUnsignedByte() * 256
            require(chunks.size < 64 || chunks.containsKey(id)) { "Zu viele Chunk-Streams" }
            val state = chunks.getOrPut(id) { ChunkState() }

            var field = 0L
            if (format <= 2) field = read24().toLong()
            if (format <= 1) {
                state.length = read24()
                state.type = input.readUnsignedByte()
                require(state.length <= 4_000_000) { "Nachricht zu groß" }
            }
            if (format == 0) state.streamId = Integer.reverseBytes(input.readInt())
            if (format <= 2) state.extended = field == 0xFFFFFFL
            if (state.extended) {
                val value = input.readInt().toLong() and 0xFFFFFFFFL
                if (format <= 2) field = value
            }

            val startsMessage = state.received == 0
            if (format == 0) {
                state.timestamp = field
                state.delta = 0
            } else if (format <= 2) {
                state.delta = field
                state.timestamp += field
            } else if (startsMessage) {
                state.timestamp += state.delta
            }
            if (startsMessage || state.buffer.size != state.length) {
                state.buffer = ByteArray(state.length)
                state.received = 0
            }

            val size = minOf(inChunkSize, state.length - state.received)
            input.readFully(state.buffer, state.received, size)
            state.received += size

            if (bytesRead - lastAck >= windowSize / 2) {
                lastAck = bytesRead
                send(2, 3, 0, int32(bytesRead.toInt()))
            }

            if (state.received >= state.length) {
                val data = state.buffer
                state.buffer = ByteArray(0)
                state.received = 0
                handle(state.type, state.streamId, state.timestamp, data)
            }
        }

        private fun handle(type: Int, streamId: Int, timestamp: Long, data: ByteArray) {
            when (type) {
                1 -> if (data.size >= 4) inChunkSize = readInt(data).coerceIn(1, 0xFFFFFF)
                2 -> if (data.size >= 4) chunks[readInt(data)]?.let { it.received = 0; it.buffer = ByteArray(0) }
                5 -> if (data.size >= 4) windowSize = readInt(data).toLong().coerceAtLeast(10_000)
                8 -> if (isPublisher()) listener.onAudio(data, timestamp)
                9 -> if (isPublisher()) listener.onVideo(data, timestamp)
                17 -> if (data.isNotEmpty()) command(streamId, data.copyOfRange(1, data.size))
                20 -> command(streamId, data)
            }
        }

        private fun isPublisher() = synchronized(lock) { publisher === socket }

        private fun command(streamId: Int, data: ByteArray) {
            val values = Amf0.decodeAll(data)
            val name = values.getOrNull(0) as? String ?: return
            val transaction = values.getOrNull(1) as? Double ?: 0.0
            when (name) {
                "connect" -> {
                    send(2, 5, 0, int32(2_500_000))                       // Window Ack Size
                    send(2, 6, 0, int32(2_500_000) + byteArrayOf(2))      // Peer Bandwidth
                    send(2, 1, 0, int32(4096))                            // Chunk Size
                    send(3, 20, 0, Amf0.encode(
                        "_result", transaction,
                        mapOf("fmsVer" to "FMS/3,0,1,123", "capabilities" to 31),
                        mapOf(
                            "level" to "status",
                            "code" to "NetConnection.Connect.Success",
                            "description" to "Connection succeeded.",
                            "objectEncoding" to 0
                        )
                    ))
                }
                "createStream" -> send(3, 20, 0, Amf0.encode("_result", transaction, null, 1))
                "releaseStream", "FCPublish" -> send(3, 20, 0, Amf0.encode("_result", transaction, null, null))
                "publish" -> {
                    val key = (values.getOrNull(3) as? String)?.substringBefore('?')
                    if (key != streamKey) {
                        listener.onLog("Falscher Kamera-Schlüssel abgelehnt")
                        socket.close()
                        return
                    }
                    synchronized(lock) {
                        // Neue Verbindung ersetzt eine eventuell hängende alte
                        val old = publisher
                        publisher = socket
                        client = socket
                        if (old != null) {
                            runCatching { old.close() }
                            listener.onPublishStop()
                        }
                        listener.onPublishStart()
                    }
                    send(2, 4, 0, byteArrayOf(0, 0) + int32(streamId)) // Stream Begin
                    send(5, 20, streamId, Amf0.encode(
                        "onStatus", 0, null,
                        mapOf(
                            "level" to "status",
                            "code" to "NetStream.Publish.Start",
                            "description" to "Publishing"
                        )
                    ))
                }
                "deleteStream", "FCUnpublish" -> if (isPublisher()) socket.close()
            }
        }

        private var outChunkSize = 128

        private fun send(chunkId: Int, type: Int, streamId: Int, payload: ByteArray) {
            output.writeByte(chunkId)
            write24(0)
            write24(payload.size)
            output.writeByte(type)
            output.writeInt(Integer.reverseBytes(streamId))
            var offset = 0
            while (offset < payload.size) {
                if (offset > 0) output.writeByte(0xC0 or chunkId)
                val size = minOf(outChunkSize, payload.size - offset)
                output.write(payload, offset, size)
                offset += size
            }
            output.flush()
            if (type == 1) outChunkSize = readInt(payload)
        }

        private fun read24(): Int =
            (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()

        private fun write24(value: Int) {
            output.writeByte(value shr 16)
            output.writeByte(value shr 8)
            output.writeByte(value)
        }

        private fun readInt(d: ByteArray): Int =
            ((d[0].toInt() and 0xFF) shl 24) or ((d[1].toInt() and 0xFF) shl 16) or
                ((d[2].toInt() and 0xFF) shl 8) or (d[3].toInt() and 0xFF)

        private fun int32(v: Int) =
            byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    }
}
