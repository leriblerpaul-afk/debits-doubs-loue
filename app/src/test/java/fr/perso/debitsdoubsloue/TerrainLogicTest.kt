package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.digues.data.RefItem
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.terrain.Cote
import fr.perso.debitsdoubsloue.digues.terrain.Reperage
import fr.perso.debitsdoubsloue.digues.terrain.TronconRef
import fr.perso.debitsdoubsloue.digues.terrain.TypeFilter
import fr.perso.debitsdoubsloue.digues.terrain.UrgenceScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Logique pure de la saisie terrain (données fictives). */
class TerrainLogicTest {
    private fun ref(liste: String, code: String, lib: String, abrege: String = "", parent: String? = null, ordre: Int = 0) =
        RefItem(liste, code, lib, abrege, parent, ordre, true)

    // urgence 0-3 du Syndicat ↔ codes SIRS RefUrgence (abrégés 0 à 3)
    private val urg = listOf(
        ref("RefUrgence", "1", "Faible urgence", "0"), ref("RefUrgence", "2", "Pas de grande urgence", "1"),
        ref("RefUrgence", "3", "Court ou moyen terme", "2"), ref("RefUrgence", "4", "Urgent", "3"), ref("RefUrgence", "99", "Indéfini", "IND"),
    )

    @Test fun urgence0a3() {
        assertEquals(listOf("1", "2", "3", "4"), (0..3).map { UrgenceScale.codeFor(it, urg) })
        assertEquals(listOf(0, 1, 2, 3), listOf("1", "2", "3", "4").map { UrgenceScale.levelOf(it, urg) })
        assertNull(UrgenceScale.levelOf("99", urg))
        assertNull(UrgenceScale.levelOf(null, urg))
        // sans liste : mêmes correspondances (valeurs du référentiel SIRS)
        assertEquals("3", UrgenceScale.codeFor(2))
        assertEquals(3, UrgenceScale.levelOf("4"))
        // anciens relevés « 0/1 », « 1/2 » : on retient le plus haut
        assertEquals(1, UrgenceScale.parseLegacy("0/1"))
        assertEquals(2, UrgenceScale.parseLegacy("1/2"))
        assertEquals(3, UrgenceScale.parseLegacy("3"))
        assertNull(UrgenceScale.parseLegacy("?"))
    }

    @Test fun typesFiltresParCategorie() {
        val types = listOf(
            ref("RefTypeDesordre", "10", "Terrier d'animal fouisseur", parent = "2", ordre = 1),
            ref("RefTypeDesordre", "11", "Fontis, indice d'activité karstique", parent = "2", ordre = 2),
            ref("RefTypeDesordre", "20", "Érosion de pied de berge", parent = "1", ordre = 3),
            ref("RefTypeDesordre", "21", "Point bas en crête", parent = "3", ordre = 4),
            ref("RefTypeDesordre", "22", "Fissure longitudinale", parent = "3", ordre = 5),
        )
        assertEquals(listOf("10", "11"), TypeFilter.filter(types, "2", "").map { it.code })
        assertEquals(listOf("10"), TypeFilter.filter(types, "2", "terrier").map { it.code })
        assertEquals(listOf("20"), TypeFilter.filter(types, null, "EROSION").map { it.code }) // sans accent ni majuscule
        assertEquals(listOf("21"), TypeFilter.filter(types, null, "point bas").map { it.code })
        // récents puis fréquents en tête
        assertEquals(listOf("22", "21"), TypeFilter.filter(types, "3", "", recent = listOf("22")).map { it.code })
        assertEquals(listOf("22", "21"), TypeFilter.filter(types, "3", "", frequent = mapOf("22" to 9, "21" to 1)).map { it.code })
    }

    /** Tronçon fictif ouest → est (amont → aval), digue en rive gauche, bornes tous les 100 m. */
    private fun rep(rive: String?) = Reperage(
        listOf(TronconRef("T", "Tronçon test", "T-01", doubleArrayOf(0.0, 0.0, 500.0, 0.0), rive, (0..5).map { Triple("B$it", "B$it", it * 100.0) })),
    )

    @Test fun prBorneEtCote() {
        val r = rep("1").snap(250.0, -12.0, 30.0)!! // 12 m à droite de l'axe (sud), au PR 250
        assertEquals(250.0, r.pr, 1e-9)
        assertEquals(12.0, r.distance, 1e-9)
        assertEquals("B2", r.borneUuid); assertEquals("aval", r.sens); assertEquals(50.0, r.distanceBorne!!, 1e-9)
        assertEquals(Cote.RIVIERE, r.cote) // rive gauche : rivière à droite de l'axe
        assertEquals(Cote.TERRE, rep("1").snap(250.0, 12.0, 30.0)!!.cote)
        assertEquals(Cote.TERRE, rep("2").snap(250.0, -12.0, 30.0)!!.cote)
        assertEquals(Cote.CRETE, rep("1").snap(250.0, 1.0, 30.0)!!.cote)
        assertNull(rep(null).snap(250.0, -12.0, 30.0)!!.cote) // rive inconnue : pas de proposition
        assertNull(rep("1").snap(250.0, -40.0, 30.0)) // trop loin : pas d'aimantation
        // avant la première borne : borne en aval, sens « amont »
        val r0 = Reperage(listOf(TronconRef("T", "T", null, doubleArrayOf(0.0, 0.0, 500.0, 0.0), "1", listOf(Triple("B1", "B1", 100.0))))).snap(40.0, 0.0, 30.0)!!
        assertEquals("amont", r0.sens); assertEquals(60.0, r0.distanceBorne!!, 1e-9)
    }

    @Test fun repereObjetLineaire() {
        val (cols, r) = rep("1").columns(Geom.Line(doubleArrayOf(420.0, 5.0, 130.0, 5.0)), 30.0) // dessiné vers l'amont
        assertEquals("T", r!!.tronconUuid)
        assertEquals(130.0, cols["pr_debut"] as Double, 1e-9) // début = plus petit PR
        assertEquals(420.0, cols["pr_fin"] as Double, 1e-9)
        assertEquals("B1", cols["borne_ref_id"]); assertEquals("B4", cols["borne_fin_id"])
        assertEquals(20.0, cols["distance_borne_fin"] as Double, 1e-9)
        // code d'origine du tronçon (insensible à la casse)
        assertEquals("T", rep("1").byCode(" t-01 ")!!.uuid)
    }
}
