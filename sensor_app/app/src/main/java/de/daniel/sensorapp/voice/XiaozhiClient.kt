package de.daniel.sensorapp.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import io.github.jaredmdobson.concentus.OpusDecoder
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * XIAOZHI WebSocket client.
 * The server supplies the LLM and neural TTS; Android's system TTS is deliberately not used.
 * Speech recognition remains pluggable and currently comes from Android SpeechRecognizer.
 */
class XiaozhiClient(
    private val onText: (String, String) -> Unit,
    private val onSpeaking: (Boolean) -> Unit,
    private val onStatus: (String, Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val sensorContext: () -> String,
    private val persona: () -> String,
    private val setPersona: (String) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var sessionId: String? = null
    @Volatile private var connected = false
    @Volatile private var sampleRate = 24000
    @Volatile private var currentEmotion = "neutral"
    private var decoder: OpusDecoder? = null
    private var audioTrack: AudioTrack? = null

    fun isConnected(): Boolean = connected && sessionId != null

    fun connect(url: String, token: String, deviceId: String, clientId: String) {
        disconnect()
        if (url.isBlank()) {
            onError("Bitte zuerst die XIAOZHI-WebSocket-Adresse eintragen.")
            return
        }
        try {
            val request = Request.Builder()
                .url(url.trim())
                .header("Protocol-Version", "1")
                .header("Device-Id", deviceId)
                .header("Client-Id", clientId)
                .apply {
                    if (token.isNotBlank()) header("Authorization", "Bearer ${token.trim()}")
                }
                .build()

            onStatus("Verbinde mit XIAOZHI …", false)
            socket = http.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val hello = JSONObject()
                        .put("type", "hello")
                        .put("version", 1)
                        .put("features", JSONObject().put("mcp", true))
                        .put("transport", "websocket")
                        .put("audio_params", JSONObject()
                            .put("format", "opus")
                            .put("sample_rate", 16000)
                            .put("channels", 1)
                            .put("frame_duration", 60))
                    webSocket.send(hello.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleText(webSocket, text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    playOpus(bytes.toByteArray())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    connected = false
                    sessionId = null
                    stopAudio()
                    onSpeaking(false)
                    onStatus("XIAOZHI getrennt", false)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    connected = false
                    sessionId = null
                    stopAudio()
                    onSpeaking(false)
                    val message = t.message ?: "Unbekannter Verbindungsfehler"
                    onStatus("Verbindung fehlgeschlagen", false)
                    onError("XIAOZHI: $message")
                }
            })
        } catch (e: Exception) {
            onStatus("Verbindung fehlgeschlagen", false)
            onError("XIAOZHI: ${e.message ?: "Ungültige Server-Adresse"}")
        }
    }

    private fun handleText(webSocket: WebSocket, raw: String) {
        try {
            val json = JSONObject(raw)
            when (json.optString("type")) {
                "hello" -> {
                    sessionId = json.optString("session_id").takeIf { it.isNotBlank() }
                    val params = json.optJSONObject("audio_params")
                    val rate = params?.optInt("sample_rate", 24000) ?: 24000
                    setupAudio(rate)
                    connected = sessionId != null
                    onStatus(if (connected) "Mit XIAOZHI verbunden" else "XIAOZHI: keine Session-ID", connected)
                    if (!connected) onError("Der Server hat keine Session-ID geliefert.")
                }
                "tts" -> when (json.optString("state")) {
                    "start" -> onSpeaking(true)
                    "stop" -> onSpeaking(false)
                    "sentence_start" -> {
                        val text = json.optString("text").trim()
                        if (text.isNotEmpty()) onText(text, currentEmotion)
                    }
                }
                "llm" -> {
                    currentEmotion = json.optString("emotion", "neutral").ifBlank { "neutral" }
                    val text = json.optString("text").trim()
                    if (text.isNotEmpty() && text.length > 2) onText(text, currentEmotion)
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

    /** Text mode: local speech recognition provides the transcript; XIAOZHI supplies the answer and TTS. */
    fun sendText(userText: String): Boolean {
        val ws = socket
        val session = sessionId
        if (!connected || ws == null || session == null) {
            onError("Noch nicht mit XIAOZHI verbunden. Bitte Server und Zugangsdaten prüfen.")
            return false
        }
        val character = when (persona()) {
            "lieb" -> "Antworte warmherzig, freundlich und aufmerksam, aber nicht kitschig."
            "chaotisch" -> "Sei spontan, überraschend, verspielt und leicht chaotisch, aber verständlich."
            else -> "Sei frech, schlagfertig, trocken und manchmal vorlaut. Du darfst necken und widersprechen, aber niemals beleidigend werden."
        }
        val enriched = "$character Antworte auf Deutsch. Reagiere konkret und natürlich, nicht wie ein Kundendienst. " +
            "Berücksichtige den folgenden Gerätezustand, ohne Werte zu erfinden: ${sensorContext()}. " +
            "Nachricht: $userText"
        val message = JSONObject()
            .put("session_id", session)
            .put("type", "listen")
            .put("state", "detect")
            .put("mode", "auto")
            .put("text", enriched)
            .put("source", "text")
        val sent = ws.send(message.toString())
        if (!sent) onError("Die Nachricht konnte nicht an XIAOZHI gesendet werden.")
        return sent
    }

    private fun setupAudio(rate: Int) {
        val supported = setOf(8000, 12000, 16000, 24000, 48000)
        val actualRate = rate.takeIf { it in supported } ?: 24000
        if (decoder != null && sampleRate == actualRate && audioTrack != null) return
        stopAudio()
        sampleRate = actualRate
        decoder = OpusDecoder(actualRate, 1)
        val minBuffer = AudioTrack.getMinBufferSize(
            actualRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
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
            .setBufferSizeInBytes(maxOf(minBuffer, actualRate / 5 * 2))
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

    private fun stopAudio() {
        try { audioTrack?.pause(); audioTrack?.flush(); audioTrack?.release() } catch (_: Exception) {}
        audioTrack = null
        decoder = null
    }

    private fun handleMcp(webSocket: WebSocket, envelope: JSONObject) {
        val payload = envelope.optJSONObject("payload") ?: return
        val method = payload.optString("method")
        val id = payload.opt("id") ?: return
        val params = payload.optJSONObject("params") ?: JSONObject()
        val result = JSONObject()
        if (method == "tools/list") {
            val tools = JSONArray()
                .put(JSONObject()
                    .put("name", "sensor.get_state")
                    .put("description", "Liefert den aktuellen Zustand der Smartphone-Sensoren.")
                    .put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject())))
                .put(JSONObject()
                    .put("name", "assistant.set_persona")
                    .put("description", "Ändert die Persönlichkeit des Sensor-Assistenten.")
                    .put("inputSchema", JSONObject().put("type", "object").put("properties",
                        JSONObject().put("persona", JSONObject().put("type", "string")
                            .put("enum", JSONArray().put("frech").put("lieb").put("chaotisch"))))
                        .put("required", JSONArray().put("persona"))))
            result.put("tools", tools)
        } else if (method == "tools/call") {
            val name = params.optString("name")
            val args = params.optJSONObject("arguments") ?: JSONObject()
            val output = when (name) {
                "sensor.get_state" -> sensorContext()
                "assistant.set_persona" -> {
                    val selected = args.optString("persona")
                    if (selected in setOf("frech", "lieb", "chaotisch")) {
                        setPersona(selected)
                        "Persönlichkeit auf $selected gesetzt."
                    } else "Unbekannte Persönlichkeit."
                }
                else -> "Unbekanntes Werkzeug: $name"
            }
            result.put("content", JSONArray().put(JSONObject().put("type", "text").put("text", output)))
                .put("isError", name !in setOf("sensor.get_state", "assistant.set_persona"))
        } else {
            return
        }
        val response = JSONObject()
            .put("session_id", sessionId ?: JSONObject.NULL)
            .put("type", "mcp")
            .put("payload", JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result))
        webSocket.send(response.toString())
    }

    fun disconnect() {
        connected = false
        sessionId = null
        socket?.close(1000, "App disconnect")
        socket = null
        stopAudio()
        onSpeaking(false)
        onStatus("Nicht verbunden", false)
    }

    fun shutdown() {
        disconnect()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }
}
