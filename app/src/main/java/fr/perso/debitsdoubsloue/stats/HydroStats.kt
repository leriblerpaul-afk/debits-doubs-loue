package fr.perso.debitsdoubsloue.stats

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.min

/** Valeur journalière (débit en m³/s ou hauteur en m). */
data class DailyValue(val date: LocalDate, val value: Double)

@Serializable
data class StatPeriod(val firstYear: Int, val lastYear: Int, val years: Int) {
    val label: String get() = if (years == 0) "aucune année complète" else "$firstYear–$lastYear, $years an${if (years > 1) "s" else ""}"
}

@Serializable
data class ReturnValue(
    val period: Int,
    val value: Double,
    val low: Double? = null,
    val high: Double? = null,
    val extrapolated: Boolean = false,
)

@Serializable
data class LowFlowStats(
    val period: StatPeriod,
    val qmnaByYear: Map<Int, Double>,
    val qmna2: Double?,
    val qmna5: Double?,
    val vcn3: List<ReturnValue>,
    val vcn10: List<ReturnValue>,
)

@Serializable
data class FloodStats(
    /** "QJXA" (journaliers) ou "QIXA" (instantanés). */
    val kind: String,
    val period: StatPeriod,
    val annualMax: Map<Int, Double>,
    val quantiles: List<ReturnValue>,
)

@Serializable
data class DurationStats(
    /** Paires (pourcentage du temps, valeur dépassée ce pourcentage du temps). */
    val table: List<Pair<Int, Double>>,
    /** Courbe des débits classés : (pourcentage de dépassement, valeur). */
    val curve: List<Pair<Double, Double>>,
    val count: Int,
)

@Serializable
data class DischargeStats(
    val period: StatPeriod,
    val module: Double?,
    /** Débits mensuels moyens interannuels, janvier → décembre. */
    val monthlyMeans: List<Double?>,
    val lowFlow: LowFlowStats?,
    val floodDaily: FloodStats?,
    val floodInstant: FloodStats?,
    val duration: DurationStats?,
    val firstDate: String?,
    val lastDate: String?,
)

@Serializable
data class HeightStats(
    val period: StatPeriod,
    val annualMax: Map<Int, Double>,
    val maxValue: Double?,
    val maxDate: String?,
    val meanAnnualMax: Double?,
    val duration: DurationStats?,
    val firstDate: String?,
    val lastDate: String?,
)

/** Situation du débit actuel par rapport à la chronique. */
data class Situation(
    /** Part du temps où ce débit est dépassé (0–1), toutes saisons. */
    val exceedanceGlobal: Double,
    /** Même chose sur ±15 jours autour de la date du jour. */
    val exceedanceSeason: Double?,
    /** Rapport au module. */
    val ratioToModule: Double?,
)

enum class FlowState(val label: String) {
    BELOW_QMNA5("sous QMNA5"),
    LOW("basses eaux"),
    NORMAL("normal"),
    HIGH("hautes eaux"),
    FLOOD("> crue biennale"),
}

/** Valeurs de référence retenues (officielles en priorité, sinon calculées). */
data class RefValues(
    val module: Double?,
    val qmna5: Double?,
    val q2: Double?,
    val q5: Double?,
    val q10: Double?,
    /** Débit dépassé 75 % du temps (limite des basses eaux). */
    val q75: Double?,
    /** Débit dépassé 10 % du temps (limite des hautes eaux). */
    val q10pct: Double?,
)

object HydroStats {
    const val MAX_MISSING = 0.10
    val RETURN_PERIODS = listOf(2, 5, 10, 20, 50)
    val DURATION_PERCENTS = listOf(10, 25, 50, 75, 90, 95)

