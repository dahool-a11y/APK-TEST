package de.daniel.sensorapp

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import android.view.MotionEvent
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.daniel.sensorapp.face.Face
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AssistantViewModel by viewModels()
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.RECORD_AUDIO, Manifest.permission.ACTIVITY_RECOGNITION))
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { AssistantScreen(vm) } } }
    }
    override fun onResume() { super.onResume(); vm.start() }
    override fun onPause() { vm.stop(); super.onPause() }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun AssistantScreen(vm: AssistantViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s = ui.sensors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = androidx.compose.ui.platform.LocalView.current
    val activity = context as? android.app.Activity
    val leveling = ui.level != null
    LaunchedEffect(leveling) {
        activity?.requestedOrientation =
            if (leveling) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        view.keepScreenOn = leveling
    }
    SideEffect { vm.flipped = view.display?.rotation == android.view.Surface.ROTATION_270 }

    var settingsOpen by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateMessage by remember { mutableStateOf("Suche nach Updates …") }
    var updateBusy by remember { mutableStateOf(false) }
    var downloadedApk by remember { mutableStateOf<java.io.File?>(null) }

    LaunchedEffect(Unit) {
        try {
            val latest = AppUpdater.fetchLatest()
            if (latest.versionCode > AppUpdater.installedVersionCode(context)) {
                updateInfo = latest
                updateMessage = "Update verfügbar (Build " + latest.versionCode + ")."
            } else updateMessage = "Die App ist auf dem neuesten Stand."
        } catch (_: Exception) { updateMessage = "Update-Prüfung derzeit nicht möglich." }
    }

    fun checkUpdates() {
        if (updateBusy) return
        scope.launch {
            updateBusy = true
            updateMessage = "Suche nach Updates …"
            try {
                val latest = AppUpdater.fetchLatest()
                if (latest.versionCode > AppUpdater.installedVersionCode(context)) {
                    updateInfo = latest
                    downloadedApk = null
                    updateMessage = "Update verfügbar (Build " + latest.versionCode + ")."
                } else {
                    updateInfo = null
                    updateMessage = "Die App ist auf dem neuesten Stand."
                }
            } catch (e: Exception) {
                updateMessage = "Update-Prüfung fehlgeschlagen: " + (e.message ?: "Verbindung nicht möglich")
            }
            updateBusy = false
        }
    }

    fun installDownloaded() {
        val apk = downloadedApk ?: return
        try {
            val started = AppUpdater.install(context, apk)
            updateMessage = if (started) "Android hat den Installer geöffnet. Bitte die Aktualisierung bestätigen."
                else "Bitte erlaube die Installation aus dieser Quelle. Kehre zurück und tippe erneut auf „Installation starten“."
        } catch (e: Exception) {
            updateMessage = "Installer konnte nicht gestartet werden: " + (e.message ?: "Unbekannter Fehler")
        }
    }

    fun downloadUpdate() {
        val info = updateInfo ?: return
        if (updateBusy) return
        scope.launch {
            updateBusy = true
            updateMessage = "Lade Update von GitHub herunter …"
            try {
                downloadedApk = AppUpdater.download(context, info.downloadUrl)
                updateMessage = "Download abgeschlossen. Bereite Installation vor …"
                installDownloaded()
            } catch (e: Exception) {
                updateMessage = "Download fehlgeschlagen: " + (e.message ?: "Unbekannter Fehler")
            }
            updateBusy = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
    if (leveling) LevelScreen(ui) else Column(
        Modifier.fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Face(
            emotion = ui.face.emotion, intensity = ui.face.intensity, talking = ui.talking,
            lookX = s.tiltX / 45f, lookY = s.tiltY / 45f, mouthLevel = ui.mouthLevel,
            modifier = Modifier.fillMaxWidth().weight(1f).pointerInteropFilter { ev ->
                vm.onTouch(
                    ev.x, ev.y,
                    down = ev.action != MotionEvent.ACTION_UP && ev.action != MotionEvent.ACTION_CANCEL,
                    moving = ev.action != MotionEvent.ACTION_DOWN
                )
                true
            }
        )
        Text(ui.face.text, fontSize = 20.sp, color = Color.White, modifier = Modifier.padding(8.dp))
        if (ui.heard.isNotEmpty()) Text("Gehört: " + ui.heard, fontSize = 14.sp, color = Color.Gray)
    }
    // Nur ein kleines, blasses Zahnrad in der Ecke
    Text(
        "⚙", color = Color(0xFF444444), fontSize = 16.sp,
        modifier = Modifier.align(Alignment.TopEnd).clickable { settingsOpen = true }.padding(14.dp)
    )
    }

    if (settingsOpen) AlertDialog(
        onDismissRequest = { settingsOpen = false },
        title = { Text("Einstellungen") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(onClick = {
                    settingsOpen = false
                    if (leveling) vm.stopLevel() else vm.startLevel()
                }) { Text(if (leveling) "Wasserwaage beenden" else "Wasserwaage starten") }
                if (leveling) TextButton(onClick = { settingsOpen = false; vm.calibrate() }) { Text("Jetzt nullen") }
                Text("Sprachbefehle: „Wasserwaage“, „Kalibrieren“, „Fertig“", fontSize = 12.sp)
                Button(onClick = { settingsOpen = false; vm.listen() }) { Text("Unterbrechen und zuhören") }
                Text("Stimme", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { vm.setSamsungVoice(false) }) {
                        Text(if (!ui.samsungVoice) "✓ System" else "System")
                    }
                    if (vm.hasSamsungVoice()) TextButton(onClick = { vm.setSamsungVoice(true) }) {
                        Text(if (ui.samsungVoice) "✓ Samsung" else "Samsung")
                    }
                }
                TextButton(onClick = { vm.testVoice() }) { Text("Hörprobe") }
                Text("Sprachmodell", style = MaterialTheme.typography.titleSmall)
                var key by remember { mutableStateOf(vm.apiKey()) }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it; vm.saveApiKey(it) },
                    label = { Text("Schlüssel: Groq oder OpenRouter") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                Text("Persönlichkeit", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("frech" to "Frech", "lieb" to "Lieb", "chaotisch" to "Chaotisch", "rated_r" to "Rated R").forEach { (id, label) ->
                        TextButton(onClick = { vm.setPersona(id) }) {
                            Text(if (ui.persona == id) "✓ " + label else label)
                        }
                    }
                }
                Text("Sensorwerte", style = MaterialTheme.typography.titleSmall)
                Text("Neigung %.0f° / %.0f° · Schütteln %.2f · Licht %.0f lx · Lautstärke %.2f"
                    .format(s.tiltX, s.tiltY, s.shakeLevel, s.lightLux.coerceAtLeast(0f), s.noiseLevel), fontSize = 11.sp)
                Text("Akku ${s.battery} % · ${s.phoneTemp} °C · ${s.speedKmh.toInt()} km/h · Schritte ${s.steps} · Wetter ${s.outsideTemp ?: "?"} °C",
                    fontSize = 11.sp)
                Text("App-Update", style = MaterialTheme.typography.titleSmall)
                Text("Installierte Version: " + AppUpdater.installedVersionName(context), fontSize = 12.sp)
                Text(updateMessage, fontSize = 12.sp)
                if (updateInfo != null) {
                    Button(onClick = { downloadUpdate() }, enabled = !updateBusy) {
                        Text(if (updateBusy) "Bitte warten …" else "Update herunterladen und installieren")
                    }
                } else Button(onClick = { checkUpdates() }, enabled = !updateBusy) {
                    Text(if (updateBusy) "Prüfe …" else "Auf Updates prüfen")
                }
                if (downloadedApk != null) Button(onClick = { installDownloaded() }) { Text("Installation starten") }
            }
        },
        confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("Schließen") } }
    )
}
