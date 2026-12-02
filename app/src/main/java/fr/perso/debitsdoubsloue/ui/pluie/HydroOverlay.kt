package fr.perso.debitsdoubsloue.ui.pluie

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import fr.perso.debitsdoubsloue.meteo.HydroLayers
import fr.perso.debitsdoubsloue.ui.map.Projector
import fr.perso.debitsdoubsloue.ui.theme.Charte

/** Station affichée sur la carte. */
data class MapStation(val code: String, val name: String, val lat: Double, val lon: Double, val label: String?)

fun DrawScope.drawHydro(
    p: Projector,
    layers: HydroLayers,
    show: Set<String>,
    measurer: TextMeasurer,
    stations: List<MapStation>,
) {
    if ("basins" in show) {
        layers.basins.sortedByDescending { it.level }.forEach { b ->
            val (col, w, dash) = when (b.level) {
                0 -> Triple(Charte.Marine, 2.6f, null)
                1 -> Triple(Charte.Marine.copy(alpha = 0.85f), 2.0f, floatArrayOf(14f, 6f))
                2 -> Triple(Charte.Marine.copy(alpha = 0.7f), 1.6f, floatArrayOf(8f, 6f))
                else -> Triple(Charte.Marine.copy(alpha = 0.35f), 1.0f, floatArrayOf(4f, 6f))
            }
            b.rings.forEach { ring ->
                val path = Path()
                ring.forEachIndexed { i, c -> val o = p.toScreen(c[0], c[1]); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                path.close()
                drawPath(path, col, style = Stroke(w * density, pathEffect = dash?.let { PathEffect.dashPathEffect(it) }))
            }
        }
    }
    if ("rivers" in show) {
        val minCls = if (p.zoom < 8.3) 2 else if (p.zoom < 9.3) 3 else 4
        layers.rivers.filter { it.cls <= minCls }.forEach { r ->
            val w = when (r.cls) { 1 -> 2.4f; 2 -> 1.8f; 3 -> 1.3f; else -> 0.9f }
            r.lines.forEach { line ->
                val path = Path()
                line.forEachIndexed { i, c -> val o = p.toScreen(c[0], c[1]); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                drawPath(path, Charte.Canard.copy(alpha = 0.9f), style = Stroke(w * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
    if ("towns" in show) {
        val minPop = when { p.zoom < 8.3 -> 15000; p.zoom < 9.3 -> 3000; else -> 0 }
        val style = TextStyle(fontSize = 11.sp, color = Color(0xFF263238), fontWeight = FontWeight.SemiBold)
        layers.towns.filter { it.pop >= minPop }.forEach { t ->
            val o = p.toScreen(t.lon, t.lat)
            if (o.x < -50 || o.y < -20 || o.x > size.width + 50 || o.y > size.height + 20) return@forEach
            drawCircle(Color(0xFF263238), 2.5f * density, o)
            val m = measurer.measure(t.name, style)
            drawRect(Color.White.copy(alpha = 0.6f), Offset(o.x + 4 * density, o.y - m.size.height / 2f), androidx.compose.ui.geometry.Size(m.size.width.toFloat(), m.size.height.toFloat()))
            drawText(m, topLeft = Offset(o.x + 4 * density, o.y - m.size.height / 2f))
        }
    }
    if ("stations" in show) {
        val style = TextStyle(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
        val placed = ArrayList<androidx.compose.ui.geometry.Rect>()
        stations.forEach { s ->
            val o = p.toScreen(s.lon, s.lat)
            drawCircle(Color.White, 7f * density, o)
            drawCircle(Charte.Marine, 5.5f * density, o)
        }
        stations.forEach { s ->
            val o = p.toScreen(s.lon, s.lat)
            s.label?.let { l ->
                val m = measurer.measure(l, style)
                val tl = Offset(o.x - m.size.width / 2f - 3 * density, o.y - 9 * density - m.size.height)
                val rect = androidx.compose.ui.geometry.Rect(tl, androidx.compose.ui.geometry.Size(m.size.width + 6 * density, m.size.height.toFloat()))
                // étiquette masquée si elle chevauche une autre (zoomer pour tout voir)
                if (placed.any { it.overlaps(rect) }) return@let
                placed += rect
                drawRoundRect(Charte.Marine, tl, androidx.compose.ui.geometry.Size(m.size.width + 6 * density, m.size.height.toFloat()), androidx.compose.ui.geometry.CornerRadius(4 * density))
                drawText(m, topLeft = Offset(tl.x + 3 * density, tl.y))
            }
        }
    }
}
