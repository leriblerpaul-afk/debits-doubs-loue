package fr.perso.debitsdoubsloue.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** Construit un chemin sinusoïdal fermé vers le bas (ou un simple tracé si [closed] = false). */
fun wavePath(
    size: Size,
    baseline: Float,
    amplitude: Float,
    wavelength: Float,
    phase: Float = 0f,
    closed: Boolean = true,
): Path = Path().apply {
    val step = 4f
    var x = 0f
    moveTo(0f, baseline + amplitude * sin(phase))
    while (x <= size.width + step) {
        lineTo(x, baseline + amplitude * sin(2 * PI.toFloat() * x / wavelength + phase))
        x += step
    }
    if (closed) {
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }
}

/**
 * En-tête dégradé marine → canard, bordé en bas par deux vagues
 * (la vague de premier plan prend la couleur du fond de l'écran).
 */
@Composable
fun WaveHeader(
    background: Color,
    modifier: Modifier = Modifier,
    waveHeight: Dp = 28.dp,
    colors: List<Color>,
    animated: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val phase by if (animated) {
        rememberInfiniteTransition(label = "vague").animateFloat(
            initialValue = 0f,
            targetValue = 2 * PI.toFloat(),
            animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
            label = "phase",
        )
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(Brush.linearGradient(colors, start = androidx.compose.ui.geometry.Offset.Zero,
                    end = androidx.compose.ui.geometry.Offset(size.width, size.height)))
                val wh = waveHeight.toPx()
                val base = size.height - wh / 2
                drawPath(
                    wavePath(size, base - wh * 0.15f, wh * 0.28f, size.width / 1.3f, phase * 1f + 1.3f),
                    color = Color.White.copy(alpha = 0.18f),
                )
                drawPath(
                    wavePath(size, base, wh * 0.32f, size.width / 1.1f, -phase),
                    color = background,
                )
            },
        content = content,
    )
}

/** Petit liseré ondulé utilisé sous les titres de section (cours d'eau). */
@Composable
fun WaveLine(
    color: Color,
    modifier: Modifier = Modifier,
    width: Dp = 56.dp,
    height: Dp = 8.dp,
) {
    Canvas(modifier.height(height).fillMaxWidth().let { it }) {
        val w = width.toPx().coerceAtMost(size.width)
        val p = Path()
        val amp = size.height / 2 - 1.5.dp.toPx()
        var x = 0f
        p.moveTo(0f, size.height / 2)
        while (x <= w) {
            p.lineTo(x, size.height / 2 + amp * sin(2 * PI.toFloat() * x / (w / 2.5f)))
            x += 2f
        }
        drawPath(p, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}