    /**
     * Années civiles terminées (avant [currentYear]) avec au plus 10 % de jours manquants
     * (dédoublonnage par date).
     */
    fun completeYears(
        values: List<DailyValue>,
        maxMissing: Double = MAX_MISSING,
        currentYear: Int = LocalDate.now().year,
    ): Map<Int, List<DailyValue>> =
        values.distinctBy { it.date }
            .groupBy { it.date.year }
            .filter { (year, list) ->
                if (year >= currentYear) return@filter false
                val days = if (java.time.Year.isLeap(year.toLong())) 366 else 365
                list.size >= days * (1 - maxMissing)
            }
            .mapValues { (_, l) -> l.sortedBy { it.date } }
            .toSortedMap()

    fun periodOf(years: Collection<Int>): StatPeriod =
        if (years.isEmpty()) StatPeriod(0, 0, 0) else StatPeriod(years.min(), years.max(), years.size)

    /** Moyenne mensuelle si au moins 80 % des jours du mois sont présents. */
    fun monthlyMeansOfYear(year: Int, list: List<DailyValue>): Map<Int, Double> =
        list.groupBy { it.date.monthValue }.mapNotNull { (m, l) ->
            val days = YearMonth.of(year, m).lengthOfMonth()
            if (l.size >= days * 0.8) m to l.map { it.value }.average() else null
        }.toMap()

    /** Minimum annuel des moyennes glissantes sur [window] jours consécutifs. */
    fun vcn(list: List<DailyValue>, window: Int): Double? {
        val sorted = list.sortedBy { it.date }
        var best: Double? = null
        var runStart = 0
        var sum = 0.0
        for (i in sorted.indices) {
            if (i > 0 && sorted[i].date != sorted[i - 1].date.plusDays(1)) {
                runStart = i
                sum = 0.0
            }
            sum += sorted[i].value
            if (i - runStart + 1 > window) sum -= sorted[i - window].value
            if (i - runStart + 1 >= window) {
                val m = sum / window
                best = if (best == null) m else min(best, m)
            }
        }
        return best
    }

    private fun lowReturn(values: List<Double>): List<ReturnValue> {
        val fit = Distributions.fitLogNormal(values) ?: return emptyList()
        return listOf(2, 5).map { ReturnValue(it, fit.lowFlow(it), extrapolated = it > 2 * values.size) }
    }

    fun lowFlow(byYear: Map<Int, List<DailyValue>>): LowFlowStats? {
        if (byYear.isEmpty()) return null
        val qmna = byYear.mapNotNull { (y, l) ->
            val months = monthlyMeansOfYear(y, l)
            if (months.size >= 10) y to months.values.min() else null
        }.toMap().toSortedMap()
        val fit = Distributions.fitLogNormal(qmna.values.toList())
        val vcn3 = byYear.values.mapNotNull { vcn(it, 3) }
        val vcn10 = byYear.values.mapNotNull { vcn(it, 10) }
        return LowFlowStats(
            period = periodOf(qmna.keys),
            qmnaByYear = qmna,
            qmna2 = fit?.lowFlow(2),
            qmna5 = fit?.lowFlow(5),
            vcn3 = lowReturn(vcn3),
            vcn10 = lowReturn(vcn10),
        )
    }

    fun flood(kind: String, byYear: Map<Int, List<DailyValue>>): FloodStats? {
        if (byYear.isEmpty()) return null
        val maxima = byYear.mapValues { (_, l) -> l.maxOf { it.value } }.toSortedMap()
        val fit = Distributions.fitGumbel(maxima.values.toList())
        val n = maxima.size
        val q = fit?.let { g ->
            RETURN_PERIODS.map { t ->
                val v = g.quantile(t)
                val se = g.standardError(t)
                ReturnValue(t, v, (v - 1.96 * se).coerceAtLeast(0.0), v + 1.96 * se, extrapolated = t > 2 * n)
            }
        } ?: emptyList()
        return FloodStats(kind, periodOf(maxima.keys), maxima, q)
    }

