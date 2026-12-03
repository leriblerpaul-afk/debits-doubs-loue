package fr.perso.debitsdoubsloue.ui.digues

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import fr.perso.debitsdoubsloue.digues.map.DLayer
import fr.perso.debitsdoubsloue.digues.map.MapFeature
import fr.perso.debitsdoubsloue.digues.map.Scene
import fr.perso.debitsdoubsloue.ui.map.Projector
import fr.perso.debitsdoubsloue.ui.map.WebMercator
import fr.perso.debitsdoubsloue.ui.theme.Charte
import kotlin.math.abs
import kotlin.math.pow

/** Couleurs d'urgence reprises de SIRS (1 faible → 4 urgente). */
object UrgenceColors {
    fun of(code: String?): Color = when (code) {
        "1" -> Color(0xFFFFE600)
        "2" -> Color(0xFFFF9600)
        "3" -> Color(0xFFFF0000)
        "4" -> Color(0xFFB400FA)
        else -> Color(0xFFFFFFFF)
    }
    val legend = listOf("1" to "Faible", "2" to "Pas de grande urgence", "3" to "Court/moyen terme", "4" to "Urgente", null to "Non renseignée")
}

/** Conversion rapide Mercator normalisé → écran pour une vue figée. */
class FastProj(p: Projector) {
    val world = 256.0 * 2.0.pow(p.zoom)
    private val ox = WebMercator.worldX(p.lon, p.zoom) - p.size.width / 2.0
    private val oy = WebMercator.worldY(p.lat, p.zoom) - p.size.height / 2.0
    fun x(m: Float) = (m * world - ox).toFloat()
    fun y(m: Float) = (m * world - oy).toFloat()
    fun visible(b: FloatArray, w: Float, h: Float, pad: Float = 40f) =
        x(b[2]) >= -pad && x(b[0]) <= w + pad && y(b[3]) >= -pad && y(b[1]) <= h + pad
}

/** Chemin écran, en sautant les sommets à moins d'un pixel du précédent (allège le dessin aux petits zooms). */
private fun FastProj.path(part: FloatArray, close: Boolean): Path {
    val path = Path()
    var lx = 0f; var ly = 0f
    var i = 0
    while (i < part.size) {
        val x = x(part[i]); val y = y(part[i + 1])
        if (i == 0) { path.moveTo(x, y); lx = x; ly = y }
        else if (abs(x - lx) + abs(y - ly) >= 1f || i == part.size - 2) { path.lineTo(x, y); lx = x; ly = y }
        i += 2
    }
    if (close) path.close()
    return path
}

