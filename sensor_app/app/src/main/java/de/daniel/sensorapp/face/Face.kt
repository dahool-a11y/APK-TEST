package de.daniel.sensorapp.face

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

private val Blue = Color(0xFF29C5F6)

/** Flaches Gesicht wie auf einem kleinen OLED-Display: blaue Augen und Mund auf Schwarz. */
@Composable
fun Face(
    emotion: String,
    intensity: Float,
    talking: Boolean,
    lookX: Float,
    lookY: Float,
    modifier: Modifier = Modifier
) {
    val loop = rememberInfiniteTransition(label = "face")
    val blink by loop.animateFloat(
        initialValue = 1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(keyframes {
            durationMillis = 4200
            1f at 0; 1f at 3950; 0.06f at 4060; 1f at 4170
        }), label = "blink"
    )
    val beat by loop.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(150, easing = LinearEasing), RepeatMode.Reverse),
        label = "beat"
    )
    // Weiche Übergänge zwischen den Stimmungen
    val wide by animateFloatAsState(
        when (emotion) { "surprised", "love" -> 1.12f; "scared" -> 0.8f; else -> 1f }, label = "wide"
    )
    val tall by animateFloatAsState(
        when (emotion) { "surprised" -> 1.3f; "scared" -> 0.85f; "annoyed" -> 0.5f; "angry" -> 0.8f; "sad" -> 0.85f; else -> 1f },
        label = "tall"
    )
    val slant by animateFloatAsState(
        when (emotion) { "angry" -> 1f; "sad", "scared" -> -0.8f; else -> 0f }, label = "slant"
    )
    val smile by animateFloatAsState(
        when (emotion) { "happy", "love" -> 1f; else -> 0f }, label = "smile"
    )
    val px by animateFloatAsState(lookX.coerceIn(-1f, 1f), label = "lookX")
    val py by animateFloatAsState(lookY.coerceIn(-1f, 1f), label = "lookY")

    Canvas(modifier.fillMaxSize()) {
        val unit = minOf(size.width, size.height * 1.2f)
        val shiver = if (emotion == "scared") (beat - 0.5f) * unit * 0.04f else 0f
        val cx = size.width / 2 + px * unit * 0.07f + shiver
        val cy = size.height * 0.4f + py * unit * 0.05f
        val w = unit * 0.3f * wide
        val h = unit * 0.34f * tall * blink * intensity.coerceIn(0.85f, 1.1f)
        val gap = unit * 0.2f

        listOf(-1f, 1f).forEach { side ->
            val ex = cx + side * gap
            val left = ex - w / 2
            val top = cy - h / 2
            val round = minOf(w, h) * 0.3f
            drawRoundRect(Blue, Offset(left, top), Size(w, h), CornerRadius(round, round))

            // Lider in Hintergrundfarbe formen den Ausdruck
            if (slant != 0f) {
                val inner = if (side < 0) left + w else left
                val outer = if (side < 0) left else left + w
                val corner = if (slant > 0) inner else outer
                val other = if (slant > 0) outer else inner
                val lid = Path().apply {
                    moveTo(other, top - 2f)
                    lineTo(corner, top - 2f)
                    lineTo(corner, top + h * 0.5f * kotlin.math.abs(slant))
                    close()
                }
                drawPath(lid, Color.Black)
            }
            if (smile > 0.01f) {
                drawOval(
                    Color.Black,
                    Offset(left - w * 0.15f, top + h * (1f - 0.45f * smile)),
                    Size(w * 1.3f, h)
                )
            }
        }

        // Mund
        val mx = size.width / 2 + shiver
        val my = cy + unit * 0.34f
        val mw = unit * 0.14f
        if (talking || emotion == "surprised") {
            val mh = if (talking) unit * (0.025f + 0.08f * beat) else unit * 0.11f
            val width = if (talking) mw * 1.4f else mw * 0.9f
            drawRoundRect(Blue, Offset(mx - width / 2, my - mh / 2), Size(width, mh), CornerRadius(mh / 2, mh / 2))
        } else {
            val bend = when (emotion) {
                "happy", "love" -> 0.09f; "sad", "scared" -> -0.07f; "angry" -> -0.09f; "annoyed" -> -0.025f; else -> 0.03f
            } * unit
            val mouth = Path().apply {
                moveTo(mx - mw, my)
                quadraticBezierTo(mx, my + bend * 2, mx + mw, my)
            }
            drawPath(mouth, Blue, style = Stroke(width = unit * 0.028f, cap = StrokeCap.Round))
        }
    }
}
