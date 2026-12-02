package fr.perso.debitsdoubsloue.ui.charts

import fr.perso.debitsdoubsloue.util.Time
import java.time.DayOfWeek
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Axe des abscisses : génère les graduations et le libellé d'infobulle. */
interface XAxis {
    fun ticks(min: Double, max: Double): List<Pair<Double, String>>
    fun tooltip(x: Double): String
    /** Plus petite plage zoomable. */
    val minSpan: Double get() = 0.0
}

/** Axe temporel : x en secondes epoch UTC, affiché en heure de Paris. */
class TimeAxis(private val withTime: Boolean = true) : XAxis {
    override val minSpan: Double = if (withTime) 2 * 3600.0 else 10 * 86400.0

    override fun tooltip(x: Double): String {
        val z = Time.paris(x.toLong())
        return if (withTime) z.format(Time.dateTimeFmt) else z.format(Time.dayFmt)
    }

    private enum class Unit { HOUR, DAY, WEEK, MONTH, YEAR }
    private data class Step(val unit: Unit, val n: Int, val seconds: Double)

    private val steps = listOf(
        Step(Unit.HOUR, 1, 3600.0), Step(Unit.HOUR, 3, 3 * 3600.0), Step(Unit.HOUR, 6, 6 * 3600.0),
        Step(Unit.HOUR, 12, 12 * 3600.0), Step(Unit.DAY, 1, 86400.0), Step(Unit.DAY, 2, 2 * 86400.0),
        Step(Unit.WEEK, 1, 7 * 86400.0), Step(Unit.WEEK, 2, 14 * 86400.0), Step(Unit.MONTH, 1, 30.4 * 86400),
        Step(Unit.MONTH, 2, 61.0 * 86400), Step(Unit.MONTH, 3, 91.3 * 86400), Step(Unit.MONTH, 6, 182.6 * 86400),
        Step(Unit.YEAR, 1, 365.25 * 86400), Step(Unit.YEAR, 2, 730.5 * 86400), Step(Unit.YEAR, 5, 1826.0 * 86400),
        Step(Unit.YEAR, 10, 3652.0 * 86400), Step(Unit.YEAR, 20, 7305.0 * 86400), Step(Unit.YEAR, 50, 18262.0 * 86400),
    )

    private val hourFmt = DateTimeFormatter.ofPattern("HH'h'", Locale.FRANCE)
    private val monthFmt = DateTimeFormatter.ofPattern("MMM yy", Locale.FRANCE)
    private val yearFmt = DateTimeFormatter.ofPattern("yyyy", Locale.FRANCE)

    override fun ticks(min: Double, max: Double): List<Pair<Double, String>> {
        val span = max - min
        if (span <= 0) return emptyList()
        val step = steps.firstOrNull { span / it.seconds <= 4.5 } ?: steps.last()
        var z = Instant.ofEpochSecond(min.toLong()).atZone(Time.PARIS)
        z = when (step.unit) {
            Unit.HOUR -> z.truncatedTo(ChronoUnit.HOURS).let { it.withHour(it.hour - it.hour % step.n) }
            Unit.DAY -> z.truncatedTo(ChronoUnit.DAYS)
            Unit.WEEK -> z.truncatedTo(ChronoUnit.DAYS).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            Unit.MONTH -> z.truncatedTo(ChronoUnit.DAYS).withDayOfMonth(1)
                .let { it.withMonth(it.monthValue - (it.monthValue - 1) % step.n) }
            Unit.YEAR -> z.truncatedTo(ChronoUnit.DAYS).withDayOfYear(1)
                .let { it.withYear(it.year - Math.floorMod(it.year, step.n)) }
        }
        val out = ArrayList<Pair<Double, String>>()
        var guard = 0
        while (guard++ < 200) {
            val x = z.toEpochSecond().toDouble()
            if (x > max) break
            if (x >= min) {
                val label = when (step.unit) {
                    Unit.HOUR -> if (z.hour == 0) z.format(Time.dayShortFmt) else z.format(hourFmt)
                    Unit.DAY, Unit.WEEK -> z.format(Time.dayShortFmt)
                    Unit.MONTH -> z.format(monthFmt)
                    Unit.YEAR -> z.format(yearFmt)
                }
                out += x to label
            }
            z = when (step.unit) {
                Unit.HOUR -> z.plusHours(step.n.toLong())
                Unit.DAY -> z.plusDays(step.n.toLong())
                Unit.WEEK -> z.plusWeeks(step.n.toLong())
                Unit.MONTH -> z.plusMonths(step.n.toLong())
                Unit.YEAR -> z.plusYears(step.n.toLong())
            }
        }
        return out
    }
}

/** Axe linéaire simple (ex. pourcentage du temps pour les débits classés). */
class LinearAxis(
    private val label: (Double) -> String,
    private val tooltipLabel: (Double) -> String = label,
) : XAxis {
    override fun ticks(min: Double, max: Double) = niceTicks(min, max, 5).map { it to label(it) }
    override fun tooltip(x: Double) = tooltipLabel(x)
}

fun niceTicks(min: Double, max: Double, target: Int): List<Double> {
    val range = max - min
    if (range <= 0 || range.isNaN()) return listOf(min)
    val rough = range / target
    val mag = 10.0.pow(floor(log10(rough)))
    val norm = rough / mag
    val step = (if (norm < 1.5) 1.0 else if (norm < 3) 2.0 else if (norm < 7) 5.0 else 10.0) * mag
    val out = ArrayList<Double>()
    var v = ceil(min / step) * step
    while (v <= max + step * 1e-6 && out.size < 50) {
        out += if (kotlin.math.abs(v) < step * 1e-9) 0.0 else v
        v += step
    }
    return out
}

/** Graduations logarithmiques (1, 2, 5 × 10^k). */
fun logTicks(min: Double, max: Double): List<Double> {
    if (min <= 0 || max <= min) return listOf(min)
    val out = ArrayList<Double>()
    val decades = log10(max) - log10(min)
    val mult = if (decades > 3) listOf(1.0) else listOf(1.0, 2.0, 5.0)
    var k = floor(log10(min)).toInt()
    while (10.0.pow(k) <= max * 1.0001 && out.size < 40) {
        for (m in mult) {
            val v = m * 10.0.pow(k)
            if (v in min..max) out += v
        }
        k++
    }
    return out
}
