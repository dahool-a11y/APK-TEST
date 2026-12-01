package com.blumenthal.irlcam

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.blumenthal.irlcam.dji.DjiDeviceState

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var cameraButton: Button
    private lateinit var liveButton: Button
    private lateinit var micButton: ImageButton
    private lateinit var speakerButton: ImageButton
    private lateinit var levelBar: LevelBar
    private lateinit var chatButton: Button
    private lateinit var settingsButton: Button
    private lateinit var speakButton: Button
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
    private lateinit var header: LinearLayout
    private lateinit var frame: FrameLayout
    private lateinit var preview: PreviewView
    private lateinit var buttonRow: LinearLayout
    private lateinit var portraitInfo: LinearLayout
    private lateinit var portraitStatus: TextView
    private lateinit var portraitLevel: LevelBar
    private var chatWanted = true
    private var statusLines = 0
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
        status = label("", 13f).apply {
            setPadding(dp(8), dp(4), dp(8), dp(4))
            ellipsize = TextUtils.TruncateAt.END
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

        cameraButton = button("Kamera") {
            if (Engine.cameraActive) Engine.disconnectCamera() else Engine.connectCamera()
        }
        liveButton = button("LIVE gehen") { toggleLive() }
        micButton = iconButton(R.drawable.mic, "Mikrofon") { Engine.muted = !Engine.muted }
        speakerButton = iconButton(R.drawable.speaker, "Kameraton abhören") { Engine.monitoring = !Engine.monitoring }
        speakButton = button("TTS aus") { Engine.speaking = !Engine.speaking }
        chatButton = button("Chat") {
            chatWanted = !chatWanted
            chatPanel.visibility = if (chatWanted) View.VISIBLE else View.GONE
            refresh()
        }
        settingsButton = button("Setup") { startActivity(Intent(this, SettingsActivity::class.java)) }

        cameraColumn = column()
        levelBar = LevelBar(this)
        header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(status, LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("Ton", 11f, Color.LTGRAY))
            addView(levelBar, LinearLayout.LayoutParams(dp(64), dp(6)).apply {
                marginStart = dp(6)
                marginEnd = dp(8)
            })
        }
        cameraColumn.addView(header)
        cameraColumn.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        val buttons = listOf(cameraButton, liveButton, speakButton, chatButton, settingsButton)
        buttons.forEach {
            it.textSize = 12f
            it.setPadding(dp(2), 0, dp(2), 0)
            it.minWidth = 0
            it.minimumWidth = 0
        }
        buttonRow = row(this, cameraButton, liveButton, micButton, speakerButton, speakButton, chatButton, settingsButton)
        cameraColumn.addView(buttonRow)

        // Nur im Hochformat sichtbar: Kurzstatus neben dem kleinen Kamerabild
        portraitStatus = label("", 14f)
        portraitLevel = LevelBar(this)
        portraitInfo = column().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            addView(portraitStatus)
            addView(portraitLevel, LinearLayout.LayoutParams(dp(64), dp(6)).apply { topMargin = dp(8) })
        }
        frame.addView(portraitInfo)

        chatText = label("", 14f).apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        chatScroll = ScrollView(this).apply { addView(chatText) }
        chatInput = EditText(this).apply {
            hint = "Nachricht"
            setSingleLine()
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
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
            setBackgroundColor(Color.rgb(24, 24, 27))
            addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(chatInput)
        }

        root = LinearLayout(this).apply {
            setBackgroundColor(Color.BLACK)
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
        header.visibility = landscapeOnly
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
            chatPanel.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        } else {
            preview.layoutParams = FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)
            frame.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            cameraColumn.layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            chatPanel.layoutParams = LinearLayout.LayoutParams(dp(230), -1)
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
        val live = if (Engine.live) "● ${Engine.liveStatus}$upload" else "offline"
        portraitStatus.text = "$live\nKamera: $camera" + if (Engine.muted) "\nMikrofon AUS" else ""
        // Erst warnen, wenn länger kein Ton kommt; kurze Aussetzer nicht
        val now = SystemClock.elapsedRealtime()
        if (!Engine.receiving || level != null) silentSince = 0 else if (silentSince == 0L) silentSince = now
        val problem = if (silentSince != 0L && now - silentSince > 5_000) "${Engine.audioProblem()}  " else ""
        // Feste Höhe, damit sich das Vorschaubild nie verschiebt
        val lines = if (Engine.settings.showDiagnostics) 6 else 2
        if (lines != statusLines) {
            statusLines = lines
            status.setLines(lines)
        }
        val measured = if (Engine.settings.showDiagnostics && Engine.diagnosticsText.isNotEmpty()) "\n${Engine.diagnosticsText}" else ""
        status.text = "Kamera: $camera  |  Twitch: ${Engine.liveStatus}$upload$temperature\n$problem${Engine.message}$measured"
        cameraButton.text = if (Engine.cameraActive) "Kamera aus" else "Kamera an"
        liveButton.text = if (Engine.live) "Stop" else "LIVE gehen"
        speakButton.text = if (Engine.speaking) "TTS an" else "TTS aus"
        cameraButton.setActive(Engine.cameraActive)
        liveButton.setActive(Engine.live)
        micButton.tint(if (Engine.muted) RED else GREY)
        speakerButton.tint(if (Engine.monitoring) GREEN else GREY)
        speakButton.setActive(Engine.speaking)
        chatButton.setActive(chatWanted)
        settingsButton.setActive(false)
    }

    private fun refreshChat() {
        val text = SpannableStringBuilder(Engine.chatStatus)
        for (message in Engine.chatMessages) {
            text.append("\n")
            val start = text.length
            text.append(message.name)
            val color = runCatching { Color.parseColor(message.color) }.getOrDefault(Color.rgb(169, 112, 255))
            text.setSpan(ForegroundColorSpan(color), start, text.length, 0)
            text.append(": ").append(message.text)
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
        Engine.applySettings()
        handler.post(ticker)
        refreshChat()
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        Engine.onChange = null
        Engine.onChatChange = null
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
