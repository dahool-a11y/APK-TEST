package de.daniel.sensorapp

import android.Manifest
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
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
    var showSettings by remember { mutableStateOf(false) }
    var server by remember { mutableStateOf(vm.xiaozhiUrl()) }
    var token by remember { mutableStateOf(vm.xiaozhiToken()) }

    Column(
        Modifier.fillMaxSize().background(bg).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Face(
            emotion = ui.face.emotion,
            intensity = ui.face.intensity,
            talking = ui.talking,
            lookX = s.tiltX / 45f,
            lookY = s.tiltY / 45f,
            modifier = Modifier.weight(1f).fillMaxWidth().pointerInteropFilter { ev ->
                vm.onTouch(
                    ev.x, ev.y,
                    down = ev.action != MotionEvent.ACTION_UP && ev.action != MotionEvent.ACTION_CANCEL,
                    moving = ev.action != MotionEvent.ACTION_DOWN
                )
                true
            }
        )
        Text(text = ui.face.text, fontSize = 20.sp, modifier = Modifier.padding(8.dp))
        if (ui.heard.isNotEmpty()) Text("Gehört: ${ui.heard}", fontSize = 14.sp)

        Button(onClick = { vm.listen() }) {
            Text(if (ui.listening) "Zuhören beenden" else "Mit XIAOZHI sprechen")
        }

        Text("XIAOZHI: ${ui.xiaozhiStatus}", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        Button(onClick = { vm.connectOfficialXiaozhi() }) {
            Text("Mit offiziellem XIAOZHI verbinden")
        }
        if (ui.activationCode.isNotBlank()) {
            Text("Aktivierungscode: ${ui.activationCode}", fontSize = 24.sp)
            Text(ui.activationMessage, fontSize = 13.sp)
            Text("Öffne xiaozhi.me, melde dich an und füge diesen Code hinzu.", fontSize = 12.sp)
            Button(onClick = { vm.checkOfficialActivation() }) {
                Text("Aktivierung prüfen")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                server = vm.xiaozhiUrl()
                token = vm.xiaozhiToken()
                showSettings = true
            }) { Text("Server einrichten") }
            TextButton(onClick = { vm.connectXiaozhi() }) {
                Text(if (ui.xiaozhiConnected) "Neu verbinden" else "Verbinden")
            }
        }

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
