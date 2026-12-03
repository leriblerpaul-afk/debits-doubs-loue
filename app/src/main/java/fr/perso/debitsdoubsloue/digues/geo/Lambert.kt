package fr.perso.debitsdoubsloue.digues.geo

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.abs
import kotlin.math.cos

/**
 * Projection conique conforme de Lambert sécante (ellipsoïde GRS80, RGF93 ≈ WGS84 à quelques cm près).
 * Couvre Lambert-93 (EPSG:2154) et les coniques conformes CC42 à CC50 (EPSG:3942 à 3950).
 */
class LambertConic(
    lat0: Double, lat1: Double, lat2: Double, private val lon0: Double,
    private val x0: Double, private val y0: Double,
) {
    private val a = 6378137.0
    private val e: Double = sqrt(1 - (1 - 1 / 298.257222101).let { it * it })
    private val n: Double
    private val c: Double
    private val ys: Double

    private fun isoLat(phi: Double) = ln(tan(PI / 4 + phi / 2) * ((1 - e * sin(phi)) / (1 + e * sin(phi))).pow(e / 2))
    private fun bigN(phi: Double) = a / sqrt(1 - e * e * sin(phi) * sin(phi))

    init {
        val p0 = Math.toRadians(lat0); val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        n = ln((bigN(p2) * cos(p2)) / (bigN(p1) * cos(p1))) / (isoLat(p1) - isoLat(p2))
        c = bigN(p1) * cos(p1) / n * exp(n * isoLat(p1))
        ys = y0 + c * exp(-n * isoLat(p0))
    }

    /** (lon, lat) en degrés → (x, y) en mètres. */
    fun project(lon: Double, lat: Double): DoubleArray {
        val l = isoLat(Math.toRadians(lat))
        val r = c * exp(-n * l)
        val g = n * Math.toRadians(lon - lon0)
        return doubleArrayOf(x0 + r * sin(g), ys - r * cos(g))
    }

    /** (x, y) en mètres → (lon, lat) en degrés. */
    fun unproject(x: Double, y: Double): DoubleArray {
        val dx = x - x0; val dy = ys - y
        val r = sqrt(dx * dx + dy * dy)
        val g = atan2(dx, dy)
        val l = -ln(abs(r / c)) / n
        var phi = 2 * atan(exp(l)) - PI / 2
        repeat(12) {
            val es = e * sin(phi)
            phi = 2 * atan(((1 + es) / (1 - es)).pow(e / 2) * exp(l)) - PI / 2
        }
        return doubleArrayOf(lon0 + Math.toDegrees(g / n), Math.toDegrees(phi))
    }
}

/** Systèmes de coordonnées gérés à l'import. Stockage interne : Lambert-93. */
object Crs {
    const val L93 = 2154
    const val WGS84 = 4326
    val lambert93 = LambertConic(46.5, 49.0, 44.0, 3.0, 700000.0, 6600000.0)
    private val cc = HashMap<Int, LambertConic>()

    fun supported(epsg: Int) = epsg == L93 || epsg == WGS84 || epsg in 3942..3950

    private fun conic(epsg: Int): LambertConic = if (epsg == L93) lambert93 else cc.getOrPut(epsg) {
        val zone = (epsg - 3900).toDouble() // 42 à 50
        LambertConic(zone, zone - 0.75, zone + 0.75, 3.0, 1700000.0, (zone - 41) * 1_000_000 + 200000.0)
    }

    /** Convertit des coordonnées de [epsg] vers Lambert-93 (sur place, tableau x0,y0,x1,y1…). */
    fun toL93(epsg: Int, xy: DoubleArray): DoubleArray {
        if (epsg == L93) return xy
        val out = DoubleArray(xy.size)
        var i = 0
        while (i < xy.size) {
            val ll = if (epsg == WGS84) doubleArrayOf(xy[i], xy[i + 1]) else conic(epsg).unproject(xy[i], xy[i + 1])
            val p = lambert93.project(ll[0], ll[1])
            out[i] = p[0]; out[i + 1] = p[1]
            i += 2
        }
        return out
    }

    /** Devine le code EPSG d'après le texte WKT d'un fichier .prj. */
    fun fromWkt(wkt: String): Int? {
        val w = wkt.uppercase().replace(" ", "_")
        Regex("AUTHORITY\\[\"EPSG\",\"(\\d+)\"]]\\s*$").find(wkt.uppercase().trim())?.groupValues?.get(1)?.toIntOrNull()?.let { if (supported(it)) return it }
        return when {
            "LAMBERT_93" in w || "RGF93_LAMBERT_93" in w || "RGF_1993_LAMBERT_93" in w || "RGF93_V1_LAMBERT-93" in w || "LAMBERT-93" in w -> L93
            Regex("CC_?(4[2-9]|50)").find(w) != null && "PROJCS" in w -> 3900 + Regex("CC_?(4[2-9]|50)").find(w)!!.groupValues[1].toInt()
            w.startsWith("GEOGCS") && ("WGS_84" in w || "WGS_1984" in w || "RGF" in w || "ETRS" in w) -> WGS84
            else -> null
        }
    }
}

/** Mercator sphérique normalisé (0..1) pour l'affichage carte, calculé une fois par sommet. */
object Merc {
    fun x(lon: Double) = (lon + 180.0) / 360.0
    fun y(lat: Double): Double {
        val s = sin(Math.toRadians(lat))
        return 0.5 - ln((1 + s) / (1 - s)) / (4 * PI)
    }
    fun lon(x: Double) = x * 360.0 - 180.0
    fun lat(y: Double) = Math.toDegrees(atan(kotlin.math.sinh(PI * (1 - 2 * y))))

    /** Lambert-93 → Mercator normalisé, pour un tableau x0,y0,x1,y1… */
    fun fromL93(xy: DoubleArray): FloatArray {
        val out = FloatArray(xy.size)
        var i = 0
        while (i < xy.size) {
            val ll = Crs.lambert93.unproject(xy[i], xy[i + 1])
            out[i] = x(ll[0]).toFloat(); out[i + 1] = y(ll[1]).toFloat()
            i += 2
        }
        return out
    }
}
