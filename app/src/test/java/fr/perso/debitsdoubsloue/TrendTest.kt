package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.data.Point
import fr.perso.debitsdoubsloue.data.Trend
import fr.perso.debitsdoubsloue.data.Trends
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrendTest {
    private fun series(f: (Int) -> Double) = (0..36).map { Point(it * 600L, f(it)) } // 6 h au pas de 10 min

    @Test fun dischargeTrend() {
        assertEquals(Trend.UP, Trends.compute(series { 10.0 + it * 0.1 }, true))
        assertEquals(Trend.DOWN, Trends.compute(series { 20.0 - it * 0.2 }, true))
        assertEquals(Trend.STABLE, Trends.compute(series { 10.0 + (it % 2) * 0.01 }, true))
    }

    @Test fun heightTrendUsesAbsoluteThresholds() {
        assertEquals(Trend.UP, Trends.compute(series { 1.0 + it * 0.003 }, false))   // +1,8 cm/h
        assertEquals(Trend.STABLE, Trends.compute(series { 1.0 + it * 0.0005 }, false))
    }

    @Test fun noTrendWithoutHistory() {
        assertNull(Trends.compute(listOf(Point(0, 1.0)), true))
    }
}
