package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.stats.DailyValue
import fr.perso.debitsdoubsloue.stats.Distributions
import fr.perso.debitsdoubsloue.stats.FlowState
import fr.perso.debitsdoubsloue.stats.HydroStats
import fr.perso.debitsdoubsloue.stats.RefValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.exp

class HydroStatsTest {
    private val eps = 1e-3

    private fun year(y: Int, value: (LocalDate) -> Double): List<DailyValue> {
        val out = mutableListOf<DailyValue>()
        var d = LocalDate.of(y, 1, 1)
        while (d.year == y) { out += DailyValue(d, value(d)); d = d.plusDays(1) }
        return out
    }

    @Test fun normalQuantiles() {
        assertEquals(-0.841621, Distributions.normalInv(0.2), 1e-5)
        assertEquals(1.959964, Distributions.normalInv(0.975), 1e-5)
        assertEquals(0.0, Distributions.normalInv(0.5), 1e-9)
        assertEquals(-2.326348, Distributions.normalInv(0.01), 1e-5)
    }

    @Test fun gumbelLMoments() {
        val g = Distributions.fitGumbel(listOf(50.0, 10.0, 30.0, 20.0, 40.0))!!
        assertEquals(10 / kotlin.math.ln(2.0), g.alpha, eps)       // 14,427
        assertEquals(30 - 0.5772156649 * g.alpha, g.u, eps)          // 21,672
        assertEquals(26.960, g.quantile(2), eps)
        assertEquals(g.u + g.alpha * 2.250367, g.quantile(10), eps)
    }

    @Test fun logNormalLowFlows() {
        val fit = Distributions.fitLogNormal((0..4).map { exp(it.toDouble()) })!!
        assertEquals(2.0, fit.mu, 1e-9)
        assertEquals(exp(2.0), fit.lowFlow(2), eps)
        assertEquals(exp(2.0 - 0.841621 * kotlin.math.sqrt(2.5)), fit.lowFlow(5), eps)
    }

    @Test fun vcnUsesConsecutiveDaysOnly() {
        val d0 = LocalDate.of(2020, 7, 1)
        val v = listOf(5.0, 4.0, 3.0, 2.0, 1.0, 1.0, 1.0, 2.0, 3.0, 4.0)
            .mapIndexed { i, x -> DailyValue(d0.plusDays(i.toLong()), x) }
        assertEquals(1.0, HydroStats.vcn(v, 3)!!, eps)
        assertEquals(2.6, HydroStats.vcn(v, 10)!!, eps)
        // Un trou casse les fenêtres : [1, (trou), 1, 1] ne donne qu'une fenêtre de 2 → pas de VCN3
        val gap = listOf(DailyValue(d0, 1.0), DailyValue(d0.plusDays(2), 1.0), DailyValue(d0.plusDays(3), 1.0))
        assertNull(HydroStats.vcn(gap, 3))
    }

    @Test fun incompleteYearsAreExcluded() {
        val full = year(2001) { 2.0 }
        val almost = year(2002) { 4.0 }.filterIndexed { i, _ -> i % 12 != 0 }   // ~8 % manquant
        val sparse = year(2003) { 100.0 }.filterIndexed { i, _ -> i % 5 != 0 }  // 20 % manquant
        val years = HydroStats.completeYears(full + almost + sparse)
        assertEquals(setOf(2001, 2002), years.keys)
        val s = HydroStats.discharge(full + almost + sparse)
        assertEquals(3.0, s.module!!, eps)
        assertEquals("2001–2002, 2 ans", s.period.label)
    }

    @Test fun currentYearIsNeverComplete() {
        val y = LocalDate.now().year
        val data = year(y - 1) { 1.0 } + year(y) { 5.0 }
        assertEquals(setOf(y - 1), HydroStats.completeYears(data).keys)
    }

    @Test fun monthlyMeansAndQmna() {
        // Débit = numéro du mois → QMNA = 1 (janvier) chaque année, module mensuel de juillet = 7
        val data = (2000..2009).flatMap { y -> year(y) { it.monthValue.toDouble() } }
        val s = HydroStats.discharge(data)
        assertEquals(7.0, s.monthlyMeans[6]!!, eps)
        assertEquals(1.0, s.lowFlow!!.qmna5!!, eps)
        assertEquals(10, s.lowFlow!!.period.years)
        assertEquals(1.0, s.lowFlow!!.vcn10.first { it.period == 2 }.value, eps)
    }

    @Test fun floodQuantilesAndExtrapolationFlag() {
        val data = (2000..2009).flatMap { y -> year(y) { if (it.dayOfYear == 30) 100.0 + y - 2000 else 1.0 } }
        val s = HydroStats.discharge(data)
        val f = s.floodDaily!!
        assertEquals(10, f.annualMax.size)
        assertEquals(100.0, f.annualMax[2000]!!, eps)
        val q2 = f.quantiles.first { it.period == 2 }
        val q50 = f.quantiles.first { it.period == 50 }
        assertTrue(q2.value in 100.0..109.0)
        assertTrue(q50.value > q2.value)
        assertFalse(q2.extrapolated)
        assertTrue(q50.extrapolated)               // 50 > 2 × 10 ans
        assertNotNull(q2.low); assertTrue(q2.low!! < q2.value && q2.high!! > q2.value)
    }

    @Test fun flowDurationAndExceedance() {
        val d = HydroStats.duration((1..100).map { it.toDouble() })!!
        assertEquals(50.5, d.table.first { it.first == 50 }.second, eps)
        assertEquals(90.1, d.table.first { it.first == 10 }.second, eps)
        assertEquals(0.5, HydroStats.exceedance(listOf(1.0, 2.0, 3.0, 4.0), 2.5), eps)
    }

    @Test fun seasonalSituation() {
        val data = (2000..2004).flatMap { y -> year(y) { if (it.monthValue in 6..8) 1.0 else 10.0 } }
        val s = HydroStats.situation(data, 5.0, LocalDate.of(2025, 7, 15), module = 2.5)
        assertEquals(0.0, s.exceedanceSeason!!, eps)      // en été, 5 m³/s n'est jamais dépassé
        assertTrue(s.exceedanceGlobal > 0.7)
        assertEquals(2.0, s.ratioToModule!!, eps)
    }

    @Test fun stateClassification() {
        val ref = RefValues(module = 10.0, qmna5 = 1.0, q2 = 100.0, q5 = null, q10 = null, q75 = 3.0, q10pct = 25.0)
        assertEquals(FlowState.BELOW_QMNA5, HydroStats.classify(0.5, ref))
        assertEquals(FlowState.LOW, HydroStats.classify(2.0, ref))
        assertEquals(FlowState.NORMAL, HydroStats.classify(10.0, ref))
        assertEquals(FlowState.HIGH, HydroStats.classify(50.0, ref))
        assertEquals(FlowState.FLOOD, HydroStats.classify(150.0, ref))
        assertNull(HydroStats.classify(10.0, RefValues(null, null, null, null, null, null, null)))
    }

    @Test fun heightStats() {
        val data = (2010..2012).flatMap { y -> year(y) { if (it.dayOfYear == 40) 3.0 + (y - 2010) else 1.0 } }
        val h = HydroStats.height(data)
        assertEquals(3, h.period.years)
        assertEquals(5.0, h.maxValue!!, eps)
        assertEquals("2012-02-09", h.maxDate)
        assertEquals(4.0, h.meanAnnualMax!!, eps)
    }
}
