package de.daniel.sensorapp

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import android.speech.tts.TextToSpeech
import java.util.Locale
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
        permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.RECORD_AUDIO))
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { AssistantScreen(vm) } } }
    }
    override fun onResume() { super.onResume(); vm.start() }
    override fun onPause() { vm.stop(); super.onPause() }
}

@Composable
fun AssistantScreen(vm: AssistantViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s = ui.sensors
    val brightness = (s.lightLux / 500f).coerceIn(0.08f, 1f)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var speechReady by remember { mutableStateOf(false) }
    val speech = remember { TextToSpeech(context) { speechReady = it == TextToSpeech.SUCCESS } }
    DisposableEffect(speech) { onDispose { speech.stop(); speech.shutdown() } }
    LaunchedEffect(speechReady, ui.activationCode) {
        if (speechReady && ui.activationCode.length == 6) {
            speech.language = Locale.GERMANY
            speech.speak(ui.activationCode.toCharArray().joinToString(" "), TextToSpeech.QUEUE_FLUSH, null, "xiaozhi-activation")
        }
    }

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

    Column(
        Modifier.fillMaxSize().background(Color(brightness, brightness * 0.95f, brightness))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Face(
            emotion = ui.face.emotion, intensity = ui.face.intensity, talking = ui.talking,
            lookX = s.tiltX / 45f, lookY = s.tiltY / 45f,
            modifier = Modifier.fillMaxWidth().height(260.dp)
        )
        Text(ui.face.text, fontSize = 20.sp, modifier = Modifier.padding(8.dp))
        if (ui.heard.isNotEmpty()) Text("Gehört: " + ui.heard, fontSize = 14.sp)
        Button(onClick = { vm.listen() }) {
            Text(if (ui.listening) "Zuhören beenden" else "Mit XIAOZHI sprechen")
        }
        if (ui.xiaozhiConnected) Text("XIAOZHI ist verbunden.", fontSize = 12.sp)
        TextButton(onClick = { settingsOpen = true }, modifier = Modifier.padding(top = 12.dp)) {
            Text("⚙ Einstellungen")
        }
    }

    if (settingsOpen) AlertDialog(
        onDismissRequest = { settingsOpen = false },
        title = { Text("Einstellungen") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("XIAOZHI-Verbindung", style = MaterialTheme.typography.titleSmall)
                Button(onClick = { vm.connectOfficialXiaozhi() }, enabled = !ui.xiaozhiBusy) {
                    Text(if (ui.xiaozhiBusy) "XIAOZHI wird eingerichtet …" else "XIAOZHI-Gerät verbinden")
                }
                Text("Status: " + ui.xiaozhiStatus, fontSize = 12.sp)
                if (ui.xiaozhiDiagnostic.isNotBlank()) {
                    Text("Letzte Diagnose:", style = MaterialTheme.typography.titleSmall)
                    Text(ui.xiaozhiDiagnostic, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                if (ui.activationCode.isNotBlank()) {
                    Text("Gerätecode", fontSize = 13.sp)
                    Text(ui.activationCode, fontSize = 30.sp)
                    Text(ui.activationMessage, fontSize = 12.sp)
                    Button(onClick = { vm.checkOfficialActivation() }) { Text("Aktivierung erneut prüfen") }
                }
                Text("Persönlichkeit", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("frech" to "Frech", "lieb" to "Lieb", "chaotisch" to "Chaotisch").forEach { (id, label) ->
                        TextButton(onClick = { vm.setPersona(id) }) {
                            Text(if (ui.persona == id) "✓ " + label else label)
                        }
                    }
                }
                Text("Sensorwerte", style = MaterialTheme.typography.titleSmall)
                Text("Neigung %.0f° / %.0f° · Schütteln %.2f · Licht %.0f lx · Lautstärke %.2f"
                    .format(s.tiltX, s.tiltY, s.shakeLevel, s.lightLux.coerceAtLeast(0f), s.noiseLevel), fontSize = 11.sp)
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
