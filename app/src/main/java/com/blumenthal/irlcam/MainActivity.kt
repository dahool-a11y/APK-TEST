package com.blumenthal.irlcam

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.blumenthal.irlcam.chat.Emotes
import android.text.style.ImageSpan
import android.graphics.drawable.BitmapDrawable
import com.blumenthal.irlcam.dji.DjiDeviceState

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var cameraTool: ToolButton
    private lateinit var liveButton: Button
    private lateinit var micTool: ToolButton
    private lateinit var speakerTool: ToolButton
    private lateinit var levelBar: LevelBar
    private lateinit var chatTool: ToolButton
    private lateinit var settingsTool: ToolButton
    private lateinit var speakTool: ToolButton
    private lateinit var alertsTool: ToolButton
    private lateinit var portraitAlerts: ToolButton
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 400)
        }
    }
    private lateinit var chatPanel: LinearLayout
    private lateinit var chatText: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var chatInput: EditText

    // Für den Wechsel zwischen Quer- und Hochformat
    private lateinit var root: LinearLayout
    private lateinit var cameraColumn: LinearLayout
    private lateinit var hud: FrameLayout
    private lateinit var frame: FrameLayout
    private lateinit var preview: PreviewView
    private lateinit var buttonRow: LinearLayout
    private lateinit var portraitInfo: LinearLayout
    private lateinit var portraitStatus: TextView
    private lateinit var portraitLevel: LevelBar
    private var chatWanted = true
    private var silentSince = 0L
    private var portrait = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Engine.init(this)
        setContentView(buildLayout())
        applyOrientation(resources.configuration)
        requestPermissions()
    }

    private fun buildLayout(): View {
        // Status liegt als Einblendung im Kamerabild: so verschiebt sich nie etwas
        status = label("", 12f).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = rounded(Color.argb(150, 0, 0, 0), 10)
            ellipsize = TextUtils.TruncateAt.END
            maxLines = 8
        }

        preview = PreviewView(this)
        preview.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                Engine.attachPreview(preview)
                Engine.onChange?.invoke()
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) = Engine.detachPreview()
        })
        frame = FrameLayout(this)
        frame.addView(preview, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))

        cameraTool = ToolButton(this, R.drawable.camera, "Kamera", "Kamera verbinden oder trennen") {
            if (Engine.cameraActive) Engine.disconnectCamera() else Engine.connectCamera()
        }
        liveButton = button("LIVE gehen") { toggleLive() }.apply {
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        }
        micTool = ToolButton(this, R.drawable.mic, "Mikro", "Mikrofon stumm schalten") { Engine.muted = !Engine.muted }
        speakerTool = ToolButton(this, R.drawable.speaker, "Hören", "Kameraton abhören") { Engine.monitoring = !Engine.monitoring }
        speakTool = ToolButton(this, R.drawable.tts, "TTS", "Chat vorlesen") { Engine.speaking = !Engine.speaking }
        alertsTool = ToolButton(this, R.drawable.bell, "Alerts", "Alert-Töne stumm schalten") { Engine.alertsMuted = !Engine.alertsMuted }
        portraitAlerts = ToolButton(this, R.drawable.bell, "Alerts", "Alert-Töne stumm schalten") { Engine.alertsMuted = !Engine.alertsMuted }
        chatTool = ToolButton(this, R.drawable.chat, "Chat", "Chat ein- oder ausblenden") {
            chatWanted = !chatWanted
            chatPanel.visibility = if (chatWanted) View.VISIBLE else View.GONE
            refresh()
        }
        settingsTool = ToolButton(this, R.drawable.settings, "Setup", "Einstellungen") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        cameraColumn = column()
        levelBar = LevelBar(this)
        val levelPill = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.argb(150, 0, 0, 0), 10)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addView(label("Ton", 11f, MUTED))
            addView(levelBar, LinearLayout.LayoutParams(dp(64), dp(6)).apply { marginStart = dp(8) })
        }
        hud = FrameLayout(this).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { marginEnd = dp(110) })
            addView(levelPill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        }
        frame.addView(hud, FrameLayout.LayoutParams(-1, -1))
        cameraColumn.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        buttonRow = LinearLayout(this).apply {
            background = rounded(SURFACE, 20)
            setPadding(dp(6), dp(8), dp(6), dp(8))
            listOf(cameraTool, micTool, speakerTool, speakTool, alertsTool, chatTool).forEach {
                addView(it, LinearLayout.LayoutParams(0, -2, 1f))
            }
            addView(liveButton, LinearLayout.LayoutParams(0, dp(48), 1.8f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            })
            addView(settingsTool, LinearLayout.LayoutParams(0, -2, 1f))
        }
        cameraColumn.addView(buttonRow, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })

        // Nur im Hochformat sichtbar: Kurzstatus neben dem kleinen Kamerabild
        portraitStatus = label("", 14f)
        portraitLevel = LevelBar(this)
        portraitInfo = column().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            addView(portraitStatus)
            addView(portraitLevel, LinearLayout.LayoutParams(dp(64), dp(6)).apply { topMargin = dp(8) })
            addView(portraitAlerts, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        }
        frame.addView(portraitInfo)

        chatText = label("", 14f).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        chatScroll = ScrollView(this).apply { addView(chatText) }
        chatInput = EditText(this).apply {
            hint = "Nachricht schreiben"
            setSingleLine()
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            background = rounded(SURFACE2, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, _ ->
                val value = text.toString().trim()
                if (value.isNotEmpty() && Engine.canChat) {
                    Engine.say(value)
                    setText("")
                }
                true
            }
        }
        chatPanel = column().apply {
            background = rounded(SURFACE, 20)
            addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(chatInput, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), dp(4), dp(8), dp(8)) })
        }

        root = LinearLayout(this).apply {
            setBackgroundColor(BG)
            fitsSystemWindows = true
            addView(cameraColumn)
            addView(chatPanel)
        }
        return root
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation(newConfig)
    }

    /**
     * Quer: Kamerabild groß mit Bedienung, Chat rechts.
     * Hochkant: kleines Kamerabild oben, darunter nur der Chat.
     * Es werden nur Größen geändert, damit die Vorschau weiterläuft. Der Stream bleibt immer 16:9.
     */
    private fun applyOrientation(config: Configuration) {
        portrait = config.orientation == Configuration.ORIENTATION_PORTRAIT
        val landscapeOnly = if (portrait) View.GONE else View.VISIBLE
        hud.visibility = landscapeOnly
        buttonRow.visibility = landscapeOnly
        portraitInfo.visibility = if (portrait) View.VISIBLE else View.GONE
        chatPanel.visibility = if (portrait || chatWanted) View.VISIBLE else View.GONE
        chatText.textSize = if (portrait) 16f else 14f
        root.orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        if (portrait) {
            val screen = resources.displayMetrics.widthPixels
            val width = screen * 55 / 100
            val height = width * 9 / 16
            preview.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.START)
            portraitInfo.layoutParams = FrameLayout.LayoutParams(screen - width, height, Gravity.END)
            frame.layoutParams = LinearLayout.LayoutParams(-1, height)
            cameraColumn.layoutParams = LinearLayout.LayoutParams(-1, -2)
            chatPanel.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
        } else {
            preview.layoutParams = FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)
            frame.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            cameraColumn.layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            chatPanel.layoutParams = LinearLayout.LayoutParams(dp(260), -1).apply { setMargins(0, dp(8), dp(8), dp(8)) }
        }
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        refresh()
    }

    private fun toggleLive() {
        if (Engine.live) {
            confirm("Stream beenden?") { Engine.stopLive() }
        } else if (!Engine.receiving) {
            confirm("Noch kein Kamerabild. Trotzdem starten?") { Engine.startLive() }
        } else if (!Engine.settings.testMode) {
            confirm("Jetzt öffentlich live gehen?") { Engine.startLive() }
        } else {
            Engine.startLive()
        }
    }

    private fun confirm(question: String, action: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(question)
            .setPositiveButton("Ja") { _, _ -> action() }
            .setNegativeButton("Nein", null)
            .show()
    }

    private fun refresh() {
        val camera = when {
            Engine.receiving -> "Bild da" + (Engine.cameraBattery?.let { " ($it %)" } ?: "")
            Engine.cameraState == DjiDeviceState.IDLE -> "aus"
            Engine.cameraState == DjiDeviceState.WIFI_SETUP_FAILED -> "WLAN-Fehler"
            else -> "verbinde …"
        }
        val upload = if (Engine.uploadKbps > 0) " ${Engine.uploadKbps} kbps" else ""
        val temperature = Engine.phoneTemperature()?.let { "  |  Akku %.0f °C".format(it) } ?: ""
        val level = Engine.audioLevel()
        levelBar.level = level
        portraitLevel.level = level
        val live = if (Engine.live) "● ${Engine.liveLabel}$upload" else "offline"
        setIfChanged(portraitStatus, "$live\nKamera: $camera" + if (Engine.muted) "\nMikrofon AUS" else "")
        // Erst warnen, wenn länger kein Ton kommt; kurze Aussetzer nicht
        val now = SystemClock.elapsedRealtime()
        if (!Engine.receiving || level != null) silentSince = 0 else if (silentSince == 0L) silentSince = now
        val problem = if (silentSince != 0L && now - silentSince > 5_000) "${Engine.audioProblem()}  " else ""
        val measured = if (Engine.settings.showDiagnostics && Engine.diagnosticsText.isNotEmpty()) "\n${Engine.diagnosticsText}" else ""
        setIfChanged(status, "Kamera: $camera  |  Twitch: ${Engine.liveLabel}$upload$temperature\n$problem${Engine.message}$measured")
        setIfChanged(liveButton, if (Engine.live) "Stop" else "LIVE gehen")
        liveButton.tint(if (Engine.live) RED else ACCENT)
        cameraTool.set(if (Engine.cameraActive) GREEN else GREY)
        micTool.set(if (Engine.muted) RED else GREY, if (Engine.muted) R.drawable.mic_off else R.drawable.mic)
        speakerTool.set(if (Engine.monitoring) GREEN else GREY)
        speakTool.set(if (Engine.speaking) GREEN else GREY)
        chatTool.set(if (chatWanted) GREEN else GREY)
        val bell = if (Engine.alertsMuted) R.drawable.bell_off else R.drawable.bell
        val bellColor = if (Engine.alertsMuted) RED else GREEN
        alertsTool.set(bellColor, bell)
        portraitAlerts.set(bellColor, bell)
        settingsTool.set(GREY)
    }

    private fun setIfChanged(view: TextView, text: String) {
        if (view.text.toString() != text) view.text = text
    }

    private val emoteRefresh = Runnable { refreshChat() }

    private fun refreshChat() {
        val text = SpannableStringBuilder(Engine.chatStatus)
        text.setSpan(ForegroundColorSpan(MUTED), 0, text.length, 0)
        for (message in Engine.chatMessages) {
            text.append("\n")
            val start = text.length
            if (message.system) {
                text.append(if (message.text.startsWith("⚠")) "" else "🔔 ").append(message.text)
                text.setSpan(ForegroundColorSpan(ACCENT_LIGHT), start, text.length, 0)
                text.setSpan(StyleSpan(Typeface.ITALIC), start, text.length, 0)
                continue
            }
            text.append(message.name)
            val color = runCatching { Color.parseColor(message.color) }.getOrDefault(Color.rgb(169, 112, 255))
            text.setSpan(ForegroundColorSpan(color), start, text.length, 0)
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, 0)
            text.append(": ")
            val bodyStart = text.length
            text.append(message.text)
            val size = (chatText.textSize * 1.4f).toInt()
            for (emote in message.emotes) {
                val image = Emotes.get(emote.id) ?: continue
                runCatching {
                    val from = bodyStart + message.text.offsetByCodePoints(0, emote.start)
                    val to = bodyStart + message.text.offsetByCodePoints(0, emote.end + 1)
                    val drawable = BitmapDrawable(resources, image)
                    drawable.setBounds(0, 0, size * image.width / image.height, size)
                    text.setSpan(ImageSpan(drawable, ImageSpan.ALIGN_BOTTOM), from, to, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        // Nur mitscrollen, wenn man nicht gerade ältere Nachrichten liest
        val atBottom = chatScroll.scrollY + chatScroll.height >= chatText.height - dp(40)
        chatText.text = text
        if (atBottom) chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        chatInput.visibility = if (Engine.settings.prefs.contains("chatToken")) View.VISIBLE else View.GONE
    }

    override fun onResume() {
        super.onResume()
        Engine.keepAlive()
        Engine.onChange = ::refresh
        Engine.onChatChange = ::refreshChat
        // Fertig geladene Emotes: Chat neu zeichnen (gebündelt, nicht bei jedem einzelnen)
        Emotes.onLoaded = {
            handler.removeCallbacks(emoteRefresh)
            handler.postDelayed(emoteRefresh, 250)
        }
        Engine.applySettings()
        handler.post(ticker)
        refreshChat()
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        Engine.onChange = null
        Engine.onChatChange = null
        Emotes.onLoaded = null
        handler.removeCallbacks(emoteRefresh)
        super.onPause()
    }

    private fun requestPermissions() {
        val wanted = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) {
            wanted += Manifest.permission.BLUETOOTH_SCAN
            wanted += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }
}
