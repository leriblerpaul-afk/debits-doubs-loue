package fr.perso.debitsdoubsloue.ui.publicdata

import fr.perso.debitsdoubsloue.data.Trend
import fr.perso.debitsdoubsloue.meteo.Grid

/** Résumés du tableau de bord « Données publiques » (calculs purs, testés). */
object Summaries {
    data class River(val name: String, val trend: Trend?, val q: Double?, val module: Double?)
    data class RiverSummary(val up: Int, val down: Int, val stable: Int, val topName: String?, val topRatio: Double?)

    fun rivers(list: List<River>): RiverSummary {
        val top = list.filter { it.q != null && it.module != null && it.module > 0 }.maxByOrNull { it.q!! / it.module!! }
        return RiverSummary(
            list.count { it.trend == Trend.UP }, list.count { it.trend == Trend.DOWN }, list.count { it.trend == Trend.STABLE },
            top?.name, top?.let { it.q!! / it.module!! },
        )
    }

    data class NappeSummary(val up: Int, val down: Int, val stable: Int, val dominant: String?) {
        /** Tendance générale en une phrase courte. */
        val general: String get() = when {
            up + down + stable == 0 -> "pas encore de mesures"
            up > down && up >= stable -> "plutôt en hausse"
            down > up && down >= stable -> "plutôt en baisse"
            else -> "plutôt stable"
        }
    }

    /** [changes7d] = variation sur 7 jours (m) ; seuil ±2 cm. [classes] = libellés des classes BRGM. */
    fun nappes(changes7d: List<Double?>, classes: List<String?>, threshold: Double = 0.02): NappeSummary {
        val c = changes7d.filterNotNull()
        return NappeSummary(
            c.count { it > threshold }, c.count { it < -threshold }, c.count { kotlin.math.abs(it) <= threshold },
            classes.filterNotNull().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
        )
    }

    /** Couleur de vigilance la plus élevée (1 vert … 4 rouge) sur nos tronçons. */
    fun vigiMax(levels: Collection<Int>): Int = levels.maxOrNull()?.coerceIn(1, 4) ?: 1

    data class Rain(val mean: Double, val max: Double, val cells: Int)

    /** Pluie moyenne et maximale (mm) sur les mailles de la grille situées dans le secteur (anneaux lon/lat). */
    fun rainOver(g: Grid, rings: List<List<List<Double>>>): Rain? {
        if (rings.isEmpty()) return null
        val w = rings.minOf { r -> r.minOf { it[0] } }; val e = rings.maxOf { r -> r.maxOf { it[0] } }
        val s = rings.minOf { r -> r.minOf { it[1] } }; val n = rings.maxOf { r -> r.maxOf { it[1] } }
        var sum = 0.0; var max = 0.0; var cells = 0
        for (y in 0 until g.height) {
            val lat = g.north - (y + 0.5) * g.dLat
            if (lat < s || lat > n) continue
            for (x in 0 until g.width) {
                val lon = g.west + (x + 0.5) * g.dLon
                if (lon < w || lon > e) continue
                val v = g[x, y]
                if (v.isNaN() || !inside(rings, lon, lat)) continue
                sum += v; max = maxOf(max, v.toDouble()); cells++
            }
        }
        return if (cells == 0) null else Rain(sum / cells, max, cells)
    }

    /** Point dans un ensemble d'anneaux (règle pair-impair). */
    fun inside(rings: List<List<List<Double>>>, lon: Double, lat: Double): Boolean {
        var c = false
        for (r in rings) {
            var j = r.size - 1
            for (i in r.indices) {
                val xi = r[i][0]; val yi = r[i][1]; val xj = r[j][0]; val yj = r[j][1]
                if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) c = !c
                j = i
            }
        }
        return c
    }
}
