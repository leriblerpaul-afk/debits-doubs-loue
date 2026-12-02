package fr.perso.debitsdoubsloue.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class XY(val x: Double, val y: Double)
data class RefLine(val label: String, val y: Double, val color: Color)

/** Prévision affichée après les observations : valeur centrale (pointillés) et fourchette min–max (bande). */
data class ForecastSeries(val mean: List<XY>, val low: List<Double>? = null, val high: List<Double>? = null, val color: Color)

/** Index du premier point d'abscisse ≥ x (liste triée). */
private fun List<XY>.lowerBound(x: Double): Int {
    var lo = 0
    var hi = size
    while (lo < hi) {
        val m = (lo + hi) ushr 1
        if (this[m].x < x) lo = m + 1 else hi = m
    }
    return lo
}

/**
 * Graphique en courbe :
 *  - un doigt (glissé horizontal ou toucher) : valeur au toucher ;
 *  - deux doigts : zoom et déplacement ; bouton pour revenir à la vue complète.
 */
@Composable
fun LineChart(
    points: List<XY>,
    xAxis: XAxis,
    yFormatter: (Double) -> String,
    unit: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary,
    refLines: List<RefLine> = emptyList(),
    logY: Boolean = false,
    zoomable: Boolean = true,
    height: Dp = 260.dp,
    description: String = "Graphique",
    forecast: ForecastSeries? = null,
) {
    val data = remember(points, logY) { if (logY) points.filter { it.y > 0 } else points }
    val fc = forecast?.takeIf { it.mean.isNotEmpty() }
    val domainMin = listOfNotNull(data.firstOrNull()?.x, fc?.mean?.first()?.x).minOrNull() ?: 0.0
    val domainMax = listOfNotNull(data.lastOrNull()?.x, fc?.mean?.last()?.x).maxOrNull() ?: 1.0
    var viewMin by remember(data, fc) { mutableDoubleStateOf(domainMin) }
    var viewMax by remember(data, fc) { mutableDoubleStateOf(domainMax) }
    var selection by remember(data) { mutableStateOf<Double?>(null) }
    val measurer = rememberTextMeasurer()

    val scheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant, fontSize = 10.sp)
    val tipStyle = MaterialTheme.typography.labelMedium.copy(color = scheme.inverseOnSurface)
    val tipBold = tipStyle.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp)
    val gridColor = scheme.outlineVariant
    val tipBg = scheme.inverseSurface
    val surface = scheme.surface
    val zoomed = viewMin > domainMin + 1e-6 || viewMax < domainMax - 1e-6

    Box(modifier.fillMaxWidth().height(height)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .semantics { contentDescription = description }
                .pointerInput(data, zoomable) {
                    val left = 48.dp.toPx()
                    val right = 10.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width - left - right
                        fun pxToX(px: Float) = viewMin + ((px - left) / w).coerceIn(0f, 1f) * (viewMax - viewMin)
                        var mode = 0 // 0 indécis, 1 lecture, 2 zoom, 3 abandon (défilement de la page)
                        var tx = 0f
                        var ty = 0f
                        val slop = viewConfiguration.touchSlop
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2 && zoomable && mode != 3) mode = 2
                            when (mode) {
                                0 -> {
                                    val c = pressed.first()
                                    if (c.isConsumed) { mode = 3 } else {
                                        val d = c.positionChange()
                                        tx += d.x; ty += d.y
                                        if (abs(tx) > slop && abs(tx) > abs(ty)) mode = 1
                                        else if (abs(ty) > slop) mode = 3
                                    }
                                }
                                2 -> {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val cx = event.calculateCentroid(useCurrent = true).x
                                    val full = domainMax - domainMin
                                    val span = viewMax - viewMin
                                    val minSpan = max(xAxis.minSpan, full / 5000.0)
                                    val newSpan = (span / zoom).coerceIn(min(minSpan, full), full)
                                    val frac = ((cx - left) / w).coerceIn(0f, 1f)
                                    val anchor = viewMin + frac * span
                                    var nMin = anchor - frac * newSpan - pan.x / w * newSpan
                                    nMin = nMin.coerceIn(domainMin, domainMax - newSpan)
                                    viewMin = nMin
                                    viewMax = nMin + newSpan
                                    selection = null
                                    event.changes.forEach { it.consume() }
                                }
                            }
                            if (mode == 1) {
                                val c = pressed.first()
                                selection = pxToX(c.position.x)
                                c.consume()
                            }
                        }
                        if (mode == 0) {
                            val x = pxToX(down.position.x)
                            selection = if (selection != null && abs((selection ?: 0.0) - x) < (viewMax - viewMin) * 0.02) null else x
                        }
                    }
                },
        ) {
            drawChart(
                data, viewMin, viewMax, selection, xAxis, yFormatter, unit, color, refLines, logY,
                measurer, labelStyle, tipStyle, tipBold, gridColor, tipBg, surface, fc,
            )
        }
        if (zoomed) {
            AssistChip(
                onClick = { viewMin = domainMin; viewMax = domainMax; selection = null },
                label = { Text("Vue complète") },
                leadingIcon = { Icon(Icons.Outlined.ZoomOutMap, null, Modifier.height(16.dp)) },
                colors = AssistChipDefaults.assistChipColors(containerColor = surface.copy(alpha = 0.92f)),
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp),
            )
        }
    }
}

