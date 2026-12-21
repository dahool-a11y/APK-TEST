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
 * Gesicht: nur Darstellung. Bekommt Emotion und Mundanimation, berechnet aber nichts davon selbst.
 * Blinzelt zufällig und lebt im Leerlauf.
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
            durationMillis = 4000
            1f at 0; 1f at 3600; 0.1f at 3700; 1f at 3800
        }), label = "blinkValue"
    )
    val mouth by rememberInfiniteTransition(label = "mouth").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(180, easing = LinearEasing), RepeatMode.Reverse),
        label = "mouthValue"
    )

    Canvas(modifier.fillMaxSize()) {
        val cx = size.width / 2
        val cy = size.height / 2
        val eyeDx = size.width * 0.18f
        val eyeY = cy - size.height * 0.08f
        val eyeR = size.width * 0.07f * intensity.coerceIn(0.6f, 1.2f)

        val (eyeColor, mouthColor) = when (emotion) {
            "happy" -> Color(0xFF2E7D32) to Color(0xFF2E7D32)
            "surprised" -> Color(0xFF1565C0) to Color(0xFF1565C0)
            "annoyed" -> Color(0xFFC62828) to Color(0xFFC62828)
            "sad" -> Color(0xFF455A64) to Color(0xFF455A64)
            else -> Color(0xFF212121) to Color(0xFF212121)
        }

        // Augen (blinzeln durch Höhe)
        val eyeH = eyeR * blink
        drawOval(eyeColor, Offset(cx - eyeDx - eyeR, eyeY - eyeH), Size(eyeR * 2, eyeH * 2))
        drawOval(eyeColor, Offset(cx + eyeDx - eyeR, eyeY - eyeH), Size(eyeR * 2, eyeH * 2))

        // Pupillen folgen dem Blick (Neigung)
        val px = lookX.coerceIn(-1f, 1f) * eyeR * 0.3f
        val py = lookY.coerceIn(-1f, 1f) * eyeR * 0.3f
        drawCircle(Color.White, eyeR * 0.25f, Offset(cx - eyeDx + px, eyeY + py))
        drawCircle(Color.White, eyeR * 0.25f, Offset(cx + eyeDx + px, eyeY + py))

        // Mund: Lächeln, Stirnrunzeln oder offen beim Sprechen
        val mouthY = cy + size.height * 0.15f
        val mouthW = size.width * 0.22f
        val curve = when (emotion) {
            "happy" -> 40f
            "sad" -> -35f
            "annoyed" -> -15f
            else -> 0f
        } * intensity
        val openAmount = if (talking) (6f + 22f * mouth) else 0f
        val openH = if (emotion == "surprised") 40f else openAmount

        val path = Path().apply {
            moveTo(cx - mouthW, mouthY)
            quadraticBezierTo(cx, mouthY + curve * 2 + openH, cx + mouthW, mouthY)
        }
        drawPath(path, mouthColor, style = Stroke(width = 10f))
        if (openH > 0f) {
            drawOval(mouthColor.copy(alpha = 0.3f), Offset(cx - mouthW * 0.5f, mouthY), Size(mouthW, openH))
        }
    }
}
