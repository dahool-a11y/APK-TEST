package de.daniel.sensorapp.face

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * Gesicht im WALL-E-Stil: zwei große runde Augen mit Pupille, die dem Blick folgen,
 * Blinzeln und Stimmung über Augenform und Brauen. Nur Darstellung, keine Logik.
 */
@Composable
fun Face(
    emotion: String,
    intensity: Float,
    talking: Boolean,
    lookX: Float,
    lookY: Float,
    modifier: Modifier = Modifier
) {
    val blink by rememberInfiniteTransition(label = "blink").animateFloat(
        initialValue = 1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(keyframes {
            durationMillis = 4500
            1f at 0; 1f at 4200; 0.08f at 4320; 1f at 4450
        }), label = "blinkValue"
    )
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bobValue"
    )
    val mouthAnim by rememberInfiniteTransition(label = "mouth").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(160, easing = LinearEasing), RepeatMode.Reverse),
        label = "mouthValue"
    )

    val frame = Color(0xFF2B2B2B)
    val lensColor = when (emotion) {
        "happy" -> Color(0xFFBFE8FF)
        "surprised" -> Color(0xFFFFF3C4)
        "annoyed" -> Color(0xFFFFE0B2)
        "angry" -> Color(0xFFFF8A80)
        "scared" -> Color(0xFFE1D5F5)
        "love" -> Color(0xFFF8BBD0)
        "sad" -> Color(0xFFCFD8DC)
        else -> Color(0xFFE3F2FD)
    }
    val k = intensity.coerceIn(0.5f, 1.3f)

    Canvas(modifier.fillMaxSize()) {
        // Bei Angst zittert das ganze Gesicht
        val cx = size.width / 2 + if (emotion == "scared") (mouthAnim - 0.5f) * 30f * k else 0f
        val cy = size.height / 2 + bob * size.height * 0.01f
        val eyeR = minOf(size.width * 0.24f, size.height * 0.2f) * k
        val eyeDx = eyeR * 1.15f
        val eyeY = cy - size.height * 0.08f
        val squint = when (emotion) { "happy" -> 0.82f; "sad" -> 0.9f; "annoyed" -> 0.78f; "angry" -> 0.68f; "love" -> 0.85f; else -> 1f }
        val eyeH = eyeR * squint * blink

        listOf(-1f, 1f).forEach { side ->
            val ex = cx + side * eyeDx
            // Rahmen (dunkel) und Linse (hell)
            drawOval(frame, Offset(ex - eyeR, eyeY - eyeH - 8f), Size(eyeR * 2, eyeH * 2 + 16f))
            drawOval(lensColor, Offset(ex - eyeR + 10f, eyeY - eyeH + 2f), Size(eyeR * 2 - 20f, eyeH * 2 - 4f))

            // Pupille folgt dem Blick
            val px = lookX.coerceIn(-1f, 1f) * eyeR * 0.35f
            val py = lookY.coerceIn(-1f, 1f) * eyeR * 0.35f
            val pr = eyeR * when (emotion) { "scared" -> 0.2f; "love" -> 0.5f; else -> 0.36f }
            drawCircle(frame, pr, Offset(ex + px, eyeY + py))
            drawCircle(Color.White, pr * 0.28f, Offset(ex + px - pr * 0.35f, eyeY + py - pr * 0.35f))

            // Augenbrauen als schräge Striche bei Ärger und Traurigkeit
            val brow = when (emotion) { "annoyed" -> -0.7f; "angry" -> -1.8f; "sad", "scared" -> 1f; else -> 0f }
            if (brow != 0f) {
                val top = eyeY - eyeR - 24f
                drawLine(frame, Offset(ex - eyeR * 0.7f, top + brow * side * -18f),
                    Offset(ex + eyeR * 0.7f, top - brow * side * -18f), strokeWidth = 12f)
            }
        }

        // Mund: kleine Kurve, öffnet sich beim Sprechen
        val mouthY = cy + eyeR * 1.9f
        val mouthW = eyeR * 0.9f
        val curve = when (emotion) { "happy" -> 28f; "sad" -> -22f; "annoyed" -> -8f; "angry" -> -26f; "scared" -> -14f; "love" -> 34f; else -> 6f } * k
        val open = if (talking) 6f + 20f * mouthAnim else 0f
        val path = Path().apply {
            moveTo(cx - mouthW, mouthY)
            quadraticBezierTo(cx, mouthY + curve * 2 + open, cx + mouthW, mouthY)
        }
        drawPath(path, frame, style = Stroke(width = 10f))
    }
}
