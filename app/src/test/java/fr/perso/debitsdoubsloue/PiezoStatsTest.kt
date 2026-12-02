package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.stats.DailyValue
import fr.perso.debitsdoubsloue.stats.NappeClass
import fr.perso.debitsdoubsloue.stats.PiezoStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin

class PiezoStatsTest {
    private fun year(y: Int, f: (LocalDate) -> Double): List<DailyValue> {
        val out = mutableListOf<DailyValue>()
        var d = LocalDate.of(y, 1, 1)
        while (d.year == y) { out += DailyValue(d, f(d)); d = d.plusDays(1) }
        return out
    }

    /** Cycle saisonnier : hautes eaux en hiver, basses en fin d'été ; décalage propre à chaque année. */
    private fun level(d: LocalDate, offset: Double) = 100.0 + offset + 1.0 * sin(2 * PI * (d.dayOfYear + 80) / 365.0)

    private val data = (2000..2019).flatMap { y -> year(y) { level(it, (y - 2000) * 0.1) } } // années de plus en plus hautes

    @Test fun dayKeyAlignsLeapYears() {
        assertEquals(61, PiezoStats.dayKey(LocalDate.of(2023, 3, 1)))
        assertEquals(61, PiezoStats.dayKey(LocalDate.of(2024, 3, 1)))
        assertEquals(60, PiezoStats.dayKey(LocalDate.of(2024, 2, 29)))
        assertEquals(366, PiezoStats.dayKey(LocalDate.of(2023, 12, 31)))
        assertEquals(LocalDate.of(2026, 8, 15), PiezoStats.dateOfKey(PiezoStats.dayKey(LocalDate.of(2026, 8, 15)), 2026))
    }

    @Test fun classesFollowBrgmThresholds() {
        assertEquals(NappeClass.TRES_BAS, NappeClass.fromZ(-1.6))
        assertEquals(NappeClass.BAS, NappeClass.fromZ(-1.0))
        assertEquals(NappeClass.MOD_BAS, NappeClass.fromZ(-0.5))
        assertEquals(NappeClass.NORMAL, NappeClass.fromZ(0.0))
        assertEquals(NappeClass.HAUT, NappeClass.fromZ(1.0))
        assertEquals(NappeClass.TRES_HAUT, NappeClass.fromZ(2.0))
        assertEquals(NappeClass.TRES_BAS, NappeClass.fromQuantile(0.05))
        assertEquals(NappeClass.NORMAL, NappeClass.fromQuantile(0.5))
    }

    @Test fun envelopeAndRecords() {
        val s = PiezoStats.compute(data, currentYear = 2020)
        assertEquals(20, s.period.years)
        val env = s.envelope[PiezoStats.dayKey(LocalDate.of(2020, 9, 1)) - 1]
        assertNotNull(env)
        assertTrue(env!!.min < env.q[3] && env.q[3] < env.max)
        // Le record bas appartient à l'année la plus basse (2000), le haut à 2019
        assertEquals(2000, s.recordMin!!.year)
        assertEquals(2019, s.recordMax!!.year)
        assertEquals(2000, s.annualMinima.first().year)
        assertEquals(2.0, s.meanAnnualAmplitude!!, 0.01)
    }

    @Test fun currentLevelSituation() {
        val s = PiezoStats.compute(data, currentYear = 2020)
        val d = LocalDate.of(2020, 9, 1)
        val veryLow = level(d, -0.5)
        val veryHigh = level(d, 2.5)
        val middle = level(d, 0.95)
        assertEquals(NappeClass.TRES_BAS, PiezoStats.classify(veryLow, d, s)!!.first)
        assertEquals(NappeClass.TRES_HAUT, PiezoStats.classify(veryHigh, d, s)!!.first)
        assertEquals(NappeClass.NORMAL, PiezoStats.classify(middle, d, s)!!.first)
    }

    @Test fun monthlyIps() {
        val s = PiezoStats.compute(data, currentYear = 2020)
        val aug = s.monthly[7]!!
        assertEquals(20, aug.years)
        val means = PiezoStats.monthlyMeans(data)
        val z2000 = PiezoStats.ipsZ(means[2000 to 8]!!, aug)!!
        val z2019 = PiezoStats.ipsZ(means[2019 to 8]!!, aug)!!
        assertEquals(NappeClass.TRES_BAS, NappeClass.fromZ(z2000))
        assertEquals(NappeClass.TRES_HAUT, NappeClass.fromZ(z2019))
    }

    @Test fun tooFewYearsGivesNoEnvelope() {
        val s = PiezoStats.compute((2017..2019).flatMap { y -> year(y) { 1.0 } }, currentYear = 2020)
        assertNull(s.envelope[100])
        assertNull(PiezoStats.classify(1.0, LocalDate.of(2020, 4, 10), s))
    }

    @Test fun valueAtSameDate() {
        assertEquals(level(LocalDate.of(2003, 8, 15), 0.3), PiezoStats.valueAt(data, LocalDate.of(2003, 8, 15))!!, 1e-9)
        assertNull(PiezoStats.valueAt(data, LocalDate.of(2021, 8, 15)))
    }
}
