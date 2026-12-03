package fr.perso.debitsdoubsloue.digues.geo

import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Référencement linéaire d'un point sur un tronçon (polyligne en Lambert-93, mètres).
 * PR = distance curviligne depuis l'origine du tronçon (premier sommet).
 */
object LinearRef {
    data class Projection(
        /** Distance depuis l'origine du tronçon, en mètres. */
        val pr: Double,
        /** Distance du point à la ligne, en mètres. */
        val distance: Double,
        /** +1 si le point est à gauche de la ligne (dans le sens de numérisation), -1 à droite, 0 dessus. */
        val side: Int,
        val x: Double,
        val y: Double,
    )

    fun length(xy: DoubleArray): Double {
        var l = 0.0
        var i = 2
        while (i < xy.size) { l += hypot(xy[i] - xy[i - 2], xy[i + 1] - xy[i - 1]); i += 2 }
        return l
    }

    fun project(xy: DoubleArray, px: Double, py: Double): Projection {
        var best = Double.MAX_VALUE
        var bestPr = 0.0; var bx = xy[0]; var by = xy[1]; var side = 0
        var acc = 0.0
        var i = 2
        while (i < xy.size) {
            val ax = xy[i - 2]; val ay = xy[i - 1]; val cx = xy[i]; val cy = xy[i + 1]
            val dx = cx - ax; val dy = cy - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
            val qx = ax + t * dx; val qy = ay + t * dy
            val d = hypot(px - qx, py - qy)
            if (d < best) {
                best = d; bx = qx; by = qy
                bestPr = acc + t * sqrt(len2)
                val cross = dx * (py - ay) - dy * (px - ax)
                side = if (d < 1e-9) 0 else if (cross > 0) 1 else -1
            }
            acc += sqrt(len2)
            i += 2
        }
        return Projection(bestPr, best, side, bx, by)
    }

    /** Point situé au PR donné le long de la ligne. */
    fun pointAt(xy: DoubleArray, pr: Double): DoubleArray {
        var acc = 0.0
        var i = 2
        while (i < xy.size) {
            val seg = hypot(xy[i] - xy[i - 2], xy[i + 1] - xy[i - 1])
            if (acc + seg >= pr && seg > 0) {
                val t = (pr - acc) / seg
                return doubleArrayOf(xy[i - 2] + t * (xy[i] - xy[i - 2]), xy[i - 1] + t * (xy[i + 1] - xy[i - 1]))
            }
            acc += seg
            i += 2
        }
        return doubleArrayOf(xy[xy.size - 2], xy[xy.size - 1])
    }

    data class BorneRef(val borneIndex: Int, val aval: Boolean, val distance: Double)

    /**
     * Repérage SIRS « borne + distance » : borne de référence = la plus proche en amont (PR inférieur ou égal),
     * à défaut la première borne en aval. [bornePrs] = PR des bornes du tronçon.
     * aval = true si le point est en aval de la borne (comme le champ SIRS « borne_debut_aval »).
     */
    fun borneRef(bornePrs: List<Double>, pr: Double): BorneRef? {
        if (bornePrs.isEmpty()) return null
        val before = bornePrs.withIndex().filter { it.value <= pr }.maxByOrNull { it.value }
        return if (before != null) BorneRef(before.index, true, pr - before.value)
        else bornePrs.withIndex().minBy { it.value }.let { BorneRef(it.index, false, it.value - pr) }
    }
}
