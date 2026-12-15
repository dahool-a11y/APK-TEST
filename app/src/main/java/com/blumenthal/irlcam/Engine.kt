package com.blumenthal.irlcam

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.BatteryManager
import android.os.Handler
import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import com.blumenthal.irlcam.chat.ChatMessage
import com.blumenthal.irlcam.chat.ChatSpeaker
import com.blumenthal.irlcam.chat.TwitchAuth
import com.blumenthal.irlcam.chat.TwitchChat
import com.blumenthal.irlcam.chat.TwitchEvents
import com.blumenthal.irlcam.chat.TwitchStats
import com.blumenthal.irlcam.dji.DjiDevice
import com.blumenthal.irlcam.dji.DjiDeviceDelegate
import com.blumenthal.irlcam.dji.DjiDeviceState
import com.blumenthal.irlcam.dji.SettingsDjiDeviceImageStabilization
import com.blumenthal.irlcam.dji.SettingsDjiDeviceModel
import com.blumenthal.irlcam.dji.SettingsDjiDeviceResolution
import com.blumenthal.irlcam.media.CameraAudioSource
import com.blumenthal.irlcam.media.CameraVideoSource
import com.blumenthal.irlcam.media.Diagnostics
import com.blumenthal.irlcam.media.EventLog
import com.blumenthal.irlcam.media.PcmConverter
import com.blumenthal.irlcam.media.PlayoutClock
import com.blumenthal.irlcam.overlay.OverlayRenderer
import com.blumenthal.irlcam.overlay.Variables
import com.blumenthal.irlcam.rtmp.Flv
import com.blumenthal.irlcam.rtmp.RtmpServer
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.gl.render.filters.`object`.ImageFilterRender
import com.pedro.library.generic.GenericStream
import com.pedro.library.util.BitrateAdapter
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.concurrent.thread

/** Herzstück der App. Lebt unabhängig von der Oberfläche. Nur vom Main-Thread bedienen. */
@SuppressLint("StaticFieldLeak") // hält nur den Application-Context
object Engine : ConnectChecker, DjiDeviceDelegate, RtmpServer.Listener {

    private const val RTMP_PORT = 1935
    private const val AUDIO_BITRATE = 128_000

    private lateinit var app: Context
    lateinit var settings: Settings
        private set
    lateinit var auth: TwitchAuth
        private set
    private lateinit var stream: GenericStream
    private lateinit var overlay: OverlayRenderer
    private val main = Handler(Looper.getMainLooper())

    private val diagnostics = Diagnostics(EventLog::add)
    private val video = CameraVideoSource(diagnostics)
    private val audio = CameraAudioSource()
    private val clock = PlayoutClock(EventLog::add)
    private var server: RtmpServer? = null
    private var camera: DjiDevice? = null
    private var chat: TwitchChat? = null
    private var chatChannel = ""
    private var preview: SurfaceView? = null
    private var filter: ImageFilterRender? = null
    private var preparedKey = ""
    private var nalLength = 4

    // Zustand für die Oberfläche
    var cameraState = DjiDeviceState.IDLE
        private set
    var receiving = false
        private set
    var live = false
        private set
    var liveStatus = "offline"
        private set
    var uploadKbps = 0L
        private set
    var message = ""
        private set
    var chatStatus = ""
        private set
    val chatMessages = ArrayList<ChatMessage>()
    var onChange: (() -> Unit)? = null
    var onChatChange: (() -> Unit)? = null

    var muted: Boolean
        get() = audio.muted
        set(value) {
            audio.muted = value
            changed()
        }

    var monitoring: Boolean
        get() = audio.monitor
        set(value) {
            audio.monitor = value
            changed()
        }

    /** Pegel 0..100 für den Balken, null = kein Ton. */
    fun audioLevel(): Int? = if (receiving) audio.level?.let { (Math.sqrt(it / 100.0) * 100).toInt() } else null

    /** Erklärung, falls trotz Kamerabild kein Ton ankommt. */
    fun audioProblem(): String = audio.error ?: when {
        audio.packets == 0L -> "Kamera sendet keinen Ton"
        !audio.hasConfig -> "Ton ohne Konfiguration (${audio.packets})"
        else -> "Ton nicht dekodierbar (${audio.format})"
    }

    // ---------- Variablen in der Texteinblendung ----------

    private var stats = TwitchStats.Stats()
    private var statsTime = 0L
    private var statsRunning = false
    private var statsGeneration = 0
    private var liveSince = 0L
    private var shownText = ""
    private var shownKey = ""

