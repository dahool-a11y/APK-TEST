package com.blumenthal.irlcam

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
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
import com.blumenthal.irlcam.dji.DjiDeviceState

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var cameraButton: Button
    private lateinit var liveButton: Button
    private lateinit var muteButton: Button
    private lateinit var chatPanel: LinearLayout
    private lateinit var chatText: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var chatInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Engine.init(this)
        setContentView(buildLayout())
        requestPermissions()
    }

    private fun buildLayout(): View {
        status = label("", 13f).apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }

        val preview = PreviewView(this)
        preview.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                Engine.attachPreview(preview)
                Engine.onChange?.invoke()
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) = Engine.detachPreview()
        })
        val frame = FrameLayout(this)
        frame.addView(preview, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))

        cameraButton = button("Kamera") {
            if (Engine.cameraActive) Engine.disconnectCamera() else Engine.connectCamera()
        }
        liveButton = button("LIVE gehen") { toggleLive() }
        muteButton = button("Ton an") { Engine.muted = !Engine.muted }
        val chatButton = button("Chat") {
            chatPanel.visibility = if (chatPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val settingsButton = button("Setup") { startActivity(Intent(this, SettingsActivity::class.java)) }

        val left = column()
        left.addView(status)
        left.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        left.addView(row(this, cameraButton, liveButton, muteButton, chatButton, settingsButton))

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

        return LinearLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
            addView(left, LinearLayout.LayoutParams(0, -1, 1f))
            addView(chatPanel, LinearLayout.LayoutParams(dp(230), -1))
        }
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
        status.text = "Kamera: $camera  |  Twitch: ${Engine.liveStatus}$upload$temperature\n${Engine.message}"
        cameraButton.text = if (Engine.cameraActive) "Kamera aus" else "Kamera an"
        liveButton.text = if (Engine.live) "Stop" else "LIVE gehen"
        muteButton.text = if (Engine.muted) "Ton AUS" else "Ton an"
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
        Engine.onChange = ::refresh
        Engine.onChatChange = ::refreshChat
        Engine.applySettings()
        refresh()
        refreshChat()
    }

    override fun onPause() {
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
