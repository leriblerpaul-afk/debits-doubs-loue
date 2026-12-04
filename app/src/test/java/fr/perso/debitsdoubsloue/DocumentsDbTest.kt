package fr.perso.debitsdoubsloue

import androidx.test.core.app.ApplicationProvider
import fr.perso.debitsdoubsloue.digues.bench.Generator
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.docs.DocLink
import fr.perso.debitsdoubsloue.digues.docs.Documents
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.io.Importer
import fr.perso.debitsdoubsloue.digues.io.Mapping
import fr.perso.debitsdoubsloue.digues.io.SourceLayer
import fr.perso.debitsdoubsloue.digues.io.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Documents par ouvrage : métadonnées en base, fichiers à part, héritage, recherche, cache (données fictives). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DocumentsDbTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val x0 = Generator.X0; private val y0 = Generator.Y0
    private lateinit var db: TerrainDb
    private lateinit var docs: Documents
    private lateinit var digue: String
    private lateinit var troncon: String

    @Before fun setUp() {
        val f = File(ctx.filesDir, "docs/terrain.gpkg"); f.parentFile!!.deleteRecursively(); f.parentFile!!.mkdirs()
        db = TerrainDb.open(f, "appareil-test", { ctx.assets.open("sirs_refs.json").bufferedReader().readText() })
        Importer.run(db, SourceLayer("digues", 2154, listOf("nom"), listOf(mapOf<String, Any?>("nom" to "Digue Fictive") to Geom.Line(doubleArrayOf(x0, y0, x0 + 500, y0)))), Mapping(Target.DIGUE, libelle = "nom"))
        Importer.run(db, SourceLayer("tr", 2154, listOf("nom", "digue"), listOf(mapOf<String, Any?>("nom" to "T1", "digue" to "Digue Fictive") to Geom.Line(doubleArrayOf(x0, y0, x0 + 500, y0)))), Mapping(Target.TRONCON, libelle = "nom", parent = "digue"))
        digue = db.query("digue", emptyList()).single().uuid
        troncon = db.query("troncon", emptyList()).single().uuid
        docs = Documents(db)
    }

    private fun add(titre: String, type: String, date: String, links: List<DocLink>, content: String = "contenu fictif"): String {
        val st = docs.store(content.byteInputStream(), "pdf")
        return docs.add(mapOf("titre" to titre, "type" to type, "date" to date, "chemin" to st.chemin, "taille" to st.taille, "empreinte" to st.empreinte, "mime" to "application/pdf", "mots_cles" to "fictif"), links)
    }

    @Test fun metadonneesEnBaseFichiersAPart() {
        val u = add("Convention de passage", "CONVENTION", "2021-03-01", listOf(DocLink("digue", digue)))
        val d = docs.get(u)!!
        assertTrue(d.local); assertEquals(14L, d.taille)
        assertTrue(d.chemin!!.startsWith("documents/"))
        // la base ne contient que des métadonnées : aucune colonne binaire dans la table document
        db.db.rawQuery("SELECT COUNT(*) FROM document WHERE typeof(chemin)='blob' OR typeof(titre)='blob'", null).use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        assertEquals(64, db.query("document", listOf("empreinte")).single().str("empreinte")!!.length)
        // types enrichis
        assertTrue(db.refs("LocalTypeDocument").map { it.code }.containsAll(listOf("VPF", "VTA", "POSTCRUE", "COURRIER", "A_CLASSER")))
    }

    @Test fun heritageVersLeBasEtPlusieursRattachements() {
        val conv = add("Convention digue", "CONVENTION", "2020-01-01", listOf(DocLink("digue", digue)))
        val vta = add("VTA T1", "VTA", "2024-06-01", listOf(DocLink("troncon", troncon), DocLink("digue", digue)))
        val s = db.insert("singularite", mapOf("libelle" to "Clapet fictif", "troncon_id" to troncon), Geom.Point(x0 + 10, y0))
        val plan = add("Plan clapet", "PLAN", "2019-05-01", listOf(DocLink("singularite", s)))
        // tronçon : la VTA (directe), puis la convention héritée de la digue (la VTA n'est pas répétée)
        val t = docs.forObject("troncon", troncon)
        assertEquals(listOf(vta, conv), t.map { it.uuid })
        assertNull(t[0].inheritedFrom); assertEquals("Digue Fictive", t[1].inheritedFrom)
        // singularité : son plan, puis tout ce qui vient du tronçon et de la digue
        assertEquals(listOf(plan, vta, conv), docs.forObject("singularite", s).map { it.uuid })
        // digue : rien d'hérité vers le haut
        assertEquals(setOf(conv, vta), docs.forObject("digue", digue).map { it.uuid }.toSet())
        // retrait d'un rattachement
        docs.setLinks(vta, listOf(DocLink("troncon", troncon)))
        assertEquals(listOf(conv), docs.forObject("digue", digue).map { it.uuid })
    }

    @Test fun rechercheGlobale() {
        add("Rapport post-crue janvier", "POSTCRUE", "2025-01-20", emptyList())
        add("Courrier mairie", "COURRIER", "2023-02-02", emptyList())
        assertEquals(1, docs.search("janvier").size)
        assertEquals(1, docs.search("post-crue").size) // par libellé de type
        assertEquals(1, docs.search("2023").size) // par date
        assertEquals(2, docs.search("fictif").size) // par mot-clé
        assertEquals(1, docs.search("", "COURRIER").size)
        assertEquals(listOf("2025-01-20", "2023-02-02"), docs.search("").map { it.date })
    }

    @Test fun cachePleinNeRetireQueLesCopies() {
        val a = add("A", "AUTRE", "2020-01-01", emptyList(), "x".repeat(600))
        val b = add("B", "AUTRE", "2020-01-02", emptyList(), "y".repeat(600))
        // sans copie dans le Drive : rien n'est retiré, même au-delà de la limite
        assertEquals(0L, docs.trimCache(100, emptySet()))
        // avec copie distante : le moins récemment ouvert part d'abord, l'épinglé reste
        db.update("document", a, mapOf("drive_id" to "fictif-a")); db.update("document", b, mapOf("drive_id" to "fictif-b"))
        docs.file(docs.get(a)!!.chemin!!).setLastModified(1_000); docs.file(docs.get(b)!!.chemin!!).setLastModified(2_000)
        assertEquals(600L, docs.trimCache(700, emptySet()))
        assertTrue(!docs.get(a)!!.local && docs.get(b)!!.local)
        assertEquals(0L, docs.trimCache(10, setOf(b)))
    }

    @Test fun suppressionLogique() {
        val u = add("A supprimer", "AUTRE", "2020-01-01", listOf(DocLink("digue", digue)))
        docs.delete(u)
        assertTrue(docs.forObject("digue", digue).isEmpty())
        db.db.rawQuery("SELECT supprime FROM document WHERE uuid=?", arrayOf(u)).use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }
}
