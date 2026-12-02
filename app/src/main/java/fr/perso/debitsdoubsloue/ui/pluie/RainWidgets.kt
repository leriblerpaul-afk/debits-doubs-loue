package fr.perso.debitsdoubsloue.ui.pluie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.perso.debitsdoubsloue.meteo.Frame
import fr.perso.debitsdoubsloue.meteo.Grid
import fr.perso.debitsdoubsloue.meteo.PrecipColors
import fr.perso.debitsdoubsloue.ui.map.Projector
import fr.perso.debitsdoubsloue.ui.theme.Charte
import java.util.Locale

/** Dessine une grille lat/lon colorisée sur la carte Mercator, par bandes horizontales. */
fun DrawScope.drawRain(p: Projector, img: ImageBitmap, g: Grid) {
    val strips = 24
    val rowsPer = (g.height + strips - 1) / strips
    var r0 = 0
    while (r0 < g.height) {
        val r1 = minOf(g.height, r0 + rowsPer)
        val tl = p.toScreen(g.west, g.north - r0 * g.dLat)
        val br = p.toScreen(g.west + g.width * g.dLon, g.north - r1 * g.dLat)
        val w = (br.x - tl.x).toInt(); val h = (br.y - tl.y).toInt() + 1
        if (w > 0 && h > 0) {
            drawImage(
                img, srcOffset = IntOffset(0, r0), srcSize = IntSize(g.width, r1 - r0),
                dstOffset = IntOffset(tl.x.toInt(), tl.y.toInt()), dstSize = IntSize(w, h),
                filterQuality = FilterQuality.None,
            )
        }
        r0 = r1
    }
}

/** Légende compacte de l'échelle de couleurs. */
@Composable
fun RainLegend(cumul: Boolean, modifier: Modifier = Modifier) {
    val t = PrecipColors.thresholds(cumul)
    val c = PrecipColors.colors(cumul)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(10.dp)) {
            c.forEach { col -> Box(Modifier.weight(1f).height(10.dp).background(Color(col))) }
        }
        Row(Modifier.fillMaxWidth()) {
            t.forEach { v ->
                Text(
                    if (v < 1) "%.1f".format(Locale.FRANCE, v) else v.toInt().toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            if (cumul) "Cumul en mm" else "Intensité en mm/h",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun sourceColor(f: Frame): Color = when (f.model?.name) {
    null -> Color(0xFF7A8B99)
    "AROMEPI" -> Charte.Turquoise
    "AROME" -> Charte.Canard
    else -> Charte.Marine
}

/** Bande colorée sous le curseur : sources (radar, AROME-PI, AROME, ARPEGE) et repère « maintenant ». */
@Composable
fun SourceStrip(frames: List<Frame>, nowIndex: Int, loaded: Set<Int>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        if (frames.isEmpty()) return@Canvas
        val w = size.width / frames.size
        frames.forEachIndexed { i, f ->
            drawRect(sourceColor(f).copy(alpha = if (i in loaded) 1f else 0.35f), Offset(i * w, 0f), Size(w + 0.5f, size.height))
        }
        val x = (nowIndex + 1) * w
        drawRect(Color.Black, Offset(x - 1.5f, -2f), Size(3f, size.height + 4f))
    }
}

/** Mini-graphique en barres de la pluie au point touché (mm par pas de temps). */
@Composable
fun PointBars(bars: List<Pair<Frame, Float?>>, nowIndex: Int, current: Int, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.fillMaxWidth().height(70.dp)) {
        if (bars.isEmpty()) return@Canvas
        // intensité équivalente mm/h pour comparer des pas de 15 min et de 1–3 h
        val rates = bars.map { (f, v) -> v?.let { it * 60f / f.durationMin } }
        val max = (rates.filterNotNull().maxOrNull() ?: 0f).coerceAtLeast(1f)
        val w = size.width / bars.size
        val h = size.height - 12.dp.toPx()
        bars.forEachIndexed { i, (f, _) ->
            val r = rates[i] ?: return@forEachIndexed
            val bh = (r / max * h).coerceAtLeast(if (r > 0) 1.5f else 0f)
            drawRect(
                if (i == current) Charte.Marine else sourceColor(f),
                Offset(i * w, h - bh), Size((w - 0.6f).coerceAtLeast(0.6f), bh),
            )
        }
        drawRect(Color.Black, Offset((nowIndex + 1) * w - 1f, 0f), Size(2f, h))
        val t = measurer.measure("max ${"%.1f".format(Locale.FRANCE, max)} mm/h", androidx.compose.ui.text.TextStyle(fontSize = 9.sp, color = labelColor))
        drawText(t, topLeft = Offset(0f, h + 1.dp.toPx()))
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
        modifier = modifier.background(color, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

