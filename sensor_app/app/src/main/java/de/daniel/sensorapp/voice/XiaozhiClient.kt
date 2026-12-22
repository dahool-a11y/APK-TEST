package de.daniel.sensorapp.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import de.daniel.sensorapp.XiaozhiOtaClient
import androidx.core.content.ContextCompat
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * XIAOZHI WebSocket transport.
 *
 * Uses the documented device protocol: hello handshake, listen start/stop,
 * raw Opus v1 binary uplink and Opus downlink for neural TTS.
 */
class XiaozhiClient(
    context: Context,
    private val onText: (String, String) -> Unit,
    private val onTranscript: (String) -> Unit,
    private val onSpeaking: (Boolean) -> Unit,
    private val onListening: (Boolean) -> Unit,
    private val onStatus: (String, Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val sensorContext: () -> String,
    private val persona: () -> String,
    private val setPersona: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var mqttTransport: XiaozhiMqttUdpTransport? = null
    @Volatile private var sessionId: String? = null
    @Volatile private var connected = false
    @Volatile private var foreground = false
    @Volatile private var listeningWanted = true
    @Volatile private var recording = false
    @Volatile private var speaking = false

    private var audioRecord: AudioRecord? = null
    private var encoder: OpusEncoder? = null
    private var captureThread: Thread? = null
    private var decoder: OpusDecoder? = null
    private var audioTrack: AudioTrack? = null
    private var sampleRate = DOWNLINK_RATE
    private var helloTimeout: Runnable? = null
    // Safe handshake diagnostics; credentials and URL query values are never logged.
    @Volatile private var handshakeStage = "Nicht gestartet"
    @Volatile private var handshakeHttpCode: Int? = null
    @Volatile private var helloSent = false
    @Volatile private var serverHelloReceived = false
    @Volatile private var peerCloseCode: Int? = null
    @Volatile private var peerCloseReason = ""
    @Volatile private var peerMessageSummary = ""
    @Volatile private var requestIdentitySummary = ""
    @Volatile private var helloPayloadSummary = ""
    @Volatile private var responseServerSummary = ""

    fun isConnected(): Boolean = connected

    fun connectMqtt(config: XiaozhiOtaClient.MqttConfiguration, deviceId: String, clientId: String) {
        disconnect()
        listeningWanted = true
        handshakeStage = "MQTT-Verbindung wird vorbereitet"
        val transport = XiaozhiMqttUdpTransport(
            config = config,
            onControl = { raw -> handleText(null, raw) },
            onAudio = { packet -> if (speaking) playOpus(packet) },
            onConnected = { id, rate ->
                sessionId = id
                setupPlayback(rate)
                connected = true
                serverHelloReceived = true
                handshakeStage = "MQTT hello und UDP-Audiokanal bestätigt"
                onStatus("Mit XIAOZHI verbunden (MQTT/UDP)", true)
                if (foreground && listeningWanted) startListeningInternal()
            },
            onError = { message ->
                if (!connected) onStatus("XIAOZHI-Verbindung fehlgeschlagen", false)
                onError(message)
            }
        )
        mqttTransport = transport
        onStatus("Verbinde mit XIAOZHI über MQTT …", false)
        transport.connect()
    }

    fun connect(url: String, token: String, deviceId: String, clientId: String) {
        disconnect()
        listeningWanted = true
        if (url.isBlank()) {
            onError("Bitte zuerst die WebSocket-Adresse deines XIAOZHI-Servers eintragen.")
            return
        }
        handshakeStage = "WebSocket-Verbindung wird vorbereitet"
        handshakeHttpCode = null
        helloSent = false
        serverHelloReceived = false
        peerCloseCode = null
        peerCloseReason = ""
        peerMessageSummary = ""
        requestIdentitySummary = "Device-ID Format=${if (deviceId.matches(Regex("(?i)^[0-9a-f]{2}(:[0-9a-f]{2}){5}$"))) "MAC" else "ungewoehnlich"}; Client-ID UUID=${runCatching { UUID.fromString(clientId); true }.getOrDefault(false)}; Token vorhanden=${token.isNotBlank()}"
        helloPayloadSummary = ""
        responseServerSummary = ""
        try {
            val request = Request.Builder()
                .url(url.trim())
                .header("Protocol-Version", "1")
                .header("Device-Id", deviceId)
                .header("Client-Id", clientId)
                .apply {
                    val auth = token.trim()
                    if (auth.isNotBlank()) {
                        // OTA may return a raw token or an already-prefixed Authorization value.
                        // Never send "Bearer Bearer ...".
                        header("Authorization", if (auth.contains(" ")) auth else "Bearer $auth")
                    }
                }
                .build()

            onStatus("Verbinde mit XIAOZHI …", false)
            socket = http.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    handshakeHttpCode = response.code
                    responseServerSummary = listOf("Server" to response.header("Server"), "Subprotocol" to response.header("Sec-WebSocket-Protocol"))
                        .filter { !it.second.isNullOrBlank() }
                        .joinToString("; ") { "${it.first}=${it.second!!.take(80)}" }
                    handshakeStage = "WebSocket geöffnet (HTTP ${response.code}); sende hello"
                    val hello = JSONObject()
                        .put("type", "hello")
                        .put("version", 1)
                        .put("features", JSONObject()
                            .put("mcp", true)
                            .put("mcp_20260728", true)
                            .put("udp_probe", false)
                            .put("aec", false)
                            .put("glyph_push", false))
                        .put("transport", "websocket")
                        .put("audio_params", JSONObject()
                            .put("format", "opus")
                            .put("sample_rate", UPLINK_RATE)
                            .put("channels", 1)
                            .put("frame_duration", FRAME_DURATION_MS))
                    helloPayloadSummary = "Hello: version=1; features=mcp,mcp_20260728,udp_probe,aec=false,glyph_push=false; transport=websocket; audio=opus/${UPLINK_RATE}/1/${FRAME_DURATION_MS}ms"
                    helloSent = webSocket.send(hello.toString())
                    handshakeStage = if (helloSent) {
                        "hello gesendet; warte auf Server-hello"
                    } else {
                        "WebSocket geöffnet, hello konnte nicht gesendet werden"
                    }

                    val timeout = Runnable {
                        if (socket === webSocket && !connected) {
                            handshakeStage = "Zeitüberschreitung nach hello; Server-hello nicht empfangen"
                            webSocket.cancel()
                            onError("XIAOZHI-Diagnose: ${diagnosticSummary()}. Innerhalb von 10 Sekunden kam kein Server-hello.")
                            onStatus("Handshake-Zeitüberschreitung", false)
                        }
                    }
                    helloTimeout = timeout
                    mainHandler.postDelayed(timeout, HELLO_TIMEOUT_MS)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val messageType = try { JSONObject(text).optString("type") } catch (_: Exception) { "unbekannt" }
                    if (messageType == "hello") {
                        serverHelloReceived = true
                        handshakeStage = "Server-hello empfangen"
                    } else if (!serverHelloReceived) {
                        val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                        val errorObject = json.optJSONObject("error")
                        val detail = json.optString("message")
                            .ifBlank { errorObject?.optString("message").orEmpty() }
                            .ifBlank { json.optString("error") }
                            .take(120)
                        peerMessageSummary = "Server-Nachricht vor hello: Typ=${messageType.take(32)}" +
                            if (detail.isBlank()) "" else "; Meldung=$detail"
                        handshakeStage = peerMessageSummary
                    }
                    handleText(webSocket, text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (speaking) playOpus(bytes.toByteArray())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    peerCloseCode = code
                    peerCloseReason = reason.take(120)
                    handshakeStage = "Gegenseite sendet Close-Frame"
                    // 1005 is a local-only status and must never be echoed.
                    if (code == 1005) {
                        webSocket.close(1000, "Peer sent empty close frame")
                    } else {
                        webSocket.close(code, reason)
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (socket !== webSocket) return
                    val stageAtClose = handshakeStage
                    val summary = diagnosticSummary(code, reason)
                    connected = false
                    sessionId = null
                    stopCapture(false)
                    stopPlayback()
                    speaking = false
                    onSpeaking(false)
                    handshakeStage = "Verbindung geschlossen"
                    if (code == 1005 || !serverHelloReceived) {
                        onError("XIAOZHI-Verbindung beendet. ${summary}. Phase: ${stageAtClose}.")
                        onStatus("Handshake fehlgeschlagen (Code ${code})", false)
                    } else {
                        onStatus("XIAOZHI getrennt (Code ${code})", false)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (socket !== webSocket) return
                    connected = false
                    sessionId = null
                    stopCapture(false)
                    stopPlayback()
                    speaking = false
                    onSpeaking(false)
                    val httpDetail = response?.let {
                        handshakeHttpCode = it.code
                        "HTTP ${it.code} ${it.message}".trim()
                    }
                    handshakeStage = "WebSocket-Fehler"
                    val detail = httpDetail ?: "${t.javaClass.simpleName}: ${t.message ?: "Unbekannter Verbindungsfehler"}"
                    onStatus("Verbindung fehlgeschlagen", false)
                    onError("XIAOZHI-Verbindung fehlgeschlagen: $detail. Phase: ${diagnosticSummary()}.")
                }
            })
        } catch (e: Exception) {
            onStatus("Verbindung fehlgeschlagen", false)
            onError("XIAOZHI: ${e.message ?: "Ungültige Server-Adresse"}")
        }
    }

    private fun diagnosticSummary(closeCode: Int? = peerCloseCode, closeReason: String = peerCloseReason): String {
        val http = handshakeHttpCode?.let { "HTTP $it" } ?: "HTTP-Status unbekannt"
        val close = closeCode?.let { "Close-Code $it" } ?: "kein Close-Code"
        val reason = closeReason.takeIf { it.isNotBlank() }?.let { ", Grund: $it" }.orEmpty()
        val peerMessage = peerMessageSummary.takeIf { it.isNotBlank() }?.let { "; $it" }.orEmpty()
        val identity = requestIdentitySummary.takeIf { it.isNotBlank() }?.let { "; $it" }.orEmpty()
        val hello = helloPayloadSummary.takeIf { it.isNotBlank() }?.let { "; $it" }.orEmpty()
        val server = responseServerSummary.takeIf { it.isNotBlank() }?.let { "; $it" }.orEmpty()
        return "$http; $close; hello gesendet: $helloSent; Server-hello empfangen: $serverHelloReceived$reason$identity$hello$server$peerMessage"
    }

    private fun handleText(webSocket: WebSocket?, raw: String) {
        try {
            val json = JSONObject(raw)
            when (json.optString("type")) {
                "hello" -> {
                    if (webSocket == null || json.optString("transport") != "websocket") {
                        onError("Unerwartete XIAOZHI-Hello-Nachricht für den aktiven Transport.")
                        webSocket?.close(1002, "Unexpected transport")
                        return
                    }
                    helloTimeout?.let(mainHandler::removeCallbacks)
                    helloTimeout = null
                    sessionId = json.optString("session_id").takeIf { it.isNotBlank() }
                    val params = json.optJSONObject("audio_params")
                    val rate = params?.optInt("sample_rate", DOWNLINK_RATE) ?: DOWNLINK_RATE
                    setupPlayback(rate)
                    connected = true
                    onStatus("Mit XIAOZHI verbunden", true)
                    if (foreground && listeningWanted) startListeningInternal()
                }
                "stt" -> {
                    val text = json.optString("text").trim()
                    if (text.isNotEmpty()) onTranscript(text)
                }
                "tts" -> when (json.optString("state")) {
                    "start" -> {
                        speaking = true
                        stopCapture(false)
                        onSpeaking(true)
                    }
                    "sentence_start" -> {
                        val text = json.optString("text").trim()
                        if (text.isNotEmpty()) onText(text, currentEmotion)
                    }
                    "stop" -> {
                        speaking = false
                        flushPlayback()
                        onSpeaking(false)
                        if (foreground && listeningWanted) startListeningInternal()
                    }
                }
                "llm" -> {
                    currentEmotion = json.optString("emotion", "neutral").ifBlank { "neutral" }
                    val text = json.optString("text").trim()
                    if (text.isNotEmpty()) onText(text, currentEmotion)
                }
                "alert" -> {
                    val text = json.optString("message").ifBlank { json.optString("status") }
                    if (text.isNotBlank()) onText(text, json.optString("emotion", "annoyed"))
                }
                "mcp" -> handleMcp(webSocket, json)
                "system" -> onStatus("XIAOZHI-System: ${json.optString("command")}", connected)
            }
        } catch (e: Exception) {
            onError("Ungültige XIAOZHI-Nachricht: ${e.message}")
        }
    }

    private var currentEmotion = "neutral"

    fun setForeground(active: Boolean) {
        foreground = active
        if (active) {
            if (connected && listeningWanted && !speaking) startListeningInternal()
        } else {
            stopCapture(true)
        }
    }

    fun startListening() {
        listeningWanted = true
        if (!connected) {
            onError("Noch nicht mit XIAOZHI verbunden. Bitte Server-Adresse und Zugangsdaten prüfen.")
            return
        }
        if (foreground && !speaking) startListeningInternal()
    }

    fun stopListening() {
        listeningWanted = false
        stopCapture(true)
    }

    private fun startListeningInternal() {
        if (!connected || !foreground || !listeningWanted || speaking || recording) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            onError("Mikrofonberechtigung fehlt. Bitte den Mikrofonzugriff für die App erlauben.")
            return
        }

        val minBuffer = AudioRecord.getMinBufferSize(
            UPLINK_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            onError("Das Mikrofon unterstützt das benötigte PCM-Audioformat nicht.")
            return
        }

        try {
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                UPLINK_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, FRAME_SAMPLES * 2 * 4)
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                onError("Das Mikrofon konnte nicht initialisiert werden.")
                return
            }
            val opus = OpusEncoder(UPLINK_RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP)
            opus.setBitrate(24_000)
            record.startRecording()
            audioRecord = record
            encoder = opus
            recording = true
            sendListenState("start")
            onListening(true)

            if (socket == null && mqttTransport == null) {
                stopCapture(false)
                return
            }
            captureThread = Thread({
                captureAudio(record, opus)
            }, "XiaoZhi-Microphone").apply { start() }
        } catch (e: SecurityException) {
            onError("Kein Zugriff auf das Mikrofon: ${e.message}")
            stopCapture(false)
        } catch (e: Exception) {
            onError("Mikrofonstart fehlgeschlagen: ${e.message}")
            stopCapture(false)
        }
    }

    private fun captureAudio(record: AudioRecord, opus: OpusEncoder) {
        val pcm = ShortArray(FRAME_SAMPLES)
        val packetBuffer = ByteArray(MAX_OPUS_PACKET)
        try {
            while (recording && !Thread.currentThread().isInterrupted) {
                var filled = 0
                while (filled < FRAME_SAMPLES && recording) {
                    val count = record.read(
                        pcm, filled, FRAME_SAMPLES - filled, AudioRecord.READ_BLOCKING
                    )
                    if (count > 0) {
                        filled += count
                    } else if (recording) {
                        throw IllegalStateException("AudioRecord.read Fehlercode $count")
                    }
                }
                if (!recording || filled != FRAME_SAMPLES) break
                val encoded = opus.encode(
                    pcm, 0, FRAME_SAMPLES, packetBuffer, 0, packetBuffer.size
                )
                if (encoded > 0 && !sendAudio(packetBuffer.copyOf(encoded))) {
                    throw IllegalStateException("XIAOZHI nimmt keine Audiodaten mehr an.")
                }
            }
        } catch (e: Exception) {
            if (recording) {
                onError("Mikrofon-/Opus-Übertragung fehlgeschlagen: ${e.message}")
                stopCapture(true)
            }
        }
    }

    private fun sendListenState(state: String) {
        val message = JSONObject()
            .put("type", "listen")
            .put("state", state)
            .put("mode", "auto")
        sessionId?.let { message.put("session_id", it) }
        sendControl(message.toString())
    }

    private fun sendControl(raw: String): Boolean {
        val mqtt = mqttTransport
        return if (mqtt != null) mqtt.publishControl(raw) else socket?.send(raw) == true
    }

    private fun sendAudio(packet: ByteArray): Boolean {
        val mqtt = mqttTransport
        return if (mqtt != null) mqtt.sendAudio(packet)
        else socket?.send(ByteString.of(*packet)) == true
    }

    private fun stopCapture(sendStop: Boolean) {
        val wasRecording = recording
        recording = false
        val record = audioRecord
        try {
            if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
        } catch (_: Exception) { }
        val thread = captureThread
        if (thread != null && thread !== Thread.currentThread()) {
            try { thread.join(600) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        try { record?.release() } catch (_: Exception) { }
        audioRecord = null
        encoder = null
        captureThread = null
        if (sendStop && wasRecording && connected) sendListenState("stop")
        onListening(false)
    }

    private fun setupPlayback(rate: Int) {
        val supported = setOf(8000, 12000, 16000, 24000, 48000)
        val actualRate = rate.takeIf { it in supported } ?: DOWNLINK_RATE
        if (decoder != null && sampleRate == actualRate && audioTrack != null) return
        stopPlayback()
        sampleRate = actualRate
        decoder = OpusDecoder(actualRate, 1)
        val minBuffer = AudioTrack.getMinBufferSize(
            actualRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(
            if (minBuffer > 0) minBuffer else actualRate / 5 * 2,
            actualRate / 5 * 2
        )
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(actualRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().also { it.play() }
    }

    private fun playOpus(packet: ByteArray) {
        try {
            val opus = decoder ?: return
            val pcm = ShortArray(5760)
            val samples = opus.decode(packet, 0, packet.size, pcm, 0, pcm.size, false)
            if (samples > 0) audioTrack?.write(pcm, 0, samples, AudioTrack.WRITE_BLOCKING)
        } catch (e: Exception) {
            onError("XIAOZHI-Audio konnte nicht dekodiert werden: ${e.message}")
        }
    }

    private fun flushPlayback() {
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        } catch (_: Exception) { }
    }

    private fun stopPlayback() {
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Exception) { }
        audioTrack = null
        decoder = null
    }

    private fun handleMcp(webSocket: WebSocket?, envelope: JSONObject) {
        val payload = envelope.optJSONObject("payload") ?: return
        val method = payload.optString("method")
        val id = payload.opt("id") ?: return
        val params = payload.optJSONObject("params") ?: JSONObject()
        val result = JSONObject()

        val modern = params.optJSONObject("_meta")
            ?.optString("io.modelcontextprotocol/protocolVersion") == "2026-07-28"

        when (method) {
            "server/discover" -> {
                result.put("resultType", "complete")
                    .put("supportedVersions", JSONArray().put("2026-07-28").put("2024-11-05"))
                    .put("capabilities", JSONObject().put("tools", JSONObject()))
                    .put("ttlMs", 60_000)
                    .put("cacheScope", "private")
                    .put("_meta", JSONObject().put(
                        "io.modelcontextprotocol/serverInfo",
                        JSONObject().put("name", "Sensor-Assistent").put("version", "0.3.0")
                    ))
            }
            "initialize" -> {
                result.put("protocolVersion", "2024-11-05")
                    .put("capabilities", JSONObject().put("tools", JSONObject()))
                    .put("serverInfo", JSONObject().put("name", "Sensor-Assistent").put("version", "0.3.0"))
            }
            "notifications/initialized" -> return
            "tools/list" -> {
                val emptyObject = JSONObject().put("type", "object").put("properties", JSONObject())
                val personaSchema = JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject().put(
                        "persona", JSONObject()
                            .put("type", "string")
                            .put("enum", JSONArray().put("frech").put("lieb").put("chaotisch"))
                    ))
                    .put("required", JSONArray().put("persona"))
                val tools = JSONArray()
                    .put(JSONObject()
                        .put("name", "sensor.get_state")
                        .put("description", "Liefert den aktuellen Zustand der Smartphone-Sensoren.")
                        .put("inputSchema", emptyObject))
                    .put(JSONObject()
                        .put("name", "assistant.get_persona")
                        .put("description", "Liefert die aktuell ausgewählte Persönlichkeit.")
                        .put("inputSchema", emptyObject))
                    .put(JSONObject()
                        .put("name", "assistant.set_persona")
                        .put("description", "Ändert die Persönlichkeit des Sensor-Assistenten.")
                        .put("inputSchema", personaSchema))
                result.put("tools", tools)
                if (modern) {
                    result.put("resultType", "complete")
                        .put("ttlMs", 60_000)
                        .put("cacheScope", "private")
                        .put("_meta", JSONObject().put(
                            "io.modelcontextprotocol/serverInfo",
                            JSONObject().put("name", "Sensor-Assistent").put("version", "0.3.0")
                        ))
                }
            }
            "tools/call" -> {
                val name = params.optString("name")
                val args = params.optJSONObject("arguments") ?: JSONObject()
                val output = when (name) {
                    "sensor.get_state" -> sensorContext()
                    "assistant.get_persona" -> persona()
                    "assistant.set_persona" -> {
                        val selected = args.optString("persona")
                        if (selected in setOf("frech", "lieb", "chaotisch")) {
                            setPersona(selected)
                            "Persönlichkeit auf $selected gesetzt."
                        } else "Unbekannte Persönlichkeit."
                    }
                    else -> "Unbekanntes Werkzeug: $name"
                }
                result.put("content", JSONArray().put(
                    JSONObject().put("type", "text").put("text", output)
                )).put("isError", name !in setOf(
                    "sensor.get_state", "assistant.get_persona", "assistant.set_persona"
                ))
                if (modern) {
                    result.put("resultType", "complete")
                        .put("_meta", JSONObject().put(
                            "io.modelcontextprotocol/serverInfo",
                            JSONObject().put("name", "Sensor-Assistent").put("version", "0.3.0")
                        ))
                }
            }
            else -> return
        }

        val responsePayload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("result", result)
        val response = JSONObject()
            .put("type", "mcp")
            .put("payload", responsePayload)
        sessionId?.let { response.put("session_id", it) }
        sendControl(response.toString())
    }

    fun disconnect() {
        listeningWanted = false
        stopCapture(false)
        connected = false
        sessionId = null
        helloTimeout?.let(mainHandler::removeCallbacks)
        helloTimeout = null
        val old = socket
        socket = null
        old?.close(1000, "App disconnect")
        val oldMqtt = mqttTransport
        mqttTransport = null
        oldMqtt?.disconnect(sendGoodbye = true)
        speaking = false
        stopPlayback()
        onSpeaking(false)
        onStatus("Nicht verbunden", false)
    }

    fun shutdown() {
        disconnect()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }

    companion object {
        private const val UPLINK_RATE = 16_000
        private const val DOWNLINK_RATE = 24_000
        private const val FRAME_DURATION_MS = 60
        private const val FRAME_SAMPLES = UPLINK_RATE * FRAME_DURATION_MS / 1000
        private const val MAX_OPUS_PACKET = 1275
        private const val HELLO_TIMEOUT_MS = 10_000L
    }
}