fun DrawScope.drawDigues(p: Projector, scene: Scene, selected: MapFeature?, measurer: TextMeasurer, dark: Boolean) {
    val fp = FastProj(p)
    val w = size.width; val h = size.height
    val d = density
    val z = p.zoom
    fun each(l: DLayer, f: (MapFeature) -> Unit) = scene.byLayer[l]?.forEach { if (fp.visible(it.box, w, h)) f(it) }

    each(DLayer.SYSTEME) { f ->
        f.parts.forEach { part ->
            val path = fp.path(part, true)
            drawPath(path, Charte.Marine.copy(alpha = 0.06f), style = Fill)
            drawPath(path, Charte.Marine.copy(alpha = 0.55f), style = Stroke(1.5f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10 * d, 6 * d))))
        }
    }
    val parcelStroke = if (dark) Color(0xCCFFFFFF) else Color(0xAA6D4C41)
    each(DLayer.PARCELLE) { f -> f.parts.forEach { drawPath(fp.path(it, true), parcelStroke, style = Stroke(0.8f * d)) } }
    if (z >= 18.0) {
        val st = TextStyle(fontSize = 9.sp, color = parcelStroke.copy(alpha = 1f))
        each(DLayer.PARCELLE) { f ->
            val n = f.attrs["numero"]?.toString() ?: return@each
            val cx = fp.x((f.box[0] + f.box[2]) / 2); val cy = fp.y((f.box[1] + f.box[3]) / 2)
            val m = measurer.measure(n, st); drawText(m, topLeft = Offset(cx - m.size.width / 2f, cy - m.size.height / 2f))
        }
    }
    val lineW = when { z < 12 -> 3f; z < 15 -> 4.5f; else -> 6f } * d
    each(DLayer.DIGUE) { f -> f.parts.forEach { drawPath(fp.path(it, false), Color.White.copy(alpha = 0.8f), style = Stroke(lineW + 3 * d, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
    each(DLayer.DIGUE) { f -> f.parts.forEach { drawPath(fp.path(it, false), Charte.Marine, style = Stroke(lineW, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
    var alt = false
    each(DLayer.TRONCON) { f ->
        alt = !alt
        val c = if (alt) Charte.Canard else Charte.Turquoise
        f.parts.forEach { drawPath(fp.path(it, false), c, style = Stroke(lineW * 0.45f, cap = StrokeCap.Butt, join = StrokeJoin.Round)) }
    }
    each(DLayer.BORNE) { f ->
        val o = Offset(fp.x(f.parts[0][0]), fp.y(f.parts[0][1]))
        drawCircle(Color.Black, 3.6f * d, o); drawCircle(Color.White, 2.4f * d, o)
    }
    each(DLayer.PHOTO) { f ->
        val o = Offset(fp.x(f.parts[0][0]), fp.y(f.parts[0][1]))
        drawRect(Color(0xFF37474F), Offset(o.x - 3 * d, o.y - 2.2f * d), Size(6 * d, 4.4f * d))
    }
    // singularités : losange sombre (ligne pointillée pour un objet linéaire)
    each(DLayer.SINGULARITE) { f ->
        if (f.kind == 0) {
            val o = Offset(fp.x(f.parts[0][0]), fp.y(f.parts[0][1]))
            val k = (if (z < 15) 5.5f else 7.5f) * d
            val path = Path().apply { moveTo(o.x, o.y - k); lineTo(o.x + k, o.y); lineTo(o.x, o.y + k); lineTo(o.x - k, o.y); close() }
            drawPath(path, Color.White, style = Stroke(4f * d)); drawPath(path, Charte.Nuit)
            if (f.attrs["a_verifier"] != null) drawCircle(Color(0xFFC62828), k + 4f * d, o, style = Stroke(2f * d))
        } else f.parts.forEach { part ->
            drawPath(fp.path(part, false), Charte.Nuit, style = Stroke(4f * d, cap = StrokeCap.Butt, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * d, 4 * d))))
        }
    }
    val r = (if (z < 14) 4.5f else 6.5f) * d
    each(DLayer.DESORDRE) { f ->
        val col = UrgenceColors.of(scene.urgence[f.uuid])
        val closed = f.attrs["statut"] == "CLOS"
        if (f.kind == 0) {
            val o = Offset(fp.x(f.parts[0][0]), fp.y(f.parts[0][1]))
            if (f.attrs["a_verifier"] != null) drawCircle(Color(0xFFC62828), r + 4.5f * d, o, style = Stroke(2.2f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * d, 3 * d))))
            drawCircle(Color.Black, r + 1.3f * d, o); drawCircle(if (closed) Color(0xFF9E9E9E) else col, r, o)
        } else f.parts.forEach { part ->
            drawPath(fp.path(part, f.kind == 2), Color.Black, style = Stroke(5f * d, cap = StrokeCap.Round))
            drawPath(fp.path(part, f.kind == 2), col, style = Stroke(3f * d, cap = StrokeCap.Round))
        }
    }

    // étiquettes (sans chevauchement)
    val placed = ArrayList<Rect>()
    fun label(text: String, at: Offset, bg: Color, fg: Color, size: Int) {
        val m = measurer.measure(text, TextStyle(fontSize = size.sp, color = fg, fontWeight = FontWeight.SemiBold))
        val rect = Rect(Offset(at.x - m.size.width / 2f - 3 * d, at.y - m.size.height / 2f), Size(m.size.width + 6 * d, m.size.height.toFloat()))
        if (rect.right < 0 || rect.left > w || rect.bottom < 0 || rect.top > h || placed.any { it.overlaps(rect) }) return
        placed += rect
        drawRoundRect(bg, rect.topLeft, rect.size, androidx.compose.ui.geometry.CornerRadius(3 * d))
        drawText(m, topLeft = Offset(rect.left + 3 * d, rect.top))
    }
    if (z >= 12) each(DLayer.TRONCON) { f ->
        val part = f.parts.firstOrNull() ?: return@each
        val mid = (part.size / 4) * 2
        f.attrs["libelle"]?.toString()?.let { label(it, Offset(fp.x(part[mid]), fp.y(part[mid + 1]) - 14 * d), Charte.Marine, Color.White, 11) }
    }
    if (z >= 17) each(DLayer.SINGULARITE) { f ->
        val t = f.attrs["libelle"]?.toString() ?: return@each
        label(t, Offset(fp.x(f.parts[0][0]), fp.y(f.parts[0][1]) - 16 * d), Charte.Nuit, Color.White, 9)
    }
    if (z >= 16) each(DLayer.BORNE) { f ->
        val pr = (f.attrs["pr"] as? Number)?.toDouble()
        val t = f.attrs["libelle"]?.toString().orEmpty() + (pr?.let { " · PR ${it.toLong()}" } ?: "")
        label(t, Offset(fp.x(f.parts[0][0]), fp.y(f.parts[0][1]) + 12 * d), Color.White.copy(alpha = 0.85f), Color.Black, 9)
    }

    selected?.let { f ->
        if (f.kind == 0) drawCircle(Charte.Turquoise, 11 * d, Offset(fp.x(f.parts[0][0]), fp.y(f.parts[0][1])), style = Stroke(3 * d))
        else f.parts.forEach { drawPath(fp.path(it, f.kind == 2), Charte.Turquoise, style = Stroke(4 * d, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

/** Saisie en cours : point ou ligne en préparation, tracé du linéaire, position GPS, projection sur le tronçon. */
fun DrawScope.drawTerrain(p: Projector, draft: fr.perso.debitsdoubsloue.digues.geo.Geom?, snap: Pair<Double, Double>?, line: List<Double>, gps: Triple<Double, Double, Double?>?) {
    val d = density
    fun scr(x: Double, y: Double): Offset { val ll = fr.perso.debitsdoubsloue.digues.geo.Crs.lambert93.unproject(x, y); return p.toScreen(ll[0], ll[1]) }
    gps?.let { (lon, lat, acc) ->
        val o = p.toScreen(lon, lat)
        acc?.let { a ->
            val mPerPx = 156543.03392 * kotlin.math.cos(Math.toRadians(lat)) / 2.0.pow(p.zoom)
            drawCircle(Color(0x332196F3), (a / mPerPx).toFloat().coerceAtMost(size.maxDimension), o)
        }
        drawCircle(Color.White, 8f * d, o); drawCircle(Color(0xFF1E88E5), 6f * d, o)
    }
    if (line.size >= 4) {
        val path = Path(); var i = 0
        while (i < line.size) { val o = scr(line[i], line[i + 1]); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y); i += 2 }
        drawPath(path, Charte.Turquoise, style = Stroke(5f * d, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12 * d, 6 * d))))
    }
    when (draft) {
        is fr.perso.debitsdoubsloue.digues.geo.Geom.Point -> {
            val o = scr(draft.x, draft.y)
            snap?.let { (sx, sy) -> val s = scr(sx, sy); drawLine(Charte.Turquoise, o, s, 2f * d); drawCircle(Charte.Turquoise, 4f * d, s) }
            drawCircle(Color.Black, 12f * d, o); drawCircle(Charte.Turquoise, 10f * d, o); drawCircle(Color.Black, 3f * d, o)
        }
        is fr.perso.debitsdoubsloue.digues.geo.Geom.Line -> {
            val path = Path(); var i = 0
            while (i < draft.xy.size) { val o = scr(draft.xy[i], draft.xy[i + 1]); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y); i += 2 }
            drawPath(path, Color.Black, style = Stroke(8f * d, cap = StrokeCap.Round)); drawPath(path, Charte.Turquoise, style = Stroke(5f * d, cap = StrokeCap.Round))
        }
        else -> Unit
    }
}

/** Objet le plus proche d'un toucher (en pixels), par ordre de priorité des couches. */
fun hitTest(p: Projector, scene: Scene, x: Float, y: Float, tol: Float): MapFeature? {
    val fp = FastProj(p)
    fun distSeg(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
        val cx = ax + t * dx - px; val cy = ay + t * dy - py
        return kotlin.math.sqrt(cx * cx + cy * cy)
    }
    fun dist(f: MapFeature): Float {
        var best = Float.MAX_VALUE
        f.parts.forEach { part ->
            if (part.size == 2 || f.kind == 0) { best = minOf(best, kotlin.math.hypot(fp.x(part[0]) - x, fp.y(part[1]) - y)); return@forEach }
            var i = 0
            while (i + 3 < part.size) { best = minOf(best, distSeg(x, y, fp.x(part[i]), fp.y(part[i + 1]), fp.x(part[i + 2]), fp.y(part[i + 3]))); i += 2 }
        }
        return best
    }
    fun inside(f: MapFeature): Boolean {
        val ring = f.parts.firstOrNull() ?: return false
        var c = false; var i = 0; var j = ring.size - 2
        while (i < ring.size) {
            val xi = fp.x(ring[i]); val yi = fp.y(ring[i + 1]); val xj = fp.x(ring[j]); val yj = fp.y(ring[j + 1])
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
            j = i; i += 2
        }
        return c
    }
    for (l in listOf(DLayer.DESORDRE, DLayer.SINGULARITE, DLayer.PHOTO, DLayer.BORNE, DLayer.TRONCON, DLayer.DIGUE)) {
        scene.byLayer[l]?.minByOrNull { dist(it) }?.takeIf { dist(it) <= tol }?.let { return it }
    }
    for (l in listOf(DLayer.PARCELLE, DLayer.SYSTEME)) scene.byLayer[l]?.firstOrNull { inside(it) }?.let { return it }
    return null
}
