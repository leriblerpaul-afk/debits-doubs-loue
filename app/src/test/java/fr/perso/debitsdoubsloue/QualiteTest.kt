package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.qualite.BioIndices
import fr.perso.debitsdoubsloue.qualite.BioValue
import fr.perso.debitsdoubsloue.qualite.Classe
import fr.perso.debitsdoubsloue.qualite.Groups
import fr.perso.debitsdoubsloue.qualite.PcValue
import fr.perso.debitsdoubsloue.qualite.QStation
import fr.perso.debitsdoubsloue.qualite.SeqEau
import fr.perso.debitsdoubsloue.qualite.Synthese
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Classes de qualité (SEQ-Eau v2, indices biologiques) et synthèses par station. */
class QualiteTest {
    private fun p(code: String) = SeqEau.byCode.getValue(code)

    @Test fun grilleSeqEau() {
        // nitrates 2 / 10 / 25 / 50 mg/L
        assertEquals(Classe.TRES_BON, SeqEau.classe(p("1340"), 2.0))
        assertEquals(Classe.BON, SeqEau.classe(p("1340"), 8.0))
        assertEquals(Classe.MOYEN, SeqEau.classe(p("1340"), 25.0))
        assertEquals(Classe.MEDIOCRE, SeqEau.classe(p("1340"), 30.0))
        assertEquals(Classe.MAUVAIS, SeqEau.classe(p("1340"), 60.0))
        // oxygène dissous : décroissant 8 / 6 / 4 / 3
        assertEquals(Classe.TRES_BON, SeqEau.classe(p("1311"), 9.5))
        assertEquals(Classe.BON, SeqEau.classe(p("1311"), 7.0))
        assertEquals(Classe.MAUVAIS, SeqEau.classe(p("1311"), 2.5))
        // phosphore total 0,05 / 0,2 / 0,5 / 1
        assertEquals(Classe.BON, SeqEau.classe(p("1350"), 0.12))
        // pH : la plus défavorable des deux côtés (8,2 / 9 / 9,5 / 10 et 6,5 / 6 / 5,5 / 4,5)
        assertEquals(Classe.TRES_BON, SeqEau.classe(p("1302"), 7.8))
        assertEquals(Classe.BON, SeqEau.classe(p("1302"), 8.6))
        assertEquals(Classe.MOYEN, SeqEau.classe(p("1302"), 5.8))
        // conductivité : pas de classe
        assertNull(SeqEau.classe(p("1303"), 400.0))
    }

    @Test fun percentile90() {
        // moins de 10 mesures : la plus défavorable
        assertEquals(30.0, SeqEau.retained(p("1340"), listOf(5.0, 30.0, 8.0))!!, 0.0)
        assertEquals(5.0, SeqEau.retained(p("1311"), listOf(9.0, 5.0, 8.0))!!, 0.0)
        // 10 mesures ou plus : 90e percentile (10e pour l'oxygène)
        val v = (1..20).map { it.toDouble() }
        assertEquals(18.0, SeqEau.retained(p("1340"), v)!!, 0.0)
        assertEquals(2.0, SeqEau.retained(p("1311"), v)!!, 0.0)
        assertEquals(Classe.MEDIOCRE, SeqEau.classePeriode(p("1340"), v + listOf(30.0, 31.0, 32.0, 33.0)))
    }

    @Test fun syntheseParAlteration() {
        val values = listOf(
            PcValue("1340", "2023-03-01", 8.0), PcValue("1340", "2024-03-01", 30.0),
            PcValue("1350", "2023-03-01", 0.6), PcValue("1433", "2023-03-01", 0.05),
            PcValue("1303", "2024-03-01", 420.0),
        )
        val s = Synthese.pc(values)
        assertEquals(listOf(2023, 2024), s.years)
        val alt = s.alterations.toMap()
        assertEquals(Classe.BON, alt["Nitrates"]!![2023]); assertEquals(Classe.MEDIOCRE, alt["Nitrates"]!![2024])
        // matières phosphorées : la plus défavorable (Ptot médiocre, PO4 très bon)
        assertEquals(Classe.MEDIOCRE, alt["Matières phosphorées"]!![2023])
        assertNull(alt["Matières phosphorées"]!![2024])
        // la conductivité est affichée sans classe, sans altération colorée
        assertEquals(null, alt["Minéralisation"])
        assertEquals(30.0, s.params.first { it.param.code == "1340" }.last!!.v, 0.0)
    }

    @Test fun indicesBiologiques() {
        assertEquals(Classe.TRES_BON, BioIndices.classe("7613", 0.70))
        assertEquals(Classe.BON, BioIndices.classe("7613", 0.50))
        assertEquals(Classe.MOYEN, BioIndices.classe("7613", 0.30))
        assertEquals(Classe.MEDIOCRE, BioIndices.classe("7613", 0.15))
        assertEquals(Classe.MAUVAIS, BioIndices.classe("7613", 0.10))
        assertEquals(Classe.BON, BioIndices.classe("5910", 15.0))
        assertEquals(Classe.TRES_BON, BioIndices.classe("5856", 17.0))
        assertEquals("Trophie faible", BioIndices.libelle("2928", BioIndices.classe("2928", 13.0)!!))
        assertEquals(Classe.MOYEN, BioIndices.classeIpr(3))
        assertNull(BioIndices.classeIpr(null))
        val rows = Synthese.bio(listOf(BioValue("7613", "2022-08-01", 0.5), BioValue("5910", "2022-08-01", 14.0), BioValue("7613", "2024-08-01", 0.6)))
        assertEquals(listOf("2024-08-01", "2022-08-01"), rows.map { it.date })
        assertEquals(14.0, rows[1].values["5910"]!!, 0.0)
    }

    @Test fun nomsEtGroupes() {
        assertEquals("Loue à Ornans", QStation.prettify("LOUE A ORNANS"))
        assertEquals("Ruisseau de Norvaux à Amancey 1", QStation.prettify("RUISSEAU DE NORVAUX A AMANCEY 1"))
        assertEquals("Doubs à Besançon-Chalezeule", QStation.prettify("DOUBS A BESANÇON-CHALEZEULE"))
        assertEquals("Éphémères", Groups.of(listOf("Baetis", "Baetidae", "Ephemeroptera", "Insecta")))
        assertEquals("Gammares (amphipodes)", Groups.of(listOf("Gammarus", "Gammaridae", "Amphipoda", "Malacostraca")))
    }
}
