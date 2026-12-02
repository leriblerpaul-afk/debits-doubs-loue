package fr.perso.debitsdoubsloue.meteo

import kotlin.math.floor

/**
 * Grille régulière en latitude/longitude (WGS84), rangée de l'ouest vers l'est
 * et du nord vers le sud. Valeurs en mm (NaN = pas de donnée).
 */
class Grid(
    val width: Int,
    val height: Int,
    val west: Double,
    val north: Double,
    val dLon: Double,
    val dLat: Double,
    val values: FloatArray,
) {
    val east get() = west + width * dLon
    val south get() = north - height * dLat

    operator fun get(x: Int, y: Int): Float = values[y * width + x]

    /** Valeur de la maille contenant le point (ou null hors grille). */
    fun valueAt(lon: Double, lat: Double): Float? {
        val x = floor((lon - west) / dLon).toInt()
        val y = floor((north - lat) / dLat).toInt()
        if (x !in 0 until width || y !in 0 until height) return null
        return values[y * width + x].takeIf { !it.isNaN() }
    }

    fun sameShape(o: Grid) = width == o.width && height == o.height &&
        kotlin.math.abs(west - o.west) < 1e-6 && kotlin.math.abs(north - o.north) < 1e-6

    fun map(f: (Float) -> Float) = Grid(width, height, west, north, dLon, dLat, FloatArray(values.size) { f(values[it]) })

    fun max(): Float = values.filter { !it.isNaN() }.maxOrNull() ?: 0f

    companion object {
        /** Cumul entre deux champs « cumulés depuis le début du run » : fin − début (jamais négatif). */
        fun difference(end: Grid, start: Grid?): Grid {
            if (start == null) return end.map { if (it.isNaN()) it else maxOf(0f, it) }
            require(end.sameShape(start)) { "grilles incompatibles" }
            return Grid(end.width, end.height, end.west, end.north, end.dLon, end.dLat,
                FloatArray(end.values.size) { i ->
                    val a = end.values[i]; val b = start.values[i]
                    if (a.isNaN() || b.isNaN()) Float.NaN else maxOf(0f, a - b)
                })
        }

        /** Somme de champs sur des pas de temps successifs (cumul). */
        fun sum(grids: List<Grid>): Grid? {
            if (grids.isEmpty()) return null
            val f = grids.first()
            val out = FloatArray(f.values.size)
            for (g in grids) {
                require(g.sameShape(f)) { "grilles incompatibles" }
                for (i in out.indices) out[i] = if (out[i].isNaN() || g.values[i].isNaN()) Float.NaN else out[i] + g.values[i]
            }
            return Grid(f.width, f.height, f.west, f.north, f.dLon, f.dLat, out)
        }
    }
}

/** Unités : kg/m² = mm ; taux kg/m²/s → mm/h. */
object PrecipUnits {
    fun kgm2ToMm(v: Float) = v
    fun rateToMmPerHour(kgm2s: Float) = kgm2s * 3600f
}
