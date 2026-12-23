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
private val Pupil = Color.Black

/** Ausdrucksstarkes OLED-Gesicht mit schwarzen, beweglichen Pupillen. */
@Composable
fun Face(
    emotion: String,
    intensity: Float,
    talking: Boolean,
    lookX: Float,
    lookY: Float,
    mouthLevel: Float = 0f,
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
    val idle by loop.animateFloat(
        initialValue = 0.0f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "idle"
    )
    val wide by animateFloatAsState(
        when (emotion) { "surprised", "love" -> 1.16f; "scared" -> 0.82f; "angry" -> 0.94f; else -> 1f }, label = "wide"
    )
    val tall by animateFloatAsState(
        when (emotion) { "surprised" -> 1.28f; "scared" -> 0.86f; "annoyed" -> 0.56f; "angry" -> 0.78f; "sad" -> 0.84f; else -> 1f },
        label = "tall"
    )
    val slant by animateFloatAsState(
        when (emotion) { "angry" -> 1f; "annoyed" -> 0.55f; "sad", "scared" -> -0.8f; else -> 0f }, label = "slant"
    )
    val smile by animateFloatAsState(
        when (emotion) { "happy", "love" -> 1f; "annoyed" -> -0.25f; "angry" -> -0.65f; else -> 0f }, label = "smile"
    )
    val pupilScale by animateFloatAsState(
        when (emotion) {
            "love", "happy" -> 0.72f
            "surprised", "scared" -> 1.18f
            "angry", "annoyed" -> 0.78f
            else -> 0.92f
        } * (0.94f + idle * 0.12f), label = "pupilScale"
    )
    val px by animateFloatAsState(lookX.coerceIn(-1f, 1f), label = "lookX")
    val py by animateFloatAsState(lookY.coerceIn(-1f, 1f), label = "lookY")
    val jaw by animateFloatAsState(
        if (talking) mouthLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(65, easing = LinearEasing), label = "jaw"
    )

    Canvas(modifier.fillMaxSize()) {
        val unit = minOf(size.width, size.height * 1.2f)
        val shiver = if (emotion == "scared") (idle - 0.5f) * unit * 0.035f else 0f
        val cx = size.width / 2 + shiver
        val cy = size.height * 0.39f
        val w = unit * 0.31f * wide
        val h = unit * 0.34f * tall * blink * intensity.coerceIn(0.85f, 1.1f)
        val gap = unit * 0.205f

        listOf(-1f, 1f).forEach { side ->
            val ex = cx + side * gap
            val left = ex - w / 2
            val top = cy - h / 2
            val round = minOf(w, h) * 0.32f
            drawRoundRect(Blue, Offset(left, top), Size(w, h), CornerRadius(round, round))

            // Schwarze Pupillen: Blick folgt der Korrekturrichtung, Größe zeigt die Stimmung.
            val pupilRadius = minOf(w, h) * 0.22f * pupilScale
            val pupilTravelX = w * 0.22f
            val pupilTravelY = h * 0.20f
            drawCircle(
                Pupil,
                pupilRadius,
                Offset(
                    ex + px * pupilTravelX,
                    cy + py * pupilTravelY
                )
            )

            // Augenbrauen/Lider formen einen frechen, süßen oder aggressiven Ausdruck.
            if (slant != 0f) {
                val inner = if (side < 0) left + w else left
                val outer = if (side < 0) left else left + w
                val browY = top - h * 0.10f
                val innerY = browY + if (emotion == "angry" || emotion == "annoyed") h * 0.17f else 0f
                val brow = Path().apply {
                    moveTo(outer, browY)
                    lineTo(inner, innerY)
                }
                drawPath(brow, Blue, style = Stroke(width = unit * 0.045f, cap = StrokeCap.Round))
            }
        }

        // Mund: Öffnung und Breite folgen der gemessenen TTS-Audioenergie statt einem Taktgeber.
        val mx = size.width / 2 + shiver
        val my = cy + unit * 0.34f
        val mw = unit * 0.145f
        if (talking) {
            val opening = unit * (0.012f + 0.13f * jaw)
            val mouthWidth = mw * (0.78f + 0.72f * jaw)
            drawRoundRect(
                Blue,
                Offset(mx - mouthWidth / 2, my - opening / 2),
                Size(mouthWidth, opening),
                CornerRadius(opening / 2, opening / 2)
            )
        } else if (emotion == "surprised") {
            val mh = unit * 0.11f
            drawOval(Blue, Offset(mx - mw * 0.42f, my - mh / 2), Size(mw * 0.84f, mh))
        } else {
            val bend = when (emotion) {
                "happy", "love" -> 0.09f
                "sad", "scared" -> -0.07f
                "angry" -> -0.09f
                "annoyed" -> -0.035f
                else -> 0.025f
            } * unit
            val mouth = Path().apply {
                moveTo(mx - mw, my)
                quadraticBezierTo(mx, my + bend * 2, mx + mw, my)
            }
            drawPath(mouth, Blue, style = Stroke(width = unit * 0.028f, cap = StrokeCap.Round))
        }
    }
}
