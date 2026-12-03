package fr.perso.debitsdoubsloue

import androidx.test.core.app.ApplicationProvider
import fr.perso.debitsdoubsloue.digues.bench.Generator
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.io.DesordreImport
import fr.perso.debitsdoubsloue.digues.io.Importer
import fr.perso.debitsdoubsloue.digues.io.Mapping
import fr.perso.debitsdoubsloue.digues.io.SourceLayer
import fr.perso.debitsdoubsloue.digues.io.Target
import fr.perso.debitsdoubsloue.digues.map.DLayer
import fr.perso.debitsdoubsloue.digues.map.LayerEngine
import fr.perso.debitsdoubsloue.digues.terrain.PhotoInput
import fr.perso.debitsdoubsloue.digues.terrain.Role
import fr.perso.debitsdoubsloue.digues.terrain.TerrainEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Import, saisie et modification des désordres, sur un territoire fictif. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TerrainEditorTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val x0 = Generator.X0; private val y0 = Generator.Y0
    private lateinit var db: TerrainDb
    private lateinit var ed: TerrainEditor

    @Before fun setUp() {
        val f = File(ctx.filesDir, "test/terrain.gpkg"); f.parentFile!!.mkdirs(); f.delete()
        db = TerrainDb.open(f, "appareil-test", { ctx.assets.open("sirs_refs.json").bufferedReader().readText() })
        db.user = "Agent fictif"
        // tronçon fictif ouest → est (rive gauche), 1 km, bornes tous les 100 m
        Importer.run(
            db, SourceLayer("troncons", 2154, listOf("nom", "code"), listOf(mapOf<String, Any?>("nom" to "T fictif", "code" to "T-01") to Geom.Line(doubleArrayOf(x0, y0, x0 + 1000, y0)))),
            Mapping(Target.TRONCON, libelle = "nom", code = "code"),
        )
        db.update("troncon", db.query("troncon", emptyList()).single().uuid, mapOf("rive" to "1"))
        val bornes = (0..10).map { i -> mapOf<String, Any?>("num" to "B$i") to (Geom.Point(x0 + i * 100, y0 + 3) as Geom) }
        Importer.run(db, SourceLayer("bornes", 2154, listOf("num"), bornes), Mapping(Target.BORNE, libelle = "num"))
        ed = TerrainEditor(db)
    }

    /** Fichier type « désordres » préparé pour le Syndicat (valeurs fictives). */
    private fun fichierDesordres(): SourceLayer {
        val cols = listOf(
            "troncon", "pr_debut", "categorie", "type", "type_libelle", "cote", "position", "source", "lieu_dit", "description", "statut", "visite",
            "date", "urgence", "origine", "gravite_source", "num_source", "couche_source", "a_verifier",
        )
        fun row(vararg v: Pair<String, Any?>) = cols.associateWith { c -> v.firstOrNull { it.first == c }?.second }
        return SourceLayer(
            "desordres_fictifs", 2154, cols,
            listOf(
                row("troncon" to "T-01", "pr_debut" to 999.0, "type" to "1", "type_libelle" to "Érosion…", "cote" to "1", "position" to "3", "source" to "2",
                    "lieu_dit" to "Le Pré Fictif", "statut" to "SURVEILLE", "visite" to "VSP printemps fictive", "date" to "2025-04-02", "urgence" to "3",
                    "origine" to "STRUCTUREL", "gravite_source" to "1/2", "num_source" to "42", "couche_source" to "releve_fictif") to Geom.Point(x0 + 250, y0 - 10),
                row("type" to "999", "cote" to "Terre", "visite" to "VSP printemps fictive", "date" to "2025-04-03", "a_verifier" to "position douteuse") to Geom.Point(x0 + 640, y0 + 15),
                row("categorie" to "1", "description" to "loin de tout") to Geom.Point(x0 + 500, y0 + 400),
            ),
        )
    }

    @Test fun importDesordres() {
        val src = fichierDesordres()
        val m = Importer.guess(src, Importer.suggestTarget(src))
        assertEquals(Target.DESORDRE, m.target)
        assertNull("colonnes *_libelle ignorées", m.fields.values.firstOrNull { it == "type_libelle" })
        val r = Importer.run(db, src, m, 50.0)
        assertEquals(3, r.imported)
        assertEquals(2, r.linked)
        assertTrue(r.warnings.joinToString(), r.warnings.any { it.contains("« 999 »") })
        assertTrue(r.warnings.any { it.contains("sans tronçon") })
        val d = db.query("desordre", listOf("type", "categorie", "cote", "statut", "pr_debut", "borne_ref_id", "description", "a_verifier", "troncon_id", "source"), orderBy = "fid")
        val t = db.query("troncon", emptyList()).single().uuid
        assertEquals(t, d[0].str("troncon_id"))
        assertEquals("PR recalculé (pas celui du fichier)", 250.0, d[0].attrs["pr_debut"] as Double, 1e-6)
        assertEquals("catégorie déduite du type", "1", d[0].str("categorie"))
        assertEquals("SURVEILLE", d[0].str("statut")); assertEquals("2", d[0].str("source"))
        assertTrue(d[0].str("description")!!.contains("gravite_source : 1/2"))
        assertTrue(d[0].str("description")!!.contains("couche_source : releve_fictif"))
        assertTrue(!d[0].str("description")!!.contains("type_libelle"))
        assertNull("code inconnu laissé vide", d[1].str("type"))
        assertEquals("libellé reconnu", "2", d[1].str("cote"))
        assertEquals("position douteuse", d[1].str("a_verifier"))
        assertNull(d[2].str("troncon_id"))
        // une observation par désordre, une seule visite créée et partagée
        val o = db.query("observation", listOf("desordre_id", "urgence", "origine", "visite_id", "date"), orderBy = "fid")
        assertEquals(3, o.size)
        assertEquals("3", o[0].str("urgence")); assertEquals("STRUCTUREL", o[0].str("origine")); assertEquals("2025-04-02", o[0].str("date"))
        assertEquals(1, db.count("visite"))
        assertEquals(o[0].str("visite_id"), o[1].str("visite_id"))
        // annuler l'import retire aussi les observations
        assertEquals(3, db.undoImport(db.imports().first { it.table == "desordre" }.journalId))
        assertEquals(0, db.count("observation"))
    }

    @Test fun pointSansPhotoPuisAjoutPhoto() {
        val s = ed.createDesordre(mapOf("categorie" to "2", "type" to "2"), mapOf("urgence" to "2"), Geom.Point(x0 + 330, y0 - 8))
        assertTrue(s.photoUuids.isEmpty())
        val d = ed.desordre(s.desordreUuid)!!
        assertEquals("4", d.str("source")) // vu sur le terrain
        assertEquals("OUVERT", d.str("statut"))
        assertEquals(330.0, d.attrs["pr_debut"] as Double, 1e-6)
        assertEquals("aval", d.str("sens")); assertEquals(30.0, d.attrs["distance_borne"] as Double, 1e-6)
        assertEquals("Agent fictif", ed.observations(s.desordreUuid).single().str("observateur"))
        // plus tard : une photo ajoutée à ce point
        val p = ed.addPhoto(PhotoInput("photos/fictive.jpg", x0 + 331, y0 - 12, azimut = 90.0), s.observationUuid, "desordre", s.desordreUuid)
        val ph = ed.photos("uuid=?", arrayOf(p)).single()
        assertEquals(s.observationUuid, ph.str("observation_id"))
        assertEquals("photos/fictive.jpg", ed.lastPhoto(s.desordreUuid)!!.str("chemin"))
        // nouvelle observation : l'ancienne n'est pas réécrite
        ed.addObservation(s.desordreUuid, mapOf("urgence" to "4", "evolution" to "AGGRAVE"))
        val obs = ed.observations(s.desordreUuid)
        assertEquals(2, obs.size)
        assertEquals(listOf("4", "2"), obs.map { it.str("urgence") })
    }

    @Test fun deplacementEtRecalcul() {
        val s = ed.createDesordre(mapOf("categorie" to "1"), emptyMap(), Geom.Point(x0 + 120, y0 + 5))
        ed.move("desordre", s.desordreUuid, Geom.Point(x0 + 760, y0 - 6))
        val d = ed.desordre(s.desordreUuid)!!
        assertEquals(760.0, d.attrs["pr_debut"] as Double, 1e-6)
        assertEquals(60.0, d.attrs["distance_borne"] as Double, 1e-6)
        val h = db.history("desordre", s.desordreUuid)
        assertEquals("déplacement", h.first().operation)
        assertTrue(h.first().detail!!, h.first().detail!!.contains("position d'origine : POINT(%.2f".format(java.util.Locale.ROOT, x0 + 120)))
        assertTrue(h.first().detail!!.contains("pr_debut : 120 → 760"))
        // hors de portée : plus rattaché
        ed.move("desordre", s.desordreUuid, Geom.Point(x0 + 500, y0 + 300))
        assertNull(ed.desordre(s.desordreUuid)!!.str("troncon_id"))
    }

    @Test fun statutSuppressionEtAnnulation() {
        val s = ed.createDesordre(mapOf("categorie" to "5"), mapOf("urgence" to "1"), Geom.Point(x0 + 50, y0), listOf(PhotoInput("photos/a.jpg")))
        try { ed.setStatus(s.desordreUuid, "CLOS", null); fail("date de fin exigée") } catch (_: IllegalArgumentException) {}
        ed.setStatus(s.desordreUuid, "CLOS", "2026-12-01")
        assertEquals("2026-12-01", ed.desordre(s.desordreUuid)!!.str("date_fin"))
        // suppression logique (et rôle référent prévu)
        ed.deleteNeedsReferent = true
        try { ed.delete("desordre", s.desordreUuid, Role.AGENT); fail("réservé au référent") } catch (_: IllegalStateException) {}
        ed.delete("desordre", s.desordreUuid, Role.REFERENT)
        assertEquals(0, db.count("desordre"))
        db.db.rawQuery("SELECT COUNT(*) FROM desordre WHERE supprime=1", null).use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        // « Annuler » juste après une saisie : désordre, observation et photo retirés
        val s2 = ed.createDesordre(mapOf("categorie" to "6"), emptyMap(), Geom.Point(x0 + 60, y0), listOf(PhotoInput("photos/b.jpg")))
        ed.undo(s2)
        assertEquals(0, db.count("desordre"))
        db.db.rawQuery("SELECT supprime FROM photo WHERE uuid=?", arrayOf(s2.photoUuids.single())).use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        assertEquals("annulation saisie", db.history("desordre", s2.desordreUuid).first().operation)
    }

    @Test fun doublonsEtACompleter() {
        val a = ed.createDesordre(mapOf("categorie" to "2", "type" to "3"), emptyMap(), Geom.Point(x0 + 400, y0 - 5))
        assertEquals(listOf(a.desordreUuid), ed.duplicates("3", x0 + 410, y0 - 5).map { it.uuid })
        assertTrue(ed.duplicates("3", x0 + 430, y0 - 5).isEmpty()) // > 15 m
        assertTrue(ed.duplicates("4", x0 + 400, y0 - 5).isEmpty()) // autre type
        val todo = ed.toComplete().single { it.uuid == a.desordreUuid }
        assertEquals(listOf("position", "côté", "urgence", "origine"), todo.missing) // le côté proposé n'est appliqué que dans le formulaire
    }

    @Test fun carteMiseAJourSansReconstruire() {
        val e = LayerEngine(db).apply { rebuild() }
        val s = ed.createDesordre(mapOf("categorie" to "1"), mapOf("urgence" to "4"), Geom.Point(x0 + 200, y0 - 5))
        e.touch(DLayer.DESORDRE, s.desordreUuid)
        val ll = fr.perso.debitsdoubsloue.digues.geo.Crs.lambert93.unproject(x0 + 200, y0)
        val sc = e.scene(ll[0] - 0.01, ll[1] - 0.01, ll[0] + 0.01, ll[1] + 0.01, 16.0, setOf(DLayer.DESORDRE))
        assertEquals(1, sc.byLayer[DLayer.DESORDRE]!!.size)
        assertEquals("4", sc.urgence[s.desordreUuid])
        ed.delete("desordre", s.desordreUuid); e.touch(DLayer.DESORDRE, s.desordreUuid)
        assertEquals(0, e.scene(ll[0] - 0.01, ll[1] - 0.01, ll[0] + 0.01, ll[1] + 0.01, 16.0, setOf(DLayer.DESORDRE)).byLayer[DLayer.DESORDRE]!!.size)
        assertNotNull(DesordreImport.fieldNames)
    }
}
