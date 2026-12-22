package de.daniel.sensorapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.daniel.sensorapp.face.Face

private val Blue = Color(0xFF29C5F6)
private val Green = Color(0xFF39E07A)

/** Querformat: oben das Gesicht, darunter Libelle, Gradzahl und der aktuelle Spruch. */
@Composable
fun LevelScreen(ui: UiState, onExit: () -> Unit) {
    val r = ui.level ?: return
    val color = if (r.off <= 0.6f) Green else Blue

    Column(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onLongPress = { onExit() }) }
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Face(
            emotion = ui.face.emotion, intensity = ui.face.intensity, talking = ui.talking,
            lookX = r.x / 15f, lookY = -r.y / 15f,
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
        Canvas(Modifier.fillMaxWidth(0.8f).height(if (r.flat) 140.dp else 60.dp)) {
            val line = Stroke(width = 4f)
            val bubble = size.height * if (r.flat) 0.12f else 0.4f
            val center = Offset(size.width / 2, size.height / 2)
            if (r.flat) {
                val radius = size.height / 2
                drawCircle(color, radius, center, style = line)
                drawCircle(color, bubble * 1.25f, center, style = line)
                val reach = radius - bubble
                var dx = r.x / 10f * reach
                var dy = -r.y / 10f * reach
                val length = kotlin.math.sqrt(dx * dx + dy * dy)
                if (length > reach) { dx *= reach / length; dy *= reach / length }
                drawCircle(color, bubble, Offset(center.x + dx, center.y + dy))
            } else {
                drawRoundRect(color, Offset.Zero, size, CornerRadius(size.height / 2), style = line)
                listOf(-1f, 1f).forEach {
                    val x = center.x + it * bubble * 1.2f
                    drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 4f)
                }
                val reach = size.width / 2 - bubble * 1.2f
                drawCircle(color, bubble, Offset(center.x + (r.x / 10f).coerceIn(-1f, 1f) * reach, center.y))
            }
        }
        Text("%.1f°".format(r.off), color = color, fontSize = 34.sp)
        Text(ui.face.text, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
        Text("„Fertig“ sagen oder lange drücken", color = Color(0xFF555555), fontSize = 11.sp)
    }
}
