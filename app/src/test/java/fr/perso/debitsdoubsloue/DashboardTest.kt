package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.data.Trend
import fr.perso.debitsdoubsloue.meteo.Grid
import fr.perso.debitsdoubsloue.ui.publicdata.Summaries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Résumés du tableau de bord « Données publiques ». */
class DashboardTest {
    @Test fun rivieres() {
        val r = Summaries.rivers(listOf(
            Summaries.River("A", Trend.UP, 30.0, 10.0), Summaries.River("B", Trend.DOWN, 5.0, 1.0),
            Summaries.River("C", Trend.STABLE, null, 4.0), Summaries.River("D", Trend.UP, 2.0, null),
        ))
        assertEquals(2, r.up); assertEquals(1, r.down); assertEquals(1, r.stable)
        assertEquals("B", r.topName); assertEquals(5.0, r.topRatio!!, 1e-9)
        assertNull(Summaries.rivers(emptyList()).topName)
    }

    @Test fun nappes() {
        val n = Summaries.nappes(listOf(0.10, 0.05, -0.01, null), listOf("Basse", "Basse", "Normale", null))
        assertEquals(2, n.up); assertEquals(0, n.down); assertEquals(1, n.stable)
        assertEquals("plutôt en hausse", n.general); assertEquals("Basse", n.dominant)
        assertEquals("pas encore de mesures", Summaries.nappes(emptyList(), emptyList()).general)
    }

    @Test fun vigilance() {
        assertEquals(1, Summaries.vigiMax(emptyList()))
        assertEquals(3, Summaries.vigiMax(listOf(1, 3, 2)))
    }

    @Test fun pluieSurLeSecteur() {
        // grille 4 × 4 de 1° ; secteur = carré de 2 × 2 mailles au centre
        val g = Grid(4, 4, 0.0, 4.0, 1.0, 1.0, FloatArray(16) { i -> if (i == 5) 10f else if (i == 10) 2f else 0f })
        val ring = listOf(listOf(1.0, 1.0), listOf(3.0, 1.0), listOf(3.0, 3.0), listOf(1.0, 3.0), listOf(1.0, 1.0))
        val r = Summaries.rainOver(g, listOf(ring))!!
        assertEquals(4, r.cells); assertEquals(3.0, r.mean, 1e-9); assertEquals(10.0, r.max, 1e-9)
        assertNull(Summaries.rainOver(g, emptyList()))
    }
}
