package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.digues.docs.CachePolicy
import fr.perso.debitsdoubsloue.digues.docs.FileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Documents : titre et type devinés du nom de fichier, politique du cache local. */
class DocumentsLogicTest {
    @Test fun typeEtTitreDuNomDeFichier() {
        assertEquals("VTA", FileNames.guessType("VTA_2024_Annoire_T2.pdf"))
        assertEquals("2024 Annoire T2", FileNames.title("VTA_2024_Annoire_T2.pdf"))
        assertEquals("CONVENTION", FileNames.guessType("CONV-passage-fictif.pdf"))
        assertEquals("Passage-fictif", FileNames.title("CONV-passage-fictif.pdf"))
        assertEquals("VPF", FileNames.guessType("vpf 2025.pdf"))
        assertEquals("ARRETE", FileNames.guessType("Arrêté_prefectoral.pdf"))
        assertNull(FileNames.guessType("rapport final.pdf"))
        assertEquals("Rapport final", FileNames.title("rapport final.pdf"))
        assertEquals("application/pdf", FileNames.mimeOf("a.PDF"))
        assertEquals("850 Ko", FileNames.size(850_000)); assertEquals("2,4 Mo", FileNames.size(2_400_000))
    }

    @Test fun cacheLeMoinsRecentDAbordSaufEpinglesEtSeulsExemplaires() {
        val e = listOf(
            CachePolicy.Entry("a", 400, lastUsed = 10, pinned = false, hasRemoteCopy = true),
            CachePolicy.Entry("b", 400, lastUsed = 5, pinned = true, hasRemoteCopy = true),   // épinglé
            CachePolicy.Entry("c", 400, lastUsed = 1, pinned = false, hasRemoteCopy = false), // seul exemplaire
            CachePolicy.Entry("d", 400, lastUsed = 20, pinned = false, hasRemoteCopy = true),
        )
        assertTrue(CachePolicy.toEvict(e, 2000).isEmpty())
        assertEquals(listOf("a"), CachePolicy.toEvict(e, 1200).map { it.key })
        assertEquals(listOf("a", "d"), CachePolicy.toEvict(e, 100).map { it.key }) // b et c jamais retirés
    }
}
