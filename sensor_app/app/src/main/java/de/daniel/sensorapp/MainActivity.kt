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
    ) { /* Ohne Berechtigung laufen die übrigen Funktionen weiter */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.RECORD_AUDIO))
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { AssistantScreen(vm) }
            }
        }
    }

    override fun onResume() { super.onResume(); vm.start() }
    override fun onPause() { super.onPause(); vm.stop() }
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun AssistantScreen(vm: AssistantViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s = ui.sensors

    // Hintergrund folgt dem Licht, Gesicht folgt der Neigung, Gesicht wird rot bei Näherung
    val brightness = (s.lightLux / 500f).coerceIn(0.08f, 1f)
    val bg = Color(brightness, brightness * 0.95f, brightness)

    Column(
        Modifier
            .fillMaxSize()
            .background(bg)
            .pointerInteropFilter { ev ->
                vm.onTouch(
                    ev.x, ev.y,
                    down = ev.action != MotionEvent.ACTION_UP && ev.action != MotionEvent.ACTION_CANCEL,
                    moving = ev.action != MotionEvent.ACTION_DOWN
                )
                true
            }
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Face(
            emotion = ui.face.emotion,
            intensity = ui.face.intensity,
            talking = ui.talking,
            lookX = s.tiltX / 45f,
            lookY = s.tiltY / 45f,
            modifier = Modifier.weight(1f).fillMaxWidth()
        )

        Text(
            text = ui.face.text,
            fontSize = 20.sp,
            modifier = Modifier.padding(8.dp)
        )

        if (ui.heard.isNotEmpty()) {
            Text("Gehört: ${ui.heard}", fontSize = 14.sp)
        }

        Button(
            onClick = { vm.listen() }
        ) {
            Text(if (ui.listening) "Ich höre zu …" else "Sprich mit mir")
        }

        var showKey by remember { mutableStateOf(false) }
        TextButton(onClick = { showKey = true }) { Text("Schlüssel") }
        if (showKey) {
            var key by remember { mutableStateOf(vm.apiKey()) }
            AlertDialog(
                onDismissRequest = { showKey = false },
                title = { Text("API-Schlüssel") },
                text = {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text("Groq (gsk_…) oder OpenRouter (sk-or-…)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = { vm.saveApiKey(key); showKey = false }) { Text("Speichern") }
                }
            )
        }

        Text(
            "Neigung %.0f° / %.0f° · Schütteln %.2f · Licht %.0f lx · Lautstärke %.2f"
                .format(s.tiltX, s.tiltY, s.shakeLevel, s.lightLux.coerceAtLeast(0f), s.noiseLevel),
            fontSize = 11.sp
        )
    }
}
