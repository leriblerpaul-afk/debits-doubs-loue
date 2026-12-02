package fr.perso.debitsdoubsloue.ui.nappes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.perso.debitsdoubsloue.stats.DayEnvelope
import fr.perso.debitsdoubsloue.stats.DayPoint
import fr.perso.debitsdoubsloue.stats.NappeClass
import fr.perso.debitsdoubsloue.stats.PiezoStats
import fr.perso.debitsdoubsloue.ui.charts.RefLine
import fr.perso.debitsdoubsloue.ui.charts.axisLabel
import fr.perso.debitsdoubsloue.ui.charts.niceTicks
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class YearCurve(val year: Int, val points: List<DayPoint>, val color: Color, val emphasized: Boolean = false)

private val MONTH_INITIALS = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
private val tipDate = DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE)

/**
 * Graphique de situation : enveloppe des années passées colorée par classe (très bas → très haut),
 * années superposées (année en cours en trait épais), seuils sécheresse en pointillés.
 */
@Composable
fun SituationChart(
    envelope: List<DayEnvelope?>,
    curves: List<YearCurve>,
    thresholds: List<RefLine>,
    todayKey: Int?,
    modifier: Modifier = Modifier,
    height: Dp = 300.dp,
) {
    val measurer = rememberTextMeasurer()
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceLow()
    val bandAlpha = if (dark) 0.42f else 0.55f
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant, fontSize = 10.sp)
    val tipStyle = MaterialTheme.typography.labelMedium.copy(color = scheme.inverseOnSurface)
    var sel by remember(curves, envelope) { mutableStateOf<Int?>(null) }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = "Graphique de situation de la nappe par rapport aux années passées" }
            .pointerInput(curves, envelope) {
                val left = 44.dp.toPx()
                val right = 8.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width - left - right
                    fun key(px: Float) = (1 + ((px - left) / w).coerceIn(0f, 1f) * 365).toInt()
                    var mode = 0
                    var tx = 0f; var ty = 0f
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.pressed } ?: break
                        if (mode == 0) {
                            val d = c.positionChange(); tx += d.x; ty += d.y
                            if (abs(tx) > viewConfiguration.touchSlop && abs(tx) > abs(ty)) mode = 1
                            else if (abs(ty) > viewConfiguration.touchSlop) mode = 3
                        }
                        if (mode == 1) { sel = key(c.position.x); c.consume() }
                    }
                    if (mode == 0) { val k = key(down.position.x); sel = if (sel != null && abs(sel!! - k) < 6) null else k }
                }
            },
    ) {
        val left = 44.dp.toPx(); val right = 8.dp.toPx(); val top = 8.dp.toPx(); val bottom = 20.dp.toPx()
        val w = size.width - left - right; val h = size.height - top - bottom
        if (w <= 0 || h <= 0) return@Canvas

        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        envelope.forEach { it?.let { e -> lo = min(lo, e.min); hi = max(hi, e.max) } }
        curves.forEach { c -> c.points.forEach { lo = min(lo, it.value); hi = max(hi, it.value) } }
        thresholds.forEach { lo = min(lo, it.y); hi = max(hi, it.y) }
        if (lo == Double.MAX_VALUE) return@Canvas
        val pad = max((hi - lo) * 0.06, 0.05); lo -= pad; hi += pad
        fun px(k: Int) = left + (k - 1) / 365f * w
        fun py(v: Double) = (top + h - (v - lo) / (hi - lo) * h).toFloat()

        // Graduations Y
        val ticks = niceTicks(lo, hi, 4)
        val step = if (ticks.size >= 2) ticks[1] - ticks[0] else 1.0
        ticks.forEach { v ->
            val y = py(v)
            drawLine(scheme.outlineVariant, Offset(left, y), Offset(left + w, y), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            val t = measurer.measure(axisLabel(v, step), labelStyle)
            drawText(t, topLeft = Offset(left - t.size.width - 5.dp.toPx(), y - t.size.height / 2))
        }

        // Bandes de l'enveloppe (par segments continus)
        for (band in 0 until 7) {
            val color = NappeColors.classes[band].copy(alpha = bandAlpha)
            var k = 1
            while (k <= 366) {
                if (envelope[k - 1] == null) { k++; continue }
                val start = k
                while (k <= 366 && envelope[k - 1] != null) k++
                val end = k - 1
                val p = Path()
                p.moveTo(px(start), py(envelope[start - 1]!!.q[band + 1]))
                for (i in start..end) p.lineTo(px(i), py(envelope[i - 1]!!.q[band + 1]))
                for (i in end downTo start) p.lineTo(px(i), py(envelope[i - 1]!!.q[band]))
                p.close()
                drawPath(p, color)
            }
        }

        // Mois
        for (m in 1..12) {
            val k = PiezoStats.dayKey(java.time.LocalDate.of(2024, m, 1))
            val x = px(k)
            drawLine(scheme.outline.copy(alpha = 0.25f), Offset(x, top), Offset(x, top + h), 1f)
            val t = measurer.measure(MONTH_INITIALS[m - 1], labelStyle)
            drawText(t, topLeft = Offset(x + (w / 12f - t.size.width) / 2, top + h + 3.dp.toPx()))
        }

        // Seuils
        thresholds.forEach { r ->
            val y = py(r.y)
            drawLine(r.color, Offset(left, y), Offset(left + w, y), 1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f)))
            val t = measurer.measure(r.label, labelStyle.copy(color = r.color, fontWeight = FontWeight.Bold))
            drawText(t, topLeft = Offset(left + 4.dp.toPx(), y - t.size.height - 1))
        }

        // Aujourd'hui
        todayKey?.let { k ->
            val x = px(k)
            drawLine(scheme.onSurface.copy(alpha = 0.35f), Offset(x, top), Offset(x, top + h), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
        }

        // Courbes des années (coupées s'il manque plus de 5 jours)
        curves.sortedBy { it.emphasized }.forEach { c ->
            if (c.points.isEmpty()) return@forEach
            val path = Path()
            var prev: DayPoint? = null
            c.points.forEach { p ->
                if (prev == null || p.key - prev!!.key > 5 || p.key < prev!!.key) path.moveTo(px(p.key), py(p.value))
                else path.lineTo(px(p.key), py(p.value))
                prev = p
            }
            val outline = if (c.emphasized) 5.dp.toPx() else 0f
            if (outline > 0) drawPath(path, scheme.surface, style = Stroke(outline, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, c.color, style = Stroke(if (c.emphasized) 3.dp.toPx() else 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (c.emphasized) c.points.last().let { drawCircle(c.color, 4.dp.toPx(), Offset(px(it.key), py(it.value))) }
        }

        // Infobulle
        sel?.let { k ->
            val x = px(k)
            drawLine(scheme.onSurface.copy(alpha = 0.6f), Offset(x, top), Offset(x, top + h), 1.dp.toPx())
            val lines = ArrayList<Pair<String, Color>>()
            lines += PiezoStats.dateOfKey(k).format(tipDate) to scheme.inverseOnSurface
            curves.sortedByDescending { it.emphasized }.forEach { c ->
                c.points.minByOrNull { abs(it.key - k) }?.takeIf { abs(it.key - k) <= 3 }?.let { p ->
                    drawCircle(c.color, 3.5.dp.toPx(), Offset(px(p.key), py(p.value)))
                    val cls = envelope.getOrNull(k - 1)?.let { e -> NappeClass.fromQuantile(e.quantileOf(p.value)).label }
                    lines += "${c.year} : ${axisLabel(p.value, 0.01)} m" + (cls?.let { " · $it" } ?: "") to scheme.inverseOnSurface
                }
            }
            envelope.getOrNull(k - 1)?.let { e ->
                lines += "min ${axisLabel(e.min, 0.01)} · médiane ${axisLabel((e.q[3] + e.q[4]) / 2, 0.01)} · max ${axisLabel(e.max, 0.01)}" to scheme.inverseOnSurface.copy(alpha = 0.8f)
            }
            val measured = lines.map { (s, col) -> measurer.measure(s, tipStyle.copy(color = col)) }
            val bw = measured.maxOf { it.size.width } + 16.dp.toPx()
            val bh = measured.sumOf { it.size.height } + 10.dp.toPx()
            val bx = (x - bw / 2).coerceIn(left, size.width - bw)
            drawRoundRect(scheme.inverseSurface, Offset(bx, top), Size(bw, bh), CornerRadius(8.dp.toPx()))
            var yy = top + 5.dp.toPx()
            measured.forEach { drawText(it, topLeft = Offset(bx + 8.dp.toPx(), yy)); yy += it.size.height }
        }
    }
}

private fun Color.luminanceLow(): Boolean = (0.299f * red + 0.587f * green + 0.114f * blue) < 0.3f
