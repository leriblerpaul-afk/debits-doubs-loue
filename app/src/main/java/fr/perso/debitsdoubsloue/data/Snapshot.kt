package fr.perso.debitsdoubsloue.data

import fr.perso.debitsdoubsloue.data.model.StationDef
import fr.perso.debitsdoubsloue.stats.FlowState
import fr.perso.debitsdoubsloue.stats.HydroStats
import kotlin.math.abs

enum class Trend(val label: String) { UP("en hausse"), STABLE("stable"), DOWN("en baisse") }

/** Résumé d'une station pour l'accueil et l'en-tête de la fiche. */
data class Snapshot(
    val station: StationDef,
    val q: Point?,
    val h: Point?,
    val trend: Trend?,
    /** Série 48 h de la grandeur principale (Q, ou H pour une station de hauteur). */
    val spark: List<Point>,
    val state: FlowState?,
)

object Trends {
    /** Valeur la plus proche de [t] (à ±20 min près). */
    private fun valueAt(series: List<Point>, t: Long): Double? =
        series.minByOrNull { abs(it.t - t) }?.takeIf { abs(it.t - t) <= 1200 }?.v

    /**
     * Tendance d'après l'évolution sur 1 h puis 3 h.
     * Débit : seuils relatifs 2 % (1 h) / 4 % (3 h). Hauteur : 1 cm (1 h) / 2 cm (3 h).
     */
    fun compute(series: List<Point>, isDischarge: Boolean): Trend? {
        val last = series.maxByOrNull { it.t } ?: return null
        val v1 = valueAt(series, last.t - 3600)
        val v3 = valueAt(series, last.t - 3 * 3600)
        if (v1 == null && v3 == null) return null
        fun change(ref: Double?): Double? = ref?.let {
            if (isDischarge) (last.v - it) / maxOf(abs(it), 0.001) else last.v - it
        }
        val (th1, th3) = if (isDischarge) 0.02 to 0.04 else 0.01 to 0.02
        val c1 = change(v1)
        val c3 = change(v3)
        return when {
            c1 != null && abs(c1) > th1 -> if (c1 > 0) Trend.UP else Trend.DOWN
            c3 != null && abs(c3) > th3 -> if (c3 > 0) Trend.UP else Trend.DOWN
            else -> Trend.STABLE
        }
    }
}

suspend fun HydroRepository.snapshot(st: StationDef, nowSec: Long = System.currentTimeMillis() / 1000): Snapshot {
    val from = nowSec - 48 * 3600
    val qSeries = if (st.hasDischarge) series(st.codeStation, "Q", from) else emptyList()
    val hSeries = series(st.codeStation, "H", from)
    val main = if (st.hasDischarge && qSeries.isNotEmpty()) qSeries else hSeries
    val q = qSeries.lastOrNull()
    val stats = (cachedStats(st.codeStation) as? StationStats.Discharge)?.stats
    val official = official(st.codeStation)
    val state = q?.let { HydroStats.classify(it.v, HydroRepository.refValues(stats, official)) }
    return Snapshot(
        station = st,
        q = q,
        h = hSeries.lastOrNull(),
        trend = Trends.compute(main, isDischarge = main === qSeries && qSeries.isNotEmpty()),
        spark = main,
        state = if (stats != null || official != null) state else null,
    )
}