    fun duration(values: List<Double>): DurationStats? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val table = DURATION_PERCENTS.map { p -> p to Distributions.quantileSorted(sorted, 1 - p / 100.0) }
        val curve = (0..100).map { p -> p.toDouble() to Distributions.quantileSorted(sorted, 1 - p / 100.0) }
        return DurationStats(table, curve, sorted.size)
    }

    /**
     * Statistiques de débit à partir des débits moyens journaliers (QmnJ, m³/s)
     * et, si disponibles, des débits instantanés maximaux journaliers (QIXnJ, m³/s).
     */
    fun discharge(daily: List<DailyValue>, instantMax: List<DailyValue> = emptyList()): DischargeStats {
        val clean = daily.distinctBy { it.date }.sortedBy { it.date }
        val byYear = completeYears(clean)
        val annualMeans = byYear.values.map { l -> l.map { it.value }.average() }
        val module = if (annualMeans.isEmpty()) null else annualMeans.average()

        val monthly = Array(12) { mutableListOf<Double>() }
        byYear.forEach { (y, l) -> monthlyMeansOfYear(y, l).forEach { (m, v) -> monthly[m - 1] += v } }

        val usedValues = byYear.values.flatten().map { it.value }
        return DischargeStats(
            period = periodOf(byYear.keys),
            module = module,
            monthlyMeans = monthly.map { if (it.isEmpty()) null else it.average() },
            lowFlow = lowFlow(byYear),
            floodDaily = flood("QJXA", byYear),
            floodInstant = flood("QIXA", completeYears(instantMax)),
            duration = duration(usedValues.ifEmpty { clean.map { it.value } }),
            firstDate = clean.firstOrNull()?.date?.toString(),
            lastDate = clean.lastOrNull()?.date?.toString(),
        )
    }

    /** Statistiques simples de hauteur à partir des hauteurs max journalières (HIXnJ, m). */
    fun height(dailyMax: List<DailyValue>): HeightStats {
        val clean = dailyMax.distinctBy { it.date }.sortedBy { it.date }
        val byYear = completeYears(clean)
        val maxima = byYear.mapValues { (_, l) -> l.maxOf { it.value } }.toSortedMap()
        val record = clean.maxByOrNull { it.value }
        return HeightStats(
            period = periodOf(byYear.keys),
            annualMax = maxima,
            maxValue = record?.value,
            maxDate = record?.date?.toString(),
            meanAnnualMax = if (maxima.isEmpty()) null else maxima.values.average(),
            duration = duration(clean.map { it.value }),
            firstDate = clean.firstOrNull()?.date?.toString(),
            lastDate = clean.lastOrNull()?.date?.toString(),
        )
    }

    /** Part des valeurs strictement supérieures à [q]. */
    fun exceedance(values: List<Double>, q: Double): Double =
        if (values.isEmpty()) Double.NaN else values.count { it > q }.toDouble() / values.size

    private fun circularDayDistance(a: Int, b: Int): Int {
        val d = abs(a - b)
        return min(d, 366 - d)
    }

    fun situation(daily: List<DailyValue>, q: Double, today: LocalDate, module: Double?): Situation {
        val all = daily.map { it.value }
        val doy = today.dayOfYear
        val season = daily.filter { circularDayDistance(it.date.dayOfYear, doy) <= 15 }.map { it.value }
        return Situation(
            exceedanceGlobal = exceedance(all, q),
            exceedanceSeason = if (season.size >= 60) exceedance(season, q) else null,
            ratioToModule = module?.takeIf { it > 0 }?.let { q / it },
        )
    }

    fun classify(q: Double, ref: RefValues): FlowState? {
        ref.q2?.let { if (q >= it) return FlowState.FLOOD }
        ref.qmna5?.let { if (q < it) return FlowState.BELOW_QMNA5 }
        ref.q10pct?.let { if (q > it) return FlowState.HIGH }
        ref.q75?.let { if (q < it) return FlowState.LOW }
        return if (ref.q10pct != null || ref.q75 != null) FlowState.NORMAL else null
    }
}
