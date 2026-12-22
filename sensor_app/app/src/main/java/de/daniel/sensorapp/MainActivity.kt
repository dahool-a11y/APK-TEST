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
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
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

class MainActivity : ComponentActivity() {
    private val vm: AssistantViewModel by viewModels()

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // The user can retry microphone access with the main button after granting permission.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissions.launch(arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        ))
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { AssistantScreen(vm) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.start()
    }

    override fun onPause() {
        vm.stop()
        super.onPause()
    }
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun AssistantScreen(vm: AssistantViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s = ui.sensors
    val brightness = (s.lightLux / 500f).coerceIn(0.08f, 1f)
    val bg = Color(brightness, brightness * 0.95f, brightness)
    val context = LocalContext.current
    var speechReady by remember { mutableStateOf(false) }
    val speech = remember { TextToSpeech(context) { status -> speechReady = status == TextToSpeech.SUCCESS } }
    DisposableEffect(speech) { onDispose { speech.stop(); speech.shutdown() } }
    LaunchedEffect(speechReady, ui.activationCode) {
        if (speechReady && ui.activationCode.length == 6) {
            speech.language = Locale.GERMANY
            val spokenCode = ui.activationCode.toCharArray().joinToString(" ")
            speech.speak("Dein XIAOZHI Aktivierungscode lautet: $spokenCode", TextToSpeech.QUEUE_FLUSH, null, "xiaozhi-activation")
        }
    }


    Column(
        Modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Face(
            emotion = ui.face.emotion,
            intensity = ui.face.intensity,
            talking = ui.talking,
            lookX = s.tiltX / 45f,
            lookY = s.tiltY / 45f,
            modifier = Modifier.fillMaxWidth().height(220.dp)
        )
        Text(text = ui.face.text, fontSize = 20.sp, modifier = Modifier.padding(8.dp))
        if (ui.heard.isNotEmpty()) Text("Gehört: ${ui.heard}", fontSize = 14.sp)

        Button(onClick = { vm.listen() }) {
            Text(if (ui.listening) "Zuhören beenden" else "Mit XIAOZHI sprechen")
        }

        Text("XIAOZHI: ${ui.xiaozhiStatus}", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        Button(onClick = { vm.connectOfficialXiaozhi() }, enabled = !ui.xiaozhiBusy) {
            Text(if (ui.xiaozhiBusy) "XIAOZHI wird eingerichtet …" else "XIAOZHI-Gerät verbinden")
        }
        if (ui.activationCode.isNotBlank()) {
            Text("Dein Gerätecode", fontSize = 14.sp)
            Text(ui.activationCode, fontSize = 34.sp)
            Text(ui.activationMessage, fontSize = 13.sp)
            Text("Die App wartet automatisch auf die Verknüpfung.", fontSize = 12.sp)
            TextButton(onClick = { vm.checkOfficialActivation() }) { Text("Erneut prüfen") }
        }
        if (ui.xiaozhiConnected) Text("Gerät ist mit XIAOZHI verbunden.", fontSize = 13.sp)

        Text("Mein Charakter", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("frech" to "Frech", "lieb" to "Lieb", "chaotisch" to "Chaotisch").forEach { (id, label) ->
                TextButton(onClick = { vm.setPersona(id) }) {
                    Text(if (ui.persona == id) "✓ $label" else label)
                }
            }
        }

        Text(
            "Neigung %.0f° / %.0f° · Schütteln %.2f · Licht %.0f lx · Lautstärke %.2f"
                .format(s.tiltX, s.tiltY, s.shakeLevel, s.lightLux.coerceAtLeast(0f), s.noiseLevel),
            fontSize = 11.sp
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("XIAOZHI-Serververbindung") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Trage die WebSocket-Adresse und falls nötig das Token deines XIAOZHI-kompatiblen Servers ein.")
                    OutlinedTextField(
                        value = server,
                        onValueChange = { server = it },
                        label = { Text("WebSocket-URL (wss://…)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text("Token (falls erforderlich)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.connectXiaozhi(server, token)
                    showSettings = false
                }) { Text("Speichern und verbinden") }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) { Text("Abbrechen") }
            }
        )
    }
}
