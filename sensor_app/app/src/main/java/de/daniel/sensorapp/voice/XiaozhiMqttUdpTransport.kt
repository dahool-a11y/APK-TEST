package de.daniel.sensorapp.voice

import de.daniel.sensorapp.XiaozhiOtaClient
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Official XIAOZHI MQTT control + AES-CTR UDP Opus transport.
 * The broker credentials and both topics come only from the OTA response.
 */
internal class XiaozhiMqttUdpTransport(
    private val config: XiaozhiOtaClient.MqttConfiguration,
    private val onControl: (String) -> Unit,
    private val onAudio: (ByteArray) -> Unit,
    private val onConnected: (String, Int) -> Unit,
    private val onError: (String) -> Unit
) {
    private var mqtt: MqttAsyncClient? = null
    @Volatile private var udp: DatagramSocket? = null
    @Volatile private var udpAddress: InetAddress? = null
    @Volatile private var udpPort = 0
    @Volatile private var aesKey: ByteArray? = null
    @Volatile private var baseNonce: ByteArray? = null
    @Volatile private var sessionId = ""
    @Volatile private var localSequence = 0L
    @Volatile private var audioTimestamp = 0L
    private val subscribed = AtomicBoolean(false)
    @Volatile private var closed = false

    fun connect() {
        try {
            if (config.subscribeTopic.isBlank()) {
                throw IllegalStateException("Die OTA-Konfiguration enthält kein subscribe_topic. Ohne dieses Topic kann Android keine XIAOZHI-Antworten empfangen.")
            }
            val broker = parseEndpoint(config.endpoint)
            val client = MqttAsyncClient(broker, config.clientId, MemoryPersistence())
            mqtt = client
            client.setCallback(object : MqttCallbackExtended {
                override fun connectComplete(reconnect: Boolean, serverURI: String) {
                    if (reconnect && !closed) {
                        subscribed.set(false)
                        subscribeAndHello(client)
                    }
                }

                override fun connectionLost(cause: Throwable?) {
                    if (!closed) onError("XIAOZHI-MQTT-Verbindung verloren: " + (cause?.message ?: "Verbindung unterbrochen"))
                }

                override fun messageArrived(topic: String?, message: MqttMessage?) {
                    val raw = message?.payload?.toString(Charsets.UTF_8) ?: return
                    try {
                        val json = JSONObject(raw)
                        if (json.optString("type") == "hello") {
                            handleServerHello(json)
                        } else {
                            onControl(raw)
                        }
                    } catch (e: Exception) {
                        onError("Ungültige XIAOZHI-MQTT-Nachricht: " + (e.message ?: "JSON-Fehler"))
                    }
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
            })

            val options = MqttConnectOptions().apply {
                userName = config.username
                password = config.password.toCharArray()
                isCleanSession = true
                isAutomaticReconnect = true
                connectionTimeout = 20
                keepAliveInterval = config.keepAlive
            }
            client.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                    if (!closed) subscribeAndHello(client)
                }
                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    if (!closed) onError("XIAOZHI-MQTT-Anmeldung fehlgeschlagen: " + (exception?.message ?: "Broker-Verbindung abgelehnt"))
                }
            })
        } catch (e: Exception) {
            onError("XIAOZHI-MQTT konnte nicht gestartet werden: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun parseEndpoint(value: String): String {
        val input = value.trim()
        val normalized = when {
            input.startsWith("mqtts://", true) -> "ssl://" + input.substringAfter("://")
            input.startsWith("ssl://", true) -> input
            input.startsWith("mqtt://", true) -> "tcp://" + input.substringAfter("://")
            input.startsWith("tcp://", true) -> input
            "://" in input -> input
            else -> "ssl://" + input
        }
        val uri = URI(normalized)
        val scheme = uri.scheme?.lowercase() ?: throw IllegalArgumentException("MQTT-Endpunkt hat kein gültiges Schema.")
        val host = uri.host ?: throw IllegalArgumentException("MQTT-Endpunkt enthält keinen gültigen Host.")
        val port = if (uri.port > 0) uri.port else if (scheme == "tcp") 1883 else 8883
        if (scheme !in setOf("tcp", "ssl")) throw IllegalArgumentException("Nicht unterstütztes MQTT-Schema: " + scheme)
        return scheme + "://" + host + ":" + port
    }

    private fun subscribeAndHello(client: MqttAsyncClient) {
        if (!subscribed.compareAndSet(false, true)) return
        client.subscribe(config.subscribeTopic, 0, null, object : IMqttActionListener {
            override fun onSuccess(asyncActionToken: IMqttToken?) {
                if (closed) return
                val hello = JSONObject()
                    .put("type", "hello")
                    .put("version", 3)
                    .put("transport", "udp")
                    .put("features", JSONObject()
                        .put("mcp", true)
                        .put("mcp_20260728", true)
                        .put("udp_probe", false)
                        .put("aec", false)
                        .put("glyph_push", false))
                    .put("audio_params", JSONObject()
                        .put("format", "opus")
                        .put("sample_rate", 16000)
                        .put("channels", 1)
                        .put("frame_duration", 60))
                publish(hello.toString())
            }

            override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                subscribed.set(false)
                if (!closed) onError("XIAOZHI-MQTT-Antwortkanal konnte nicht abonniert werden: " + (exception?.message ?: "Subscribe fehlgeschlagen"))
            }
        })
    }

    private fun handleServerHello(json: JSONObject) {
        if (json.optString("transport") != "udp") {
            onError("XIAOZHI hat keinen UDP-Audiotransport bestätigt.")
            return
        }
        val id = json.optString("session_id")
        val udpConfig = json.optJSONObject("udp")
            ?: throw IllegalStateException("Server-hello enthält keine UDP-Konfiguration.")
        val host = udpConfig.optString("server")
        val port = udpConfig.optInt("port")
        val key = decodeHex(udpConfig.optString("key"))
        val nonce = decodeHex(udpConfig.optString("nonce"))
        require(id.isNotBlank()) { "Server-hello enthält keine session_id." }
        require(host.isNotBlank() && port in 1..65535) { "UDP-Server oder Port ist ungültig." }
        require(key.size == 16 && nonce.size == 16) { "AES-Key oder Nonce hat nicht 16 Byte." }

        val socket = DatagramSocket()
        socket.soTimeout = 1000
        udp?.close()
        udp = socket
        udpAddress = InetAddress.getByName(host)
        udpPort = port
        aesKey = key
        baseNonce = nonce
        sessionId = id
        localSequence = 0
        audioTimestamp = 0
        val rate = json.optJSONObject("audio_params")?.optInt("sample_rate", 24000) ?: 24000
        onConnected(id, rate)
        Thread({ receiveLoop(socket) }, "XiaoZhi-UDP-Receive").apply { isDaemon = true; start() }
    }

    private fun receiveLoop(socket: DatagramSocket) {
        val buffer = ByteArray(2048)
        while (!closed && udp === socket && !socket.isClosed) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                if (packet.length < 16 || (packet.data[packet.offset].toInt() and 0xff) != 1) continue
                val offset = packet.offset
                val header = packet.data.copyOfRange(offset, offset + 16)
                val headerView = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
                headerView.position(2)
                val payloadLength = headerView.short.toInt() and 0xffff
                headerView.position(12)
                val sequence = headerView.int.toLong() and 0xffffffffL
                if (payloadLength <= 0 || packet.length != 16 + payloadLength) continue
                val encrypted = packet.data.copyOfRange(offset + 16, offset + packet.length)
                val key = aesKey ?: continue
                val plain = crypt(Cipher.DECRYPT_MODE, key, header, encrypted)
                if (sequence > 0) onAudio(plain)
            } catch (_: java.net.SocketTimeoutException) {
                // Keep the receiver responsive to close/reconnect.
            } catch (e: Exception) {
                if (!closed && udp === socket) onError("XIAOZHI-UDP-Empfang fehlgeschlagen: " + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    fun publishControl(raw: String): Boolean {
        return try {
            publish(raw)
            true
        } catch (e: Exception) {
            onError("XIAOZHI-MQTT-Nachricht konnte nicht gesendet werden: " + (e.message ?: "Publish fehlgeschlagen"))
            false
        }
    }

    private fun publish(raw: String) {
        val client = mqtt ?: throw IllegalStateException("MQTT-Client ist nicht initialisiert.")
        if (!client.isConnected) throw IllegalStateException("MQTT ist nicht verbunden.")
        client.publish(config.publishTopic, MqttMessage(raw.toByteArray(Charsets.UTF_8)).apply { qos = 0 })
    }

    fun sendAudio(opus: ByteArray): Boolean {
        return try {
            val socket = udp ?: return false
            val address = udpAddress ?: return false
            val key = aesKey ?: return false
            val nonce = baseNonce?.copyOf() ?: return false
            if (opus.isEmpty() || opus.size > 65535) return false
            val seq = ++localSequence
            val timestamp = audioTimestamp
            audioTimestamp += 960
            val header = ByteBuffer.wrap(nonce).order(ByteOrder.BIG_ENDIAN)
            header.position(2)
            header.putShort(opus.size.toShort())
            header.position(8)
            header.putInt(timestamp.toInt())
            header.putInt(seq.toInt())
            val encrypted = crypt(Cipher.ENCRYPT_MODE, key, nonce, opus)
            val datagram = nonce + encrypted
            socket.send(DatagramPacket(datagram, datagram.size, address, udpPort))
            true
        } catch (e: Exception) {
            onError("XIAOZHI-UDP-Senden fehlgeschlagen: " + (e.message ?: e.javaClass.simpleName))
            false
        }
    }

    private fun crypt(mode: Int, key: ByteArray, iv: ByteArray, input: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(input)
    }

    private fun decodeHex(value: String): ByteArray {
        require(value.length % 2 == 0 && value.isNotBlank()) { "Ungültiger Hex-Wert." }
        return ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    fun disconnect(sendGoodbye: Boolean = true) {
        closed = true
        if (sendGoodbye && sessionId.isNotBlank()) {
            runCatching {
                publish(JSONObject().put("type", "goodbye").put("session_id", sessionId).toString())
            }
        }
        udp?.close()
        udp = null
        udpAddress = null
        aesKey = null
        baseNonce = null
        val client = mqtt
        mqtt = null
        runCatching { if (client?.isConnected == true) client.disconnectForcibly() }
        runCatching { client?.close() }
    }
}