private fun DrawScope.drawChart(
    data: List<XY>,
    viewMin: Double,
    viewMax: Double,
    selection: Double?,
    xAxis: XAxis,
    yFormatter: (Double) -> String,
    unit: String,
    color: Color,
    refLines: List<RefLine>,
    logY: Boolean,
    measurer: TextMeasurer,
    labelStyle: TextStyle,
    tipStyle: TextStyle,
    tipBold: TextStyle,
    gridColor: Color,
    tipBg: Color,
    surface: Color,
    fc: ForecastSeries? = null,
) {
    val left = 48.dp.toPx()
    val right = 10.dp.toPx()
    val top = 10.dp.toPx()
    val bottom = 22.dp.toPx()
    val w = size.width - left - right
    val h = size.height - top - bottom
    if (w <= 0 || h <= 0) return

    if (data.isEmpty() && fc == null) {
        val t = measurer.measure("Aucune donnée sur cette période", labelStyle)
        drawText(t, topLeft = Offset((size.width - t.size.width) / 2, (size.height - t.size.height) / 2))
        return
    }

    val from = (data.lowerBound(viewMin) - 1).coerceAtLeast(0)
    val to = (data.lowerBound(viewMax) + 1).coerceAtMost(data.size)
    val visible = if (data.isEmpty()) emptyList() else data.subList(from, to.coerceAtLeast(from))

    var yMin = Double.MAX_VALUE
    var yMax = -Double.MAX_VALUE
    for (p in visible) { if (p.y < yMin) yMin = p.y; if (p.y > yMax) yMax = p.y }
    fc?.mean?.forEachIndexed { i, p ->
        if (p.x in viewMin..viewMax) {
            val lo0 = fc.low?.getOrNull(i) ?: p.y; val hi0 = fc.high?.getOrNull(i) ?: p.y
            yMin = min(yMin, min(lo0, p.y)); yMax = max(yMax, max(hi0, p.y))
        }
    }
    if (yMin == Double.MAX_VALUE) { yMin = 0.0; yMax = 1.0 }
    refLines.forEach { if (!logY || it.y > 0) { yMin = min(yMin, it.y); yMax = max(yMax, it.y) } }

    fun tr(v: Double) = if (logY) log10(v) else v
    var lo: Double
    var hi: Double
    if (logY) {
        lo = log10(yMin) - 0.05; hi = log10(yMax) + 0.05
    } else {
        val pad = if (yMax - yMin < 1e-9) max(abs(yMax) * 0.1, 0.01) else (yMax - yMin) * 0.08
        lo = yMin - pad; hi = yMax + pad
        if (yMin >= 0 && lo < 0) lo = 0.0
    }
    if (hi - lo < 1e-12) hi = lo + 1
    val xSpan = (viewMax - viewMin).takeIf { it > 0 } ?: 1.0
    fun px(x: Double) = (left + (x - viewMin) / xSpan * w).toFloat()
    fun py(y: Double) = (top + h - (tr(y) - lo) / (hi - lo) * h).toFloat()

    // Grille et graduations Y
    val yTicks = if (logY) logTicks(10.0.pow(lo), 10.0.pow(hi)) else niceTicks(lo, hi, 4)
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
    val tickStep = if (yTicks.size >= 2) yTicks[1] - yTicks[0] else abs(yTicks.firstOrNull() ?: 1.0)
    yTicks.forEach { v ->
        val y = py(v)
        if (y in top - 1..top + h + 1) {
            drawLine(gridColor, Offset(left, y), Offset(left + w, y), 1f, pathEffect = dash)
            val t = measurer.measure(axisLabel(v, if (logY) v else tickStep), labelStyle)
            drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y - t.size.height / 2))
        }
    }
    // Graduations X
    var lastRight = -1f
    xAxis.ticks(viewMin, viewMax).forEach { (x, label) ->
        val xp = px(x)
        val t = measurer.measure(label, labelStyle)
        val lx = (xp - t.size.width / 2).coerceIn(left - 8f, size.width - t.size.width.toFloat())
        drawLine(gridColor, Offset(xp, top), Offset(xp, top + h), 1f, pathEffect = dash)
        if (lx > lastRight + 4) {
            drawText(t, topLeft = Offset(lx, top + h + 4.dp.toPx()))
            lastRight = lx + t.size.width
        }
    }

    // Courbe (sous-échantillonnage min/max par colonne de pixels si nécessaire)
    val line = Path()
    val pts = ArrayList<Offset>(min(visible.size, (w * 2).toInt() + 4))
    if (visible.size > w * 2) {
        var col = -1
        var cMin: XY? = null
        var cMax: XY? = null
        fun flush() {
            val a = cMin ?: return
            val b = cMax ?: return
            if (a.x <= b.x) { pts += Offset(px(a.x), py(a.y)); if (b !== a) pts += Offset(px(b.x), py(b.y)) }
            else { pts += Offset(px(b.x), py(b.y)); pts += Offset(px(a.x), py(a.y)) }
        }
        for (p in visible) {
            val c = px(p.x).toInt()
            if (c != col) { flush(); col = c; cMin = p; cMax = p } else {
                if (p.y < cMin!!.y) cMin = p
                if (p.y > cMax!!.y) cMax = p
            }
        }
        flush()
    } else {
        visible.forEach { pts += Offset(px(it.x), py(it.y)) }
    }
    if (pts.isNotEmpty()) {
        clipRectSafe(left, top, w, h) {
            line.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) line.lineTo(pts[i].x, pts[i].y)
            val fill = Path().apply {
                addPath(line)
                lineTo(pts.last().x, top + h)
                lineTo(pts.first().x, top + h)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0.02f)), top, top + h))
            drawPath(line, color, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    // Prévision : bande min–max puis valeur centrale en pointillés
    fc?.let { f ->
        clipRectSafe(left, top, w, h) {
            if (f.low != null && f.high != null && f.low.size == f.mean.size) {
                val band = Path()
                f.mean.forEachIndexed { i, p -> val o = Offset(px(p.x), py(f.high[i])); if (i == 0) band.moveTo(o.x, o.y) else band.lineTo(o.x, o.y) }
                for (i in f.mean.indices.reversed()) band.lineTo(px(f.mean[i].x), py(f.low[i]))
                band.close()
                drawPath(band, f.color.copy(alpha = 0.18f))
            }
            val line = Path()
            f.mean.forEachIndexed { i, p -> if (i == 0) line.moveTo(px(p.x), py(p.y)) else line.lineTo(px(p.x), py(p.y)) }
            drawPath(line, f.color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))))
            val x0 = px(f.mean.first().x)
            drawLine(f.color.copy(alpha = 0.5f), Offset(x0, top), Offset(x0, top + h), 1.dp.toPx())
            val t = measurer.measure("prévision", labelStyle.copy(color = f.color, fontWeight = FontWeight.Bold))
            drawText(t, topLeft = Offset(x0 + 3.dp.toPx(), top))
        }
    }

    // Lignes de référence
    refLines.forEach { r ->
        if (logY && r.y <= 0) return@forEach
        val y = py(r.y)
        drawLine(r.color, Offset(left, y), Offset(left + w, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
        val t = measurer.measure(r.label, labelStyle.copy(color = r.color, fontWeight = FontWeight.Bold))
        val ty = (y - t.size.height - 2).coerceAtLeast(top)
        drawRoundRect(surface.copy(alpha = 0.8f), Offset(left + w - t.size.width - 6, ty), Size(t.size.width + 4f, t.size.height.toFloat()), CornerRadius(4f))
        drawText(t, topLeft = Offset(left + w - t.size.width - 4, ty))
    }

    // Infobulle de prévision
    if (selection != null && fc != null && (data.isEmpty() || selection > data.last().x)) {
        val i = fc.mean.indices.minByOrNull { abs(fc.mean[it].x - selection) } ?: 0
        val p = fc.mean[i]
        val xp = px(p.x); val yp = py(p.y)
        drawLine(fc.color.copy(alpha = 0.6f), Offset(xp, top), Offset(xp, top + h), 1.dp.toPx())
        drawCircle(surface, 6.dp.toPx(), Offset(xp, yp)); drawCircle(fc.color, 4.dp.toPx(), Offset(xp, yp))
        val range = if (fc.low != null && fc.high != null) " (${yFormatter(fc.low[i])} – ${yFormatter(fc.high[i])})" else ""
        val t1 = measurer.measure("prévu ${yFormatter(p.y)} $unit$range", tipBold)
        val t2 = measurer.measure(xAxis.tooltip(p.x), tipStyle)
        val bw = max(t1.size.width, t2.size.width) + 16.dp.toPx()
        val bh = t1.size.height + t2.size.height + 10.dp.toPx()
        val bx = (xp - bw / 2).coerceIn(left, size.width - bw)
        val by = if (yp - bh - 12.dp.toPx() > top) yp - bh - 12.dp.toPx() else min(yp + 12.dp.toPx(), top + h - bh)
        drawRoundRect(tipBg, Offset(bx, by), Size(bw, bh), CornerRadius(8.dp.toPx()))
        drawText(t1, topLeft = Offset(bx + 8.dp.toPx(), by + 5.dp.toPx()))
        drawText(t2, topLeft = Offset(bx + 8.dp.toPx(), by + 5.dp.toPx() + t1.size.height))
        return
    }
    // Infobulle
    if (selection != null && data.isNotEmpty()) {
        val i = data.lowerBound(selection).coerceIn(0, data.size - 1)
        val p = if (i > 0 && abs(data[i - 1].x - selection) < abs(data[i].x - selection)) data[i - 1] else data[i]
        val xp = px(p.x)
        val yp = py(p.y)
        if (xp in left - 1..left + w + 1) {
            drawLine(color.copy(alpha = 0.6f), Offset(xp, top), Offset(xp, top + h), 1.dp.toPx())
            drawCircle(surface, 6.dp.toPx(), Offset(xp, yp))
            drawCircle(color, 4.dp.toPx(), Offset(xp, yp))
            val t1 = measurer.measure("${yFormatter(p.y)} $unit", tipBold)
            val t2 = measurer.measure(xAxis.tooltip(p.x), tipStyle)
            val bw = max(t1.size.width, t2.size.width) + 16.dp.toPx()
            val bh = t1.size.height + t2.size.height + 10.dp.toPx()
            val bx = (xp - bw / 2).coerceIn(left, size.width - bw)
            val by = if (yp - bh - 12.dp.toPx() > top) yp - bh - 12.dp.toPx() else min(yp + 12.dp.toPx(), top + h - bh)
            drawRoundRect(tipBg, Offset(bx, by), Size(bw, bh), CornerRadius(8.dp.toPx()))
            drawText(t1, topLeft = Offset(bx + 8.dp.toPx(), by + 5.dp.toPx()))
            drawText(t2, topLeft = Offset(bx + 8.dp.toPx(), by + 5.dp.toPx() + t1.size.height))
        }
    }
}

private val axisSymbols = java.text.DecimalFormatSymbols(java.util.Locale.FRANCE).apply { groupingSeparator = '\u202F' }

/** Libellé d'axe avec juste assez de décimales pour le pas des graduations (0, 0,5, 1 000…). */
internal fun axisLabel(v: Double, step: Double): String {
    val s = abs(step).takeIf { it > 0 } ?: 1.0
    val decimals = (-kotlin.math.floor(log10(s) + 1e-9)).toInt().coerceIn(0, 3)
    val pattern = if (decimals == 0) "#,##0" else "#,##0." + "0".repeat(decimals)
    return java.text.DecimalFormat(pattern, axisSymbols).format(v)
}

private inline fun DrawScope.clipRectSafe(l: Float, t: Float, w: Float, h: Float, block: DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.canvas.clipRect(l, t - 2f, l + w, t + h + 2f)
    block()
    drawContext.canvas.restore()
}
