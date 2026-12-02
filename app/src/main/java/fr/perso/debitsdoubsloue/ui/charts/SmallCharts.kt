package fr.perso.debitsdoubsloue.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Mini-graphique sans axes (cartes de l'accueil). */
@Composable
fun Sparkline(
    points: List<XY>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary,
    height: Dp = 44.dp,
    xMin: Double? = null,
    xMax: Double? = null,
) {
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = "Évolution sur 48 heures" }) {
        if (points.size < 2) return@Canvas
        val x0 = xMin ?: points.first().x
        val x1 = xMax ?: points.last().x
        var lo = points.minOf { it.y }
        var hi = points.maxOf { it.y }
        if (hi - lo < 1e-9) { lo -= 0.5; hi += 0.5 }
        val pad = 3.dp.toPx()
        fun px(x: Double) = ((x - x0) / (x1 - x0).coerceAtLeast(1e-9) * size.width).toFloat()
        fun py(y: Double) = (pad + (size.height - 2 * pad) * (1 - (y - lo) / (hi - lo))).toFloat()
        val step = (points.size / (size.width / 2)).toInt().coerceAtLeast(1)
        val line = Path()
        var first = true
        for (i in points.indices step step) {
            val p = points[i]
            if (first) { line.moveTo(px(p.x), py(p.y)); first = false } else line.lineTo(px(p.x), py(p.y))
        }
        val last = points.last()
        line.lineTo(px(last.x), py(last.y))
        val fill = Path().apply {
            addPath(line)
            lineTo(px(last.x), size.height)
            lineTo(px(points.first().x), size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.30f), color.copy(alpha = 0f))))
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, 3.dp.toPx(), Offset(px(last.x), py(last.y)))
    }
}

/** Diagramme en barres (débits mensuels interannuels), barre [highlight] mise en évidence. */
@Composable
fun BarChart(
    values: List<Double?>,
    labels: List<String>,
    valueFormatter: (Double) -> String,
    modifier: Modifier = Modifier,
    highlight: Int? = null,
    height: Dp = 200.dp,
    description: String = "Diagramme en barres",
) {
    val measurer = rememberTextMeasurer()
    val scheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant, fontSize = 10.sp)
    val valueStyle = labelStyle.copy(fontSize = 9.sp)
    val base = scheme.primary.copy(alpha = 0.55f)
    val hi = scheme.secondary
    val maxV = remember(values) { values.filterNotNull().maxOrNull() ?: 1.0 }
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        val bottom = 18.dp.toPx()
        val top = 16.dp.toPx()
        val h = size.height - bottom - top
        val slot = size.width / values.size
        val bw = slot * 0.62f
        values.forEachIndexed { i, v ->
            val cx = slot * i + slot / 2
            val lab = measurer.measure(labels[i], if (i == highlight) labelStyle.copy(color = hi, fontWeight = FontWeight.Bold) else labelStyle)
            drawText(lab, topLeft = Offset(cx - lab.size.width / 2, size.height - bottom + 3.dp.toPx()))
            if (v == null) return@forEachIndexed
            val bh = (v / maxV * h).toFloat().coerceAtLeast(2f)
            drawRoundRect(
                if (i == highlight) hi else base,
                Offset(cx - bw / 2, top + h - bh),
                Size(bw, bh),
                CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            val t = measurer.measure(valueFormatter(v), if (i == highlight) valueStyle.copy(color = hi, fontWeight = FontWeight.Bold) else valueStyle)
            if (t.size.width < slot * 1.05f) drawText(t, topLeft = Offset(cx - t.size.width / 2, top + h - bh - t.size.height))
        }
    }
}
