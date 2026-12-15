package com.blumenthal.irlcam

import android.os.Process
import android.app.ActivityManager
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.Toast
import com.blumenthal.irlcam.media.EventLog
import com.blumenthal.irlcam.overlay.OverlayRenderer
import com.blumenthal.irlcam.chat.TwitchRewards
import com.blumenthal.irlcam.update.UpdateDialog
import com.blumenthal.irlcam.overlay.Variables
import kotlin.concurrent.thread

class SettingsActivity : Activity() {

    private lateinit var settings: Settings
    private lateinit var list: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var loginRun = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.init(this)
        settings = Engine.settings
        list = column().apply { setPadding(dp(16), dp(4), dp(16), dp(32)) }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(16), dp(8))
            addView(ImageButton(this@SettingsActivity).apply {
                setImageResource(R.drawable.back)
                contentDescription = "Zurück"
                background = oval(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(GREY)
                foreground = ripple(24, oval = true)
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(label("Einstellungen", 20f).apply { typeface = Typeface.DEFAULT_BOLD },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
        }
        val scroll = ScrollView(this).apply {
            val width = minOf(dp(640), resources.displayMetrics.widthPixels)
            addView(list, FrameLayout.LayoutParams(width, -2, Gravity.CENTER_HORIZONTAL))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            fitsSystemWindows = true
            addView(bar)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        build()
    }

    private fun build() {
        list.removeAllViews()

        section("Kamera (DJI Osmo Action 3)")
        val address = settings.cameraAddress
        add(label(if (address.isEmpty()) "Noch keine Kamera gewählt" else "Gewählt: $address"))
        add(button("Kamera suchen") { scan() })
        field("wifiSsid", "Hotspot-Name")
        field("wifiPassword", "Hotspot-Passwort", secret = true)
        field("phoneIp", "Handy-IP (leer = automatisch)")
        add(label("Adresse für die Kamera: ${Engine.cameraUrl() ?: "Hotspot ist aus"}", 12f, Color.LTGRAY))

        field("bufferMs", "Puffer gegen Ruckeln in ms (0–2000, mehr = ruhiger, aber verzögert)", "500", numeric = true)
        field("cameraBitrate", "Kamera-Bitrate in kbps (leer = 4000 bei 720p; weniger entlastet das WLAN)", numeric = true)
        field("audioOffset", "Ton-Versatz in ms (Ton kommt zu früh: z. B. 150; zu spät: -150)", signed = true)
        field("screenOffOffset", "Zusätzlicher Ton-Versatz bei ausgeschaltetem Bildschirm in ms (wie oben, nur dann)", signed = true)
        check("diagnostics", "Messwerte zum Kamerabild anzeigen (Fehlersuche)")
        section("Twitch")
        check("useSrt", "Über SRT-Relay senden statt direkt zu Twitch")
        field("srtUrl", "SRT-Adresse des Relays (srt://server:port?streamid=…)", secret = true)
        add(label("Bei SRT trägst du den Twitch-Stream-Key im Relay ein, nicht hier. Der Chat läuft weiter direkt über Twitch.", 12f, MUTED))
        field("streamKey", "Stream-Key (nur für direkten Versand)", secret = true)
        check("testMode", "Testmodus (nicht öffentlich)", true)
        check("fullHd", "1080p statt 720p (wärmer)")
        field("bitrate", "Video-Bitrate in kbps (800–6000)", "3500", numeric = true)

        section("Chat")
        field("channel", "Kanalname")
        field("clientId", "Eigene Client-ID (optional, leer = die eingebaute der App)")
        val login = settings.prefs.getString("chatLogin", null)
        if (login == null) {
            add(button("Bei Twitch anmelden") { login() })
        } else {
            add(button("$login abmelden") {
                Engine.auth.logout()
                Engine.restartChat()
                build()
            })
        }

        add(label(voiceSummary(), 13f, Color.WHITE), 14)
        add(button("Sprachausgabe und Stimme wählen") { chooseEngine() }, 10)
        check("ttsNames", "Beim Vorlesen den Namen nennen", true)
        add(label("TTS (Chat vorlesen) schaltest du auf dem Hauptbildschirm ein. Mit Kopfhörer, sonst hört es die Kamera mit.", 12f, Color.LTGRAY))

        section("Verbindungswächter")
        check("brbEnabled", "Bei sehr schwachem Netz ein Pausenbild senden (1 Bild pro Sekunde)", true)
        field("brbText", "Text auf dem Pausenbild", "Bin gleich zurück")
        add(label(
            "Hängt die Verbindung zu Twitch, meldet die App das mit Warnton, Durchsage und Chat-Zeile und baut sie nach 20 s neu auf. " +
                "Reicht das Netz nicht mehr, sendet sie ein Pausenbild mit Ton und prüft alle 20 bis 120 s, ob das Kamerabild wieder passt. " +
                "Das Logo aus den Overlays erscheint auf dem Pausenbild.",
            12f, MUTED
        ))
        add(button(if (Engine.brbManualActive) "Pausenbild beenden" else "Pausenbild jetzt senden (nur live)") {
            if (!Engine.toggleManualBrb()) toast("Nur während des Streams") else build()
        }, 10)

        section("Fehlersuche")
        check("recordTest", "Testaufnahme: während des Streams zusätzlich ein Video auf dem Handy speichern", false)
        add(label(
            "Die Datei landet nach dem Beenden unter Filme/IRLCam. Sie zeigt, ob Ton und Bild schon beim Kodieren versetzt sind " +
                "oder erst auf dem Weg zu Twitch. Sie braucht etwa 1 GB pro Stunde und etwas Akku. Nur zum Testen einschalten.",
            12f, MUTED
        ))

        section("Akku-Warnung")
        check("batteryWarning", "Warnen, wenn Handy oder Kamera fast leer sind", true)
        field("batteryLimit", "Warnen ab Prozent (5–50)", "20", numeric = true)
        add(label(
            "Die Warnung kommt von der App selbst: erst ein Warnton, dann eine Durchsage mit der Handy-Stimme, " +
                "und eine Zeile im Chat. Zuschauer können sie nicht auslösen. Am Ladegerät warnt das Handy nicht. " +
                "Mit stummen Alerts (Glocke) bleibt nur die Zeile im Chat.",
            12f, MUTED
        ))
        add(button("Warnung testen") { Engine.testBatteryWarning() }, 10)

        section("Töne bei Ereignissen")
        add(label(
            "Spielt am Handy einen Ton ab, wenn in deinem Kanal etwas passiert. Braucht die Anmeldung oben " +
                "und gilt nur für den eigenen Kanal. Nach diesem Update einmal ab- und neu anmelden. " +
                "Kanalpunkte, Bits und Abos gibt es erst ab Affiliate." +
                (Engine.eventsStatus.takeIf { it.isNotEmpty() }?.let { "\n\nStatus: $it" } ?: ""),
            12f, MUTED
        ))
        for ((index, kind) in EventSounds.KINDS.withIndex()) soundRow(index, kind.first, kind.second)
        field("soundVolume", "Lautstärke der Töne in % (0–100)", "80", numeric = true)

        section("Kanalpunkte-Belohnungen")
        add(label(
            "Legt Belohnungen direkt in deinem Twitch-Kanal an. Jede bekommt einen eigenen Ton. " +
                "Nach diesem Update einmal ab- und neu anmelden. Nur ab Affiliate. " +
                "Belohnungen, die die App anlegt, kann nur die App ändern oder löschen.",
            12f, MUTED
        ))
        for (reward in settings.rewards) rewardRow(reward)
        rewardTitle = EditText(this).apply { hint = "Name der Belohnung"; styleInput(this) }
        rewardCost = EditText(this).apply {
            hint = "Kosten in Kanalpunkten"
            inputType = InputType.TYPE_CLASS_NUMBER
            styleInput(this)
        }
        add(label("Neue Belohnung", 12f, MUTED), 18)
        add(rewardTitle!!, 4)
        add(rewardCost!!, 8)
        add(button("Bei Twitch anlegen") { createReward() }, 10)

        section("Overlays (werden mitgesendet)")
        check("logoEnabled", "Bild/Logo")
        add(button(if (settings.logoFile.exists()) "Anderes Bild wählen" else "Bild wählen") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            startActivityForResult(intent, PICK_IMAGE)
        })
        field("logoWidth", "Bildbreite in % (5–100; 100 = Vollbild-Rahmen)", "15", numeric = true)
        position("logoPosition", 2)
        check("textEnabled", "Texteinblendung")
        field("text", "Text (bis zu 6 Zeilen, Variablen siehe unten)", multiline = true)
        variableLegend()
        position("textPosition", 0)
        check("clockEnabled", "Uhrzeit")
        position("clockPosition", 1)
        check("chatOverlay", "Chat im Stream anzeigen")
        position("chatPosition", 3)

        section("Fehlersuche")
        add(button("Protokoll kopieren") {
            val version = packageManager.getPackageInfo(packageName, 0).versionName
            val text = "IRL Cam $version, Puffer ${settings.bufferMs} ms, ${if (settings.fullHd) "1080p" else "720p"}\n${EventLog.text()}"
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("IRL Cam", text))
            toast("${EventLog.size()} Einträge kopiert. Jetzt in den Chat einfügen.")
        })

        section("App-Update")
        add(label("Installiert: ${packageManager.getPackageInfo(packageName, 0).versionName}"))
        add(button("Nach Update suchen") { UpdateDialog.check(this, silent = false) }, 10)
        add(label("Die App prüft nie von selbst. Während eines Streams wird nicht installiert.", 12f, MUTED))

        section("App")
        add(button("App beenden") { confirmQuit() }.apply { tint(RED) })
        add(label("Ohne Beenden läuft die App auch bei ausgeschaltetem Bildschirm weiter.", 12f, Color.LTGRAY))

        section("Info")
        add(label("Kamerasteuerung aus dji-remote (MIT, © 2026 Dmytro Antonov), basierend auf Moblin. Streaming: RootEncoder (Apache 2.0).", 12f, Color.LTGRAY))
    }

    private fun confirmQuit() {
        val warning = if (Engine.live) "Der Stream läuft noch und wird beendet." else "Kamera, Chat und Vorlesen werden gestoppt."
        AlertDialog.Builder(this)
            .setTitle("App beenden?")
            .setMessage(warning)
            .setPositiveButton("Beenden") { _, _ ->
                toast("Wird beendet …")
                val tasks = getSystemService(ActivityManager::class.java)
                Engine.shutdown {
                    tasks.appTasks.forEach { it.finishAndRemoveTask() }
                    // Prozess beenden, damit wirklich nichts weiterläuft
                    Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 500)
                }
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private lateinit var card: LinearLayout

    /** Jeder Abschnitt ist eine Karte; [add] füllt immer die aktuelle. */
    private fun section(title: String) {
        list.addView(label(title.uppercase(), 12f, ACCENT_LIGHT).apply {
            letterSpacing = 0.08f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), 0, 0, 0)
        }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(22)
            bottomMargin = dp(8)
        })
        card = column().apply {
            background = rounded(SURFACE, 16)
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        list.addView(card)
    }

    private fun add(view: View, top: Int = 8) {
        card.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    }

    private fun field(
        key: String,
        title: String,
        default: String = "",
        secret: Boolean = false,
        numeric: Boolean = false,
        multiline: Boolean = false,
        signed: Boolean = false
    ) {
        add(label(title, 12f, MUTED), 14)
        add(EditText(this).apply {
            if (!multiline) setSingleLine()
            textSize = 15f
            setTextColor(Color.WHITE)
            background = rounded(SURFACE2, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = when {
                multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                signed -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                numeric -> InputType.TYPE_CLASS_NUMBER
                secret -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            setText(settings.prefs.getString(key, default))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    settings.prefs.edit().putString(key, s.toString()).apply()
                }
            })
        }, 4)
    }

    @Volatile private var pickingReward: String? = null
    private var rewardTitle: EditText? = null
    private var rewardCost: EditText? = null

    private fun styleInput(view: EditText) = view.apply {
        setSingleLine()
        textSize = 15f
        setTextColor(Color.WHITE)
        setHintTextColor(MUTED)
        background = rounded(SURFACE2, 10)
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    private fun createReward() {
        val title = rewardTitle?.text?.toString()?.trim().orEmpty()
        val cost = rewardCost?.text?.toString()?.toIntOrNull() ?: 0
        if (title.isEmpty() || cost < 1) return toast("Name und Kosten (mindestens 1) eintragen")
        if (settings.channel.isEmpty()) return toast("Zuerst den Kanal eintragen und anmelden")
        toast("Wird bei Twitch angelegt …")
        thread {
            val result = TwitchRewards.create(Engine.auth, settings.clientId, settings.channel, title, cost)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (result.id == null) return@runOnUiThread toast(result.error)
                val local = System.currentTimeMillis().toString(36)
                settings.rewards = settings.rewards + Settings.Reward(local, result.id, title, cost)
                Engine.applySettings()
                toast("Belohnung angelegt. Jetzt einen Ton wählen.")
                build()
            }
        }
    }

    private fun rewardRow(reward: Settings.Reward) {
        val file = EventSounds.rewardFile(this, reward.local)
        add(label("${reward.title}  ·  ${reward.cost} Punkte" + if (file.exists()) "  ✓" else "  (noch ohne Ton)", 14f, Color.WHITE), 14)
        add(LinearLayout(this).apply {
            addView(button(if (file.exists()) "Ton ändern" else "Ton wählen") {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
                pickingReward = reward.local
                startActivityForResult(intent, PICK_REWARD)
            }, LinearLayout.LayoutParams(0, -2, 2f))
            if (file.exists()) addView(button("Test") { Engine.playRewardSound(reward.local) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(button("Löschen") { deleteReward(reward) }, LinearLayout.LayoutParams(0, -2, 1.2f).apply { marginStart = dp(8) })
        }, 6)
    }

    private fun deleteReward(reward: Settings.Reward) {
        AlertDialog.Builder(this)
            .setTitle("Belohnung löschen?")
            .setMessage("\"${reward.title}\" wird auch bei Twitch gelöscht.")
            .setPositiveButton("Löschen") { _, _ ->
                thread {
                    val problem = TwitchRewards.delete(Engine.auth, settings.clientId, settings.channel, reward.id)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (problem.isNotEmpty()) return@runOnUiThread toast(problem)
                        EventSounds.rewardFile(this, reward.local).delete()
                        settings.rewards = settings.rewards.filter { it.local != reward.local }
                        Engine.applySettings()
                        build()
                    }
                }
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private fun soundRow(index: Int, kind: String, title: String) {
        val file = EventSounds.file(this, kind)
        add(label(title + if (file.exists()) "  ✓" else "", 14f, Color.WHITE), 14)
        add(LinearLayout(this).apply {
            addView(button(if (file.exists()) "Ändern" else "Datei wählen") {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
                startActivityForResult(intent, PICK_SOUND + index)
            }, LinearLayout.LayoutParams(0, -2, 2f))
            if (file.exists()) {
                addView(button("Test") { Engine.playTestSound(kind) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
                addView(button("Entfernen") {
                    file.delete()
                    Engine.applySettings()
                    build()
                }, LinearLayout.LayoutParams(0, -2, 1.3f).apply { marginStart = dp(8) })
            }
        }, 6)
    }

    /** Kleines Infopanel: welche Variable wie geschrieben wird. */
    private fun variableLegend() {
        val login = settings.prefs.getString("chatLogin", null)
        val hint = when {
            login == null -> "Zuschauer, Follower und Abos brauchen die Anmeldung oben bei Twitch, sonst steht dort –."
            Engine.statsProblem.isNotEmpty() -> Engine.statsProblem
            else -> "Angemeldet als $login. Zuschauer, Follower und Abos werden jede Minute abgefragt."
        }
        val lines = Variables.LEGEND.joinToString("\n") { (name, meaning) -> "$name  =  $meaning" }
        add(label("Variablen\n$lines\n\nBeispiel: {follower} Follower · {bitrate} kbps\n$hint", 12f, Color.LTGRAY).apply {
            background = rounded(SURFACE2, 10)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextIsSelectable(true)
        })
    }

    private fun check(key: String, title: String, default: Boolean = false) {
        add(Switch(this).apply {
            text = title
            textSize = 15f
            setPadding(0, dp(6), 0, dp(6))
            setTextColor(Color.WHITE)
            isChecked = settings.prefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, value -> settings.prefs.edit().putBoolean(key, value).apply() }
        })
    }

    private fun position(key: String, default: Int) {
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, OverlayRenderer.POSITIONS)
            .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spinner.background = rounded(SURFACE2, 10)
        spinner.setPadding(dp(8), dp(6), dp(8), dp(6))
        spinner.setSelection(settings.prefs.getInt(key, default))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, index: Int, id: Long) {
                settings.prefs.edit().putInt(key, index).apply()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        add(label("Position", 12f, MUTED), 10)
        add(spinner, 4)
    }

    /** Sucht 10 Sekunden nach DJI-Geräten (Hersteller-Kennung 0x08AA). */
    @SuppressLint("MissingPermission")
    private fun scan() {
        try {
            val scanner = getSystemService(BluetoothManager::class.java).adapter?.bluetoothLeScanner
                ?: return toast("Bitte Bluetooth einschalten")
            val found = LinkedHashMap<String, String>()
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (result.scanRecord?.getManufacturerSpecificData(0x08AA) == null) return
                    val address = result.device.address
                    found[address] = "${result.device.name ?: "DJI"}  ($address)"
                }
            }
            val options = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, options, callback)
            toast("Suche läuft 10 Sekunden …")
            handler.postDelayed({
                runCatching { scanner.stopScan(callback) }
                if (isFinishing || isDestroyed) return@postDelayed
                if (found.isEmpty()) {
                    toast("Nichts gefunden. Kamera an? Mimo und dji-remote geschlossen? Standort an?")
                } else {
                    val addresses = found.keys.toList()
                    AlertDialog.Builder(this)
                        .setTitle("Kamera wählen")
                        .setItems(found.values.toTypedArray()) { _, index ->
                            settings.prefs.edit().putString("cameraAddress", addresses[index]).apply()
                            build()
                        }
                        .show()
                }
            }, 10_000)
        } catch (e: SecurityException) {
            toast("Bluetooth-/Standort-Berechtigung fehlt")
        }
    }

    private fun login() {
        val clientId = settings.clientId
        val run = ++loginRun
        thread {
            try {
                val code = Engine.auth.requestDeviceCode(clientId)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(this)
                        .setTitle("Code: ${code.userCode}")
                        .setMessage("Seite öffnen, Code eingeben, bestätigen und dann zur App zurückkehren.\n\n${code.url}\n\nÖffnet sich die Twitch-App statt des Browsers, die Adresse im Browser eintippen.")
                        .setNeutralButton("Code kopieren") { _, _ ->
                            getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("Twitch-Code", code.userCode))
                            toast("Code kopiert")
                        }
                        .setPositiveButton("Seite öffnen") { _, _ ->
                            val view = Intent(Intent.ACTION_VIEW, Uri.parse(code.url))
                            // Zuerst im Browser versuchen, damit nicht die Twitch-App die Adresse abfängt
                            runCatching { startActivity(Intent(view).setPackage("com.android.chrome")) }
                                .recoverCatching { startActivity(view) }
                                .onFailure { toast(code.url) }
                        }
                        .show()
                }
                val end = System.currentTimeMillis() + code.expiresIn * 1000L
                while (run == loginRun && System.currentTimeMillis() < end) {
                    Thread.sleep(code.interval * 1000L)
                    // Im Browser kann das Netz kurz haken: dann einfach weiter versuchen
                    val done = try {
                        Engine.auth.pollToken(clientId, code)
                    } catch (e: java.io.IOException) {
                        false
                    }
                    if (done) {
                        runOnUiThread {
                            Engine.restartChat()
                            if (!isDestroyed) {
                                toast("Angemeldet")
                                build()
                            }
                        }
                        return@thread
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { toast("Anmeldung fehlgeschlagen: ${e.message}") }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == PICK_REWARD) {
            val local = pickingReward ?: return
            try {
                val target = EventSounds.rewardFile(this, local)
                target.parentFile?.mkdirs()
                contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
                if (target.length() > 5_000_000) {
                    target.delete()
                    toast("Datei zu groß (höchstens 5 MB)")
                } else {
                    Engine.applySettings()
                    Engine.playRewardSound(local)
                }
                build()
            } catch (e: Exception) {
                toast("Datei nicht lesbar: ${e.message}")
            }
            return
        }
        val soundIndex = requestCode - PICK_SOUND
        if (soundIndex in EventSounds.KINDS.indices) {
            try {
                val target = EventSounds.file(this, EventSounds.KINDS[soundIndex].first)
                target.parentFile?.mkdirs()
                contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
                if (target.length() > 5_000_000) {
                    target.delete()
                    toast("Datei zu groß (höchstens 5 MB)")
                } else {
                    Engine.applySettings()
                    Engine.playTestSound(EventSounds.KINDS[soundIndex].first)
                }
                build()
            } catch (e: Exception) {
                toast("Datei nicht lesbar: ${e.message}")
            }
            return
        }
        if (requestCode != PICK_IMAGE) return
        try {
            val image = contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
            if (image == null) return toast("Bild nicht lesbar (PNG oder JPG)")
            contentResolver.openInputStream(uri)!!.use { input ->
                settings.logoFile.outputStream().use { input.copyTo(it) }
            }
            settings.prefs.edit().putBoolean("logoEnabled", true).apply()
            build()
        } catch (e: Exception) {
            toast("Bild nicht lesbar: ${e.message}")
        }
    }

    override fun onDestroy() {
        loginRun++
        super.onDestroy()
    }

    // ---------- Sprachausgabe (TTS) ----------

    private fun voiceSummary(): String {
        val engine = settings.ttsEngine
        val voice = settings.ttsVoice
        return "Stimme: " + (if (engine.isEmpty()) "Standard des Handys" else engine) + if (voice.isNotEmpty()) " · $voice" else ""
    }

    /** Schritt 1: Welche Sprachausgabe (z. B. Samsung oder Google)? */
    private fun chooseEngine() {
        var probe: TextToSpeech? = null
        probe = TextToSpeech(this) { status ->
            val engines = if (status == TextToSpeech.SUCCESS) probe?.engines.orEmpty() else emptyList()
            runCatching { probe?.shutdown() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (engines.isEmpty()) return@runOnUiThread toast("Keine Sprachausgabe gefunden")
                val names = listOf("Standard des Handys") + engines.map { it.label }
                val packages = listOf("") + engines.map { it.name }
                AlertDialog.Builder(this)
                    .setTitle("Sprachausgabe")
                    .setItems(names.toTypedArray()) { _, which -> chooseVoice(packages[which], names[which]) }
                    .setNegativeButton("Abbrechen", null)
                    .show()
            }
        }
    }

    /** Schritt 2: Welche Stimme dieser Sprachausgabe? Beim Antippen gibt es eine Hörprobe. */
    private fun chooseVoice(engine: String, engineName: String) {
        var sample: TextToSpeech? = null
        sample = TextToSpeech(this, { status ->
            val voices: List<Voice> = if (status == TextToSpeech.SUCCESS) {
                runCatching { sample?.voices.orEmpty().filter { it.locale.language == "de" }.sortedBy { it.name } }.getOrDefault(emptyList())
            } else emptyList()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (status != TextToSpeech.SUCCESS) {
                    runCatching { sample?.shutdown() }
                    return@runOnUiThread toast("Diese Sprachausgabe lässt sich nicht starten")
                }
                val labels = listOf("Standardstimme von $engineName") + voices.map {
                    it.name + if (it.isNetworkConnectionRequired) " (online)" else ""
                }
                val dialog = AlertDialog.Builder(this)
                    .setTitle("Stimme")
                    .setItems(labels.toTypedArray(), null)
                    .setNegativeButton("Abbrechen") { _, _ -> runCatching { sample?.shutdown() } }
                    .setOnCancelListener { runCatching { sample?.shutdown() } }
                    .create()
                dialog.setOnDismissListener {
                    runCatching { sample?.shutdown() }
                    build()
                }
                dialog.show()
                dialog.listView.setOnItemClickListener { _, _, which, _ ->
                    val voice = voices.getOrNull(which - 1)
                    runCatching {
                        sample?.setLanguage(java.util.Locale.GERMANY)
                        if (voice != null) sample?.voice = voice
                        sample?.speak("Hallo, so klingt diese Stimme.", TextToSpeech.QUEUE_FLUSH, null, "probe")
                    }
                    // Merken, aber das Fenster offen lassen: man kann weitere Stimmen anhören
                    settings.prefs.edit().putString("ttsEngine", engine).putString("ttsVoice", voice?.name ?: "").apply()
                    Engine.reloadSpeaker()
                    toast("Gewählt: ${voice?.name ?: "Standardstimme"}")
                }
            }
        }, engine.ifEmpty { null })
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val PICK_IMAGE = 2
        const val PICK_SOUND = 10
        const val PICK_REWARD = 20
    }
}