    /** Alles, was im Overlay sichtbar ist. Gleicher Schlüssel = gleiches Bild, also nicht neu zeichnen. */
    private fun overlayKey(): String = buildString {
        if (settings.clockEnabled) append(SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date()))
        append('|').append(shownText)
        if (settings.chatOverlay) chatMessages.filter { !it.system }.takeLast(6).forEach { append('|').append(it.name).append(it.text).append(it.color) }
    }

    val statsProblem: String
        get() = stats.problem

    private fun overlayText(): String = Variables.fill(settings.text) { name ->
        when (name) {
            // Auf 100 gerundet, damit nicht ständig neu gezeichnet wird
            "bitrate" -> ((uploadKbps + 50) / 100 * 100).toString()
            "dauer" -> Variables.duration(if (liveSince == 0L) 0 else SystemClock.elapsedRealtime() - liveSince)
            "zuschauer" -> stats.viewers?.toString() ?: "–"
            "follower" -> stats.followers?.toString() ?: "–"
            "abos" -> stats.subs?.toString() ?: "–"
            else -> null
        }
    }

    private fun resetStats() {
        statsGeneration++
        stats = TwitchStats.Stats()
        statsTime = 0
        statsRunning = false
    }

    private fun pollStats() {
        val now = SystemClock.elapsedRealtime()
        if (statsRunning || (statsTime != 0L && now - statsTime < 60_000)) return
        statsRunning = true
        statsTime = now
        val generation = statsGeneration
        val clientId = settings.clientId
        val channel = settings.channel
        val wantSubs = settings.text.contains("{abos}", ignoreCase = true)
        thread {
            val result = TwitchStats.fetch(auth, clientId, channel, wantSubs)
            main.post {
                if (generation != statsGeneration) return@post
                statsRunning = false
                // Bei kurzen Netzaussetzern die letzten Werte behalten
                stats = TwitchStats.Stats(
                    result.viewers ?: stats.viewers,
                    result.followers ?: stats.followers,
                    result.subs ?: stats.subs,
                    result.problem
                )
            }
        }
    }

    private val variableTick = object : Runnable {
        override fun run() {
            if (settings.textEnabled && settings.text.contains('{')) {
                if (Variables.usesTwitch(settings.text)) pollStats()
                if (overlayText() != shownText) updateOverlay()
            }
            main.postDelayed(this, 2_000)
        }
    }

    // ---------- Vorlesen ----------

    private var speaker: ChatSpeaker? = null

    /** Nach einem Wechsel der Stimme in den Einstellungen: neue Sprachausgabe aufbauen. */
    fun reloadSpeaker() {
        speaker?.shutdown()
        speaker = null
        if (speaking) speaker = ChatSpeaker(app, settings.ttsEngine, settings.ttsVoice)
    }

    var speaking: Boolean
        get() = settings.prefs.getBoolean("ttsEnabled", false)
        set(value) {
            settings.prefs.edit().putBoolean("ttsEnabled", value).apply()
            updateSpeaker()
            changed()
        }

    private fun updateSpeaker() {
        if (speaking) {
            if (speaker == null) speaker = ChatSpeaker(app, settings.ttsEngine, settings.ttsVoice)
            speaker?.problem?.let { report(it) }
        } else {
            speaker?.stop()
        }
    }

    private val adapter = BitrateAdapter { total ->
        stream.setVideoBitrateOnFly((total - AUDIO_BITRATE).coerceAtLeast(500_000))
    }

    private var initialized = false
    private lateinit var sounds: EventSounds
    private var events: TwitchEvents? = null
    private var eventsKey = ""
    var eventsStatus = ""
        private set

    fun init(context: Context) {
        if (initialized) return
        app = context.applicationContext
        com.blumenthal.irlcam.chat.Emotes.init(app.cacheDir)
        settings = Settings(app)
        auth = TwitchAuth(settings.prefs)
        overlay = OverlayRenderer(settings)
        sounds = EventSounds(app, settings)
        stream = GenericStream(app, this, video, audio)
        // Bleibt die Kamera kurz weg, wird das letzte Bild weiter gesendet
        stream.getGlInterface().setForceRender(true, 15)
        audio.shiftMs = {
            video.decodeDelayMs + settings.audioOffsetMs + if (preview == null) settings.screenOffOffsetMs else 0
        }
        initialized = true
        applySettings()
        updateSpeaker()
        main.postDelayed(clockTick, 15_000)
        main.postDelayed(variableTick, 2_000)
        main.postDelayed(diagnosticsTick, 5_000)
        main.postDelayed(batteryTick, 10_000)
        main.postDelayed(linkTick, 1_000)
        video.onResumed = { main.post { finishResume() } }
        watchNetwork()
    }

    // ---------- Diagnose und Netzwechsel ----------

    var diagnosticsText = ""
        private set
    private var reportCount = 0

    private val diagnosticsTick = object : Runnable {
        override fun run() {
            val text = diagnostics.report()
            diagnosticsText = if (receiving) text else ""
            if (receiving) {
                Log.i("IRLCam", text)
                // Alle 30 s eine Übersicht ins Protokoll
                if (++reportCount % 6 == 0) {
                    EventLog.add("Puffer ${settings.bufferMs} ms · Bild-Dekoder ${video.decodeDelayMs} ms · Ton-Versatz ${settings.audioOffsetMs} ms · Vorschau ${if (preview == null) "aus (+${settings.screenOffOffsetMs} ms)" else "an"} · $text")
                }
            }
            changed()
            main.postDelayed(this, 5_000)
        }
    }

    /** Kommt das Mobilfunknetz zurück oder wechselt es, verbindet der Chat sofort neu. */
    private fun watchNetwork() {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var current: Network? = null
                private var seen = false

                override fun onAvailable(network: Network) {
                    if (seen && network != current) main.post { chat?.reconnectNow() }
                    current = network
                    seen = true
                }

                override fun onLost(network: Network) {
                    current = null
                }
            })
        }
    }

    private val clockTick = object : Runnable {
        override fun run() {
            if (settings.clockEnabled) updateOverlay()
            changed()
            main.postDelayed(this, 15_000)
        }
    }

    /** Nach Änderungen in den Einstellungen aufrufen. */
    fun applySettings() {
        val key = "${settings.fullHd}-${settings.bitrateKbps}"
        if (key != preparedKey && !stream.isStreaming) {
            val view = preview
            if (stream.isOnPreview) stream.stopPreview()
            try {
                val width = if (settings.fullHd) 1920 else 1280
                val height = if (settings.fullHd) 1080 else 720
                val ok = stream.prepareVideo(width, height, settings.bitrateKbps * 1000, fps = 30, iFrameInterval = 2) &&
                    stream.prepareAudio(PcmConverter.OUTPUT_RATE, true, AUDIO_BITRATE)
                if (ok) preparedKey = key else report("Encoder konnte nicht vorbereitet werden")
            } catch (e: Exception) {
                report("Encoder-Fehler: ${e.message}")
            }
            view?.let { attachPreview(it) }
        }
        clock.delayMs = settings.bufferMs
        restartChatIfNeeded()
        restartEventsIfNeeded()
        updateOverlay(recreate = true)
    }

    // ---------- Vorschau ----------

    /**
     * Während des Streams bleibt auch ohne Bildschirm eine (unsichtbare, winzige) Vorschau am Laufen.
     * So arbeitet die Grafikverarbeitung im Hintergrund genau wie im Vordergrund und der Ton bleibt zum Bild synchron.
     */
    private var dummyReader: ImageReader? = null
    private var dummyActive = false

    private fun startDummyPreview() {
        if (dummyActive) return
        try {
            val reader = ImageReader.newInstance(64, 36, PixelFormat.RGBA_8888, 2)
            reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, main)
            dummyReader = reader
            stream.startPreview(reader.surface, 64, 36)
            dummyActive = true
            EventLog.add("Unsichtbare Vorschau läuft weiter (Stream im Hintergrund)")
        } catch (e: Exception) {
            EventLog.add("Unsichtbare Vorschau fehlgeschlagen: ${e.message}")
            dummyReader?.close()
            dummyReader = null
        }
    }

    private fun stopDummyPreview() {
        if (dummyActive) runCatching { stream.stopPreview() }
        dummyActive = false
        dummyReader?.close()
        dummyReader = null
    }

    fun attachPreview(view: SurfaceView) {
        if (preview == null) EventLog.add("Vorschau wieder da: Bild-Dekoder ${video.decodeDelayMs} ms")
        preview = view
        if (dummyActive) stopDummyPreview()
        if (stream.isOnPreview) {
            // Größe geändert (z. B. Chat ein-/ausgeblendet)
            stream.getGlInterface().setPreviewResolution(view.width, view.height)
            return
        }
        if (preparedKey.isEmpty() || !view.holder.surface.isValid) return
        try {
            stream.startPreview(view)
            updateOverlay(recreate = true)
        } catch (e: Exception) {
            report("Vorschau-Fehler: ${e.message}")
        }
    }

    fun detachPreview() {
        if (preview != null) EventLog.add("Vorschau getrennt (Bildschirm aus oder App im Hintergrund): Bild-Dekoder ${video.decodeDelayMs} ms")
        preview = null
        if (stream.isOnPreview) stream.stopPreview()
        if (stream.isStreaming && !quitting) startDummyPreview()
    }

    // ---------- Kamera ----------

    val cameraActive: Boolean
        get() = server != null

    private val closeServer = Runnable {
        server?.stop()
        server = null
        receiving = false
        keepAlive()
        changed()
    }

    fun cameraUrl(): String? {
        val ip = settings.phoneIp.ifEmpty { findLocalIp() } ?: return null
        return "rtmp://$ip:$RTMP_PORT/live/${settings.cameraKey}"
    }

    private fun findLocalIp(): String? {
        val candidates = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { nic ->
                nic.inetAddresses.toList()
                    .filter { it is Inet4Address && it.isSiteLocalAddress }
                    .map { nic.name to it.hostAddress }
            }
        // Samsung nennt den Hotspot meist swlan0 oder ap0; sonst normales WLAN
        for (prefix in listOf("swlan", "ap", "wlan1", "wlan")) {
            candidates.firstOrNull { it.first.startsWith(prefix) }?.let { return it.second }
        }
        return null
    }

    private fun startServer(): Boolean {
        if (server != null) return true
        return try {
            server = RtmpServer(RTMP_PORT, settings.cameraKey, this).also { it.start() }
            true
        } catch (e: Exception) {
            server = null
            report("Port $RTMP_PORT ist belegt: ${e.message}")
            false
        }
    }

    /** Startet den Empfang und weist die Kamera per Bluetooth an, an die App zu senden. */
    fun connectCamera() {
        main.removeCallbacks(closeServer)
        if (!startServer()) return
        keepAlive()
        val url = cameraUrl() ?: return report("Keine lokale IP gefunden. Ist der Hotspot an?")
        if (settings.cameraAddress.isEmpty() || settings.wifiSsid.isEmpty() || settings.wifiPassword.isEmpty()) {
            report("Empfang läuft: $url (Kamera/Hotspot in den Einstellungen fehlt)")
            return
        }
        report("Kamera sendet an $url")
        try {
            val device = camera ?: DjiDevice(app).also { it.delegate = this; camera = it }
            device.startLiveStream(
                address = settings.cameraAddress,
                wifiSsid = settings.wifiSsid,
                wifiPassword = settings.wifiPassword,
                rtmpUrl = url,
                resolution = if (settings.fullHd) SettingsDjiDeviceResolution.r1080p else SettingsDjiDeviceResolution.r720p,
                fps = 30,
                bitrateKbps = settings.cameraBitrateKbps,
                imageStabilization = SettingsDjiDeviceImageStabilization.OFF,
                model = SettingsDjiDeviceModel.OSMO_ACTION_3
            )
        } catch (e: Exception) {
            report("Bluetooth-Fehler: ${e.message}")
        }
    }

    fun disconnectCamera() {
        runCatching { camera?.stopLiveStream() }
        // Server kurz offen lassen, damit die Kamera sauber stoppen kann
        main.removeCallbacks(closeServer)
        main.postDelayed(closeServer, 4_000)
    }

    val cameraBattery: Int?
        get() = camera?.getBatteryPercentage()

    override fun djiDeviceStreamingState(device: DjiDevice, state: DjiDeviceState) {
        main.post {
            cameraState = state
            if (state == DjiDeviceState.WIFI_SETUP_FAILED) report("Kamera kommt nicht ins WLAN: Hotspot-Name/Passwort prüfen")
            changed()
        }
    }

    // ---------- RTMP-Empfang (Hintergrund-Threads) ----------

    override fun onPublishStart() {
        audio.reset()
        video.reset()
        clock.reset()
        diagnostics.reset()
        main.post {
            receiving = true
            report("Kamerabild kommt an")
        }
    }

    override fun onPublishStop() {
        main.post {
            receiving = false
            report("Kamerabild unterbrochen")
        }
    }

    override fun onVideo(data: ByteArray, timestampMs: Long) {
        when (val parsed = Flv.parseVideo(data, nalLength)) {
            is Flv.Video.Config -> {
                diagnostics.onHeader()
                nalLength = parsed.naluLengthSize
                video.onConfig(parsed)
            }
            is Flv.Video.Frame -> {
                val due = clock.schedule(timestampMs)
                diagnostics.onArrival(timestampMs, parsed.keyFrame, due)
                video.onFrame(parsed, due)
            }
            Flv.Video.Unsupported -> main.post { if (message != UNSUPPORTED) report(UNSUPPORTED) }
            Flv.Video.Ignored -> Unit
        }
    }

    private const val BRB_BITRATE = 150_000
    private const val SEND_ITEMS_PER_SEC = 77 // ca. 30 Bilder + 47 Tonpakete pro Sekunde
    private const val FLUSH_SECONDS = 3
    private const val MIN_CAP_BITRATE = 900_000
    private const val BRB_PROBE_BITRATE = 700_000
    private const val BRB_FIRST_WAIT = 20_000L
    private const val BRB_MAX_WAIT = 120_000L
    private const val STALL_WARN_MS = 10_000L
    private const val STALL_RETRY_MS = 20_000L

    private const val UNSUPPORTED = "Kamera sendet kein H.264 – bitte in der Kamera H.264 einstellen"

    override fun onAudio(data: ByteArray, timestampMs: Long) {
        when (val parsed = Flv.parseAudio(data)) {
            is Flv.Audio.Config -> audio.onConfig(parsed)
            is Flv.Audio.Frame -> {
                diagnostics.onAudio()
                audio.onFrame(parsed.data, clock.schedule(timestampMs))
            }
            Flv.Audio.Ignored -> {
                val formatId = if (data.isEmpty()) 10 else (data[0].toInt() and 0xFF) shr 4
                if (formatId != 10) audio.onUnsupported(formatId)
            }
        }
    }

    override fun onLog(message: String) {
        Log.d("IRLCam", message)
        main.post { report(message) }
    }

    // ---------- Twitch ----------

    fun startLive() {
        if (stream.isStreaming) return
        val srt = settings.useSrt
        if (srt && !settings.srtUrl.startsWith("srt://")) return report("SRT-Adresse fehlt oder beginnt nicht mit srt:// (Einstellungen)")
        if (!srt && settings.streamKey.isEmpty()) return report("Stream-Key fehlt (Einstellungen)")
        if (preparedKey.isEmpty()) return report("Encoder nicht bereit")
        val suffix = if (settings.testMode) "?bandwidthtest=true" else ""
        try {
            adapter.setMaxBitrate(settings.bitrateKbps * 1000 + AUDIO_BITRATE)
            stream.getStreamClient().setReTries(1000)
            resetLink()
            liveStartUs = System.nanoTime() / 1000
            video.resetStamps()
            audio.resetStamps()
            EventLog.add("Stream wird gestartet (${if (srt) "SRT" else "RTMPS"})")
            stream.startStream(if (srt) settings.srtUrl else "rtmps://live.twitch.tv:443/app/${settings.streamKey}$suffix")
            live = true
            liveStatus = "verbinde …"
            updateOverlay(recreate = true)
            keepAlive()
        } catch (e: Exception) {
            report("Start fehlgeschlagen: ${e.message}")
        }
        changed()
    }

    fun stopLive(status: String = "offline") {
        stopTestRecording()
        if (stream.isStreaming) stream.stopStream()
        if (preview == null) stopDummyPreview()
        resetLink()
        live = false
        liveStatus = status
        uploadKbps = 0
        liveSince = 0
        keepAlive()
        changed()
        // Während des Streams geänderte Qualität jetzt übernehmen
        if (preparedKey != "${settings.fullHd}-${settings.bitrateKbps}") main.post { applySettings() }
    }

    override fun onConnectionStarted(url: String) = Unit // URL enthält den Stream-Key: nie anzeigen

    override fun onConnectionSuccess() {
        main.post {
            if (!live) return@post
            stream.getStreamClient().setReTries(1000)
            EventLog.add("Verbindung zu Twitch steht · ${stampInfo()}")
            startTestRecording()
            if (liveSince == 0L) liveSince = SystemClock.elapsedRealtime()
            connected = true
            lastBitrateAt = SystemClock.elapsedRealtime()
            if (stallWarned) {
                stallWarned = false
                stallRetried = false
                announceSystem("Twitch: Verbindung wieder da", "Verbindung zu Twitch wieder da", tone = false)
            }
            liveStatus = when {
                settings.useSrt -> "LIVE (SRT)"
                settings.testMode -> "TEST (nicht öffentlich)"
                else -> "LIVE"
            }
            changed()
        }
    }

    override fun onConnectionFailed(reason: String) {
        main.post {
            if (!live) return@post
            connected = false
            if ("rtmp" !in reason.lowercase()) EventLog.add("Verbindung zu Twitch fehlgeschlagen: $reason")
            if (stream.getStreamClient().reTry(5_000, reason, null)) {
                liveStatus = "verbinde neu …"
                changed()
            } else {
                stopLive("Fehler: $reason")
            }
        }
    }

    override fun onNewBitrate(bitrate: Long) {
        main.post {
            if (!live) return@post
            uploadKbps = bitrate / 1000
            lastBitrateAt = SystemClock.elapsedRealtime()
            if (stallWarned && connected) {
                stallWarned = false
                stallRetried = false
                announceSystem("Twitch: Upload läuft wieder", "Verbindung zu Twitch wieder da", tone = false)
            }
            // Im Pausenbild und beim Zurückschalten regelt die Pausenbild-Logik die Bitrate selbst
            if (brb == Brb.NONE) adapter.adaptBitrate(bitrate, stream.getStreamClient().hasCongestion())
            changed()
        }
    }

    override fun onDisconnect() = Unit

    override fun onAuthError() {
        main.post { stopLive("Stream-Key abgelehnt") }
    }

    override fun onAuthSuccess() = Unit

    // ---------- Chat ----------

    fun playTestSound(kind: String) = sounds.play(kind)

    private fun restartEventsIfNeeded(force: Boolean = false) {
        val wanted = settings.channel.isNotEmpty() && settings.prefs.contains("chatToken") &&
            EventSounds.anyConfigured(app)
        val key = if (wanted) "${settings.channel}|${settings.prefs.getString("chatLogin", "")}" else ""
        if (!force && key == eventsKey && events?.running != false) return
        events?.stop()
        events = null
        eventsKey = key
        eventsStatus = ""
        if (!wanted) return
        lateinit var created: TwitchEvents
        created = TwitchEvents(auth, settings.clientId, settings.channel, object : TwitchEvents.Listener {
            private fun onMain(block: () -> Unit) { main.post { if (events === created) block() } }
            override fun onEvent(kind: String, who: String, detail: String, id: String) = onMain { handleEvent(kind, who, detail, id) }
            override fun onStatus(text: String) = onMain { eventsStatus = text; EventLog.add(text) }
            override fun onLog(text: String) = onMain { EventLog.add(text) }
        })
        events = created
        created.start()
    }

    /** Alerts stumm: keine Töne, die Meldungen im Chat bleiben. Bleibt auch nach einem Neustart erhalten. */
    var alertsMuted: Boolean
        get() = settings.prefs.getBoolean("alertsMuted", false)
        set(value) {
            settings.prefs.edit().putBoolean("alertsMuted", value).apply()
            if (value) sounds.stop()
            changed()
        }

    fun playRewardSound(local: String) = sounds.playFile(EventSounds.rewardFile(app, local))

    private fun handleEvent(kind: String, who: String, detail: String, id: String) {
        val text = when (kind) {
            "follow" -> "Neuer Follower: $who"
            "sub" -> "Neues Abo: $who $detail".trim()
            "cheer" -> "$who: $detail"
            "raid" -> "Raid von $who ($detail)"
            else -> "$who löst ein: $detail"
        }
        report(text)
        // Im Chat sichtbar (auch bei stummen Alerts), aber nie vorgelesen
        chatMessages.add(
            ChatMessage("event-${SystemClock.elapsedRealtime()}", "", "", text + if (alertsMuted) " (Ton aus)" else "", "#B994FF", true)
        )
        while (chatMessages.size > 100) chatMessages.removeAt(0)
        chatChanged()
        if (alertsMuted) return
        if (kind == "redeem") {
            // Eigene Belohnung mit eigenem Ton, sonst der allgemeine Kanalpunkte-Ton
            val reward = settings.rewards.firstOrNull { it.id == id }
            val own = reward?.let { EventSounds.rewardFile(app, it.local) }
            if (own != null && own.exists()) sounds.playFile(own) else sounds.play(kind)
        } else {
            sounds.play(kind)
        }
    }

    fun restartChat() {
        restartEventsIfNeeded(force = true)
        resetStats() // nach An- oder Abmelden neu abfragen
        chat?.stop()
        chat = null
        chatChannel = ""
        restartChatIfNeeded()
    }

    private fun restartChatIfNeeded() {
        val channel = settings.channel
        if (channel == chatChannel) return
        resetStats()
        chat?.stop()
        chat = null
        chatChannel = channel
        chatMessages.clear()
        chatStatus = if (channel.isEmpty()) "Kein Kanal eingestellt" else "Chat verbindet …"
        if (channel.isNotEmpty()) {
            lateinit var created: TwitchChat
            created = TwitchChat(channel, auth::credentials, object : TwitchChat.Listener {
                // Meldungen eines bereits ersetzten Chats ignorieren
                private fun onMain(block: () -> Unit) {
                    main.post { if (chat === created) block() }
                }

                override fun onMessage(message: ChatMessage) = onMain {
                    chatMessages.add(message)
                    while (chatMessages.size > 100) chatMessages.removeAt(0)
                    if (speaking) speaker?.problem?.let { report(it) }
                    // Eigene Nachrichten nicht vorlesen
                    if (speaking && message.user != created.login) {
                        speaker?.speak(message, settings.prefs.getBoolean("ttsNames", true))
                    }
                    chatChanged()
                }

                override fun onDelete(messageId: String?, user: String?) = onMain {
                    speaker?.stop() // Gelöschtes nicht weiter vorlesen
                    when {
                        messageId != null -> chatMessages.removeAll { it.id == messageId }
                        user != null -> chatMessages.removeAll { it.user == user }
                        else -> chatMessages.clear()
                    }
                    chatChanged()
                }

                override fun onLog(text: String) = EventLog.add(text)

                override fun onStatus(text: String) = onMain {
                    chatStatus = text
                    onChatChange?.invoke()
                }
            })
            chat = created
            created.start()
        }
        onChatChange?.invoke()
    }

    val canChat: Boolean
        get() = chat?.canSend == true

    fun say(text: String) {
        chat?.say(text)
    }

    private var overlayPending = false

    private fun chatChanged() {
        onChatChange?.invoke()
        // Bei schnellem Chat höchstens zweimal pro Sekunde neu zeichnen
        if (settings.chatOverlay && !overlayPending) {
            overlayPending = true
            main.postDelayed({
                overlayPending = false
                updateOverlay()
            }, 500)
        }
    }

    // ---------- Overlays ----------

    private fun updateOverlay(recreate: Boolean = false) {
        val gl = stream.getGlInterface()
        try {
            val showBrb = brb != Brb.NONE
            if (recreate || (!overlay.hasContent() && !showBrb)) {
                if (filter != null) gl.clearFilters()
                filter = null
            }
            if (!overlay.hasContent() && !showBrb) return
            shownText = overlayText()
            val key = if (showBrb) "brb|${settings.brbText}" else overlayKey()
            if (!recreate && filter != null && key == shownKey) return
            shownKey = key
            val image = if (showBrb) overlay.renderBrb(settings.brbText)
            else overlay.render(chatMessages.filter { !it.system }, shownText)
            val current = filter
            if (current == null) {
                val created = ImageFilterRender()
                gl.addFilter(created)
                created.setImage(image)
                created.setScale(100f, 100f)
                created.setPosition(0f, 0f)
                filter = created
            } else {
                current.setImage(image)
            }
        } catch (e: Exception) {
            report("Overlay-Fehler: ${e.message}")
        }
    }

    // ---------- Akku-Warnung ----------

    private class WarnState {
        var last = 101
        var time = 0L
    }

    private val phoneWarn = WarnState()
    private val cameraWarn = WarnState()

    private val batteryTick = object : Runnable {
        override fun run() {
            if (!quitting) {
                runCatching { checkBattery() }
                main.postDelayed(this, 30_000)
            }
        }
    }

    private fun checkBattery() {
        if (!settings.batteryWarning) return
        val limit = settings.batteryLimit
        val intent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent != null) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            if (level >= 0 && scale > 0) {
                val percent = level * 100 / scale
                // Am Ladegerät keine Warnung; nach dem Laden darf wieder gewarnt werden
                if (charging) phoneWarn.last = 101 else warnIfLow(phoneWarn, "Handy", percent, limit)
            }
        }
        val camera = camera?.getBatteryPercentage()?.takeIf { it in 1..100 }
        if (camera != null) warnIfLow(cameraWarn, "Kamera", camera, limit)
    }

    /** Erst ab der Grenze, dann bei jedem weiteren Abfall um 5 Punkte und alle 5 Minuten als Erinnerung. */
    private fun warnIfLow(state: WarnState, name: String, percent: Int, limit: Int) {
        if (percent > limit) {
            if (percent > limit + 5) state.last = 101
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (state.last > 100 || percent <= state.last - 5 || now - state.time >= 5 * 60_000L) {
            state.last = percent
            state.time = now
            announceBattery(name, percent)
        }
    }

    fun testBatteryWarning() = announceBattery("Handy", 18)

    private fun announceBattery(name: String, percent: Int) {
        val speech = if (percent <= 10) "Achtung, $name-Akku nur noch $percent Prozent!" else "Achtung, $name-Akku bei $percent Prozent"
        announceSystem("⚠ $name-Akku $percent %", speech)
    }

    /**
     * Hinweis der App: Zeile im Chat (nie vorgelesen), danach Warnton und Durchsage mit der Handy-Stimme.
     * Kommt immer von der App selbst, nie aus dem Chat, und Zuschauer können den Warnton nicht tippen.
     */
    private fun announceSystem(line: String, speech: String, tone: Boolean = true) {
        report(line)
        chatMessages.add(
            ChatMessage("system-${SystemClock.elapsedRealtime()}", "", "", line + if (alertsMuted) " (Ton aus)" else "", "#FF6B6B", true)
        )
        while (chatMessages.size > 100) chatMessages.removeAt(0)
        chatChanged()
        if (alertsMuted || speech.isEmpty()) return
        if (tone) sounds.alarm { speakAnnouncement(speech, 4) } else speakAnnouncement(speech, 4)
    }

    // ---------- Verbindungswächter und Pausenbild ----------

    private enum class Brb { NONE, ACTIVE, RESUMING }

    private var brb = Brb.NONE
    private var brbManual = false
    private var brbSince = 0L
    private var brbWaitMs = BRB_FIRST_WAIT
    private var probeUntil = 0L
    private var congestionSecs = 0

    // Sendepuffer-Überwachung (Ton/Bild bleiben synchron, auch wenn das Netz schwankt)
    private var bitrateCap = 0
    private var lastFlushAt = 0L
    private var lastSendLogAt = 0L
    private var prevSentV = 0L
    private var prevSentA = 0L
    private var prevDropV = 0L
    private var prevDropA = 0L
    private var sendStatsMissing = false

    /** Ruft eine Zahl-Abfrage des Sendeclients auf. Per Reflection, damit eine fehlende Methode nie den Stream stört. */
    private fun clientNumber(name: String): Long? {
        return try {
            val client = stream.getStreamClient()
            val method = client.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
            if (method == null) {
                null
            } else {
                method.isAccessible = true
                (method.invoke(client) as? Number)?.toLong()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Verwirft alles, was noch im Sendepuffer liegt (Ton und Bild zusammen) und fordert ein neues Keyframe an. */
    private fun flushSendQueue(reason: String) {
        lastFlushAt = SystemClock.elapsedRealtime()
        val cleared = runCatching {
            val client = stream.getStreamClient()
            val method = client.javaClass.methods.firstOrNull { it.name == "clearCache" && it.parameterCount == 0 }
            method?.isAccessible = true
            method?.invoke(client)
            method != null
        }.getOrDefault(false)
        runCatching {
            val method = stream.javaClass.methods.firstOrNull { it.name == "requestKeyframe" && it.parameterCount == 0 }
            method?.isAccessible = true
            method?.invoke(stream)
        }
        EventLog.add("Sendepuffer geleert ($reason)" + if (cleared) "" else " – clearCache nicht verfügbar")
    }

    private var liveStartUs = 0L

    // ---------- Testaufnahme (zur Fehlersuche: Ist die Datei auf dem Handy synchron?) ----------

    private var recordFile: java.io.File? = null

    private fun startTestRecording() {
        if (recordFile != null || !settings.prefs.getBoolean("recordTest", false)) return
        try {
            val dir = app.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: app.filesDir
            val name = "IRLCam-Test-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.GERMANY).format(java.util.Date()) + ".mp4"
            val file = java.io.File(dir, name)
            val method = stream.javaClass.methods.firstOrNull {
                it.name == "startRecord" && it.parameterCount == 2 && it.parameterTypes[0] == String::class.java
            }
            if (method == null) return EventLog.add("Testaufnahme nicht verfügbar (startRecord fehlt)")
            val type = method.parameterTypes[1]
            val listener = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, args ->
                when (m.name) {
                    "hashCode" -> 0
                    "equals" -> false
                    "toString" -> "Aufnahme"
                    else -> { if (!args.isNullOrEmpty()) EventLog.add("Testaufnahme: ${args[0]}"); null }
                }
            }
            method.invoke(stream, file.path, listener)
            recordFile = file
            EventLog.add("Testaufnahme läuft: ${file.name}")
        } catch (e: Exception) {
            EventLog.add("Testaufnahme fehlgeschlagen: ${e.cause?.message ?: e.message}")
        }
    }

    private fun stopTestRecording() {
        val file = recordFile ?: return
        recordFile = null
        runCatching {
            stream.javaClass.methods.firstOrNull { it.name == "stopRecord" && it.parameterCount == 0 }?.invoke(stream)
        }
        kotlin.concurrent.thread(name = "record-save") {
            try {
                Thread.sleep(2000) // Datei wird beim Beenden noch fertig geschrieben
                if (!file.exists() || file.length() < 1000) return@thread EventLog.add("Testaufnahme leer")
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, file.name)
                        put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/IRLCam")
                        put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val resolver = app.contentResolver
                    val uri = resolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@thread EventLog.add("Testaufnahme: Speichern fehlgeschlagen")
                    resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    values.clear()
                    values.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    file.delete()
                    EventLog.add("Testaufnahme gespeichert: Filme/IRLCam/${file.name}")
                } else {
                    EventLog.add("Testaufnahme gespeichert: ${file.path}")
                }
            } catch (e: Exception) {
                EventLog.add("Testaufnahme speichern fehlgeschlagen: ${e.message}")
            }
        }
    }

    /** Wo liegen die Nullpunkte von Ton und Bild? Für die Suche nach einem Ton/Bild-Versatz. */
    private fun stampInfo(): String {
        fun rel(x: Long) = if (x == 0L) "noch keiner" else "+${(x - liveStartUs) / 1000} ms"
        val diff = if (audio.lastStampUs != 0L && video.lastStampUs != 0L) "${(audio.lastStampUs - video.lastStampUs) / 1000} ms" else "–"
        return "Stempel nach Start: erster Ton ${rel(audio.firstStampUs)}, erstes Bild ${rel(video.firstStampUs)} · Ton minus Bild jetzt $diff"
    }

    private fun watchSendQueue(now: Long) {
        val items = clientNumber("getItemsInCache")
        if (items == null) {
            if (!sendStatsMissing) {
                sendStatsMissing = true
                EventLog.add("Sendepuffer-Messung nicht verfügbar")
            }
            return
        }
        val capacity = clientNumber("getCacheSize") ?: Long.MAX_VALUE
        val seconds = items.toFloat() / SEND_ITEMS_PER_SEC
        // Stau-Schutz: Liegen mehrere Sekunden im Puffer, kommt Bild und Ton beim Zuschauer zu spät oder
        // auseinandergerissen an. Alles alte verwerfen, neu mit Keyframe beginnen, Bitrate-Obergrenze senken.
        val limit = minOf(FLUSH_SECONDS * SEND_ITEMS_PER_SEC.toLong(), capacity * 7 / 10)
        if (brb == Brb.NONE && items >= limit && now - lastFlushAt > 15_000) {
            flushSendQueue("Stau ${"%.1f".format(seconds)} s")
            val cap = if (bitrateCap == 0) settings.bitrateKbps * 1000 else bitrateCap
            bitrateCap = maxOf(MIN_CAP_BITRATE, cap * 85 / 100)
            adapter.setMaxBitrate(bitrateCap + AUDIO_BITRATE)
            EventLog.add("Bitrate-Obergrenze gesenkt auf ${bitrateCap / 1000} kbit/s")
        } else if (bitrateCap != 0 && now - lastFlushAt > 300_000) {
            // 5 Minuten ohne Stau: Obergrenze langsam wieder anheben
            bitrateCap = minOf(settings.bitrateKbps * 1000, bitrateCap * 110 / 100)
            adapter.setMaxBitrate(bitrateCap + AUDIO_BITRATE)
            lastFlushAt = now - 240_000
            if (bitrateCap >= settings.bitrateKbps * 1000) bitrateCap = 0
        }
        if (now - lastSendLogAt >= 30_000) {
            lastSendLogAt = now
            val sentV = clientNumber("getSentVideoFrames") ?: 0
            val sentA = clientNumber("getSentAudioFrames") ?: 0
            val dropV = clientNumber("getDroppedVideoFrames") ?: 0
            val dropA = clientNumber("getDroppedAudioFrames") ?: 0
            EventLog.add(
                "Senden: Puffer $items Pakete (~${"%.1f".format(seconds)} s) · gesendet Bild ${sentV - prevSentV} Ton ${sentA - prevSentA}" +
                    " · verworfen Bild ${dropV - prevDropV} Ton ${dropA - prevDropA} (30 s) · ${stampInfo()}" +
                    if (bitrateCap != 0) " · Obergrenze ${bitrateCap / 1000} kbit/s" else ""
            )
            prevSentV = sentV; prevSentA = sentA; prevDropV = dropV; prevDropA = dropA
        }
    }
    private var connected = false
    private var lastBitrateAt = 0L
    private var stallWarned = false
    private var stallRetried = false

    val liveLabel: String
        get() = liveStatus + if (brb != Brb.NONE) " · PAUSENBILD" else ""

    val brbManualActive: Boolean
        get() = brb != Brb.NONE && brbManual

    private val linkTick = object : Runnable {
        override fun run() {
            if (!quitting) {
                runCatching { checkLink() }
                main.postDelayed(this, 1_000)
            }
        }
    }

    private fun resetLink() {
        connected = false
        lastBitrateAt = 0
        stallWarned = false
        stallRetried = false
        congestionSecs = 0
        probeUntil = 0
        brbWaitMs = BRB_FIRST_WAIT
        bitrateCap = 0
        lastFlushAt = 0
        lastSendLogAt = 0
        prevSentV = 0; prevSentA = 0; prevDropV = 0; prevDropA = 0
        if (brb != Brb.NONE) leaveBrbSilently()
    }

    private fun leaveBrbSilently() {
        brb = Brb.NONE
        brbManual = false
        video.pause(false)
        video.onResumed = null
        video.onResumed = { main.post { finishResume() } }
        runCatching { stream.getGlInterface().setForceRender(true, 15) }
        updateOverlay(recreate = true)
    }

    private fun checkLink() {
        if (!live || !connected) {
            congestionSecs = 0
            return
        }
        val now = SystemClock.elapsedRealtime()
        watchSendQueue(now)
        // 1. Hängt der Upload, obwohl Twitch verbunden scheint?
        if (lastBitrateAt != 0L) {
            val silent = now - lastBitrateAt
            if (silent > STALL_WARN_MS && !stallWarned) {
                stallWarned = true
                announceSystem("⚠ Twitch: Upload hängt", "Achtung, die Verbindung zu Twitch hängt")
            }
            if (silent > STALL_RETRY_MS && !stallRetried) {
                stallRetried = true
                EventLog.add("Upload hängt seit ${silent / 1000} s: Verbindung wird neu aufgebaut")
                if (stream.getStreamClient().reTry(1_000, "Upload hängt", null)) {
                    connected = false
                    liveStatus = "verbinde neu …"
                    changed()
                }
                return
            }
        }
        // 2. Zu wenig Sendeleistung: Pausenbild
        val congested = runCatching { stream.getStreamClient().hasCongestion() }.getOrDefault(false)
        when (brb) {
            Brb.NONE -> {
                congestionSecs = if (congested) congestionSecs + 1 else 0
                val probing = now < probeUntil
                if (settings.brbEnabled && congestionSecs >= if (probing) 5 else 12) {
                    // Probe misslungen: beim nächsten Mal länger warten
                    brbWaitMs = if (probing) minOf(brbWaitMs * 2, BRB_MAX_WAIT) else BRB_FIRST_WAIT
                    enterBrb(manual = false)
                } else if (!probing && probeUntil != 0L) {
                    probeUntil = 0
                    brbWaitMs = BRB_FIRST_WAIT // Probe bestanden
                }
            }
            Brb.ACTIVE -> if (!brbManual && now - brbSince >= brbWaitMs) exitBrb()
            Brb.RESUMING -> Unit
        }
    }

    private fun enterBrb(manual: Boolean) {
        if (brb == Brb.ACTIVE) return
        brb = Brb.ACTIVE
        brbManual = manual
        brbSince = SystemClock.elapsedRealtime()
        congestionSecs = 0
        probeUntil = 0
        video.onResumed = { main.post { finishResume() } }
        video.pause(true)
        // Alles Alte aus dem Sendepuffer werfen, damit das Pausenbild sofort durchkommt
        flushSendQueue("Pausenbild")
        // Nur noch 1 Bild pro Sekunde und wenig Bitrate: das schafft auch ein sehr schwaches Netz
        runCatching { stream.getGlInterface().setForceRender(true, 1) }
        runCatching { stream.setVideoBitrateOnFly(BRB_BITRATE) }
        updateOverlay(recreate = true)
        if (manual) announceSystem("Pausenbild wird gesendet", "", tone = false)
        else announceSystem("⚠ Netz zu schwach: Pausenbild (1 Bild/s)", "Achtung, Netz zu schwach. Das Pausenbild läuft")
        changed()
    }

    private fun exitBrb() {
        if (brb != Brb.ACTIVE) return
        brb = Brb.RESUMING
        // Bis zum ersten neuen Kamerabild bleibt das Pausenbild stehen
        probeUntil = if (brbManual) 0 else SystemClock.elapsedRealtime() + 20_000
        runCatching { stream.getGlInterface().setForceRender(true, 15) }
        runCatching { stream.setVideoBitrateOnFly(if (brbManual) settings.bitrateKbps * 1000 else BRB_PROBE_BITRATE) }
        video.pause(false)
        flushSendQueue("Pausenbild beendet")
        if (!brbManual) announceSystem("Netz wird geprüft: Kamerabild kommt zurück", "", tone = false)
        brbManual = false
        changed()
    }

    private fun finishResume() {
        if (brb != Brb.RESUMING) return
        brb = Brb.NONE
        updateOverlay(recreate = true)
        changed()
    }

    /** Pausenbild von Hand ein- oder ausschalten (nur während des Streams). */
    fun toggleManualBrb(): Boolean {
        if (!live) return false
        if (brb == Brb.ACTIVE) { brbManual = true; exitBrb() } else if (brb == Brb.NONE) enterBrb(manual = true)
        return true
    }

    private fun speakAnnouncement(text: String, tries: Int) {
        val voice = speaker ?: ChatSpeaker(app, settings.ttsEngine, settings.ttsVoice).also { speaker = it }
        if (!voice.announce(text) && tries > 0) main.postDelayed({ speakAnnouncement(text, tries - 1) }, 1_000)
    }

    // ---------- Sonstiges ----------

    fun phoneTemperature(): Float? {
        val intent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val value = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
        return if (value > 0) value / 10f else null
    }

    /** Hält die App auch bei ausgeschaltetem Bildschirm am Laufen, bis sie beendet wird. */
    fun keepAlive() {
        if (!quitting) KeepAliveService.start(app)
    }

    // ---------- Beenden ----------

    var quitting = false
        private set

    /** Stoppt Stream, Kamera, Chat und Dienst und ruft dann [done] auf. */
    fun shutdown(done: () -> Unit) {
        if (quitting) return
        quitting = true
        EventLog.add("App wird beendet")
        runCatching { stopLive() }
        runCatching { camera?.stopLiveStream() }
        speaker?.stop()
        sounds.stop()
        events?.stop()
        events = null
        monitoring = false
        chat?.stop()
        chat = null
        val deadline = SystemClock.elapsedRealtime() + 5_000
        val finish = object : Runnable {
            override fun run() {
                val cameraBusy = camera != null && cameraState != DjiDeviceState.IDLE
                // Der Kamera etwas Zeit zum Stoppen geben, höchstens 5 s
                if (cameraBusy && SystemClock.elapsedRealtime() < deadline) {
                    main.postDelayed(this, 200)
                    return
                }
                runCatching { server?.stop() }
                server = null
                KeepAliveService.stop(app)
                done()
            }
        }
        main.postDelayed(finish, 800)
    }

    private fun report(text: String) {
        if ("rtmp" !in text) EventLog.add(text) // Adressen enthalten Schlüssel
        message = text
        changed()
    }

    private fun changed() {
        onChange?.invoke()
    }
}
