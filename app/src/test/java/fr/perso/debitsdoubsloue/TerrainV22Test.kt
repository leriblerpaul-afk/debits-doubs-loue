package fr.perso.debitsdoubsloue

import androidx.test.core.app.ApplicationProvider
import android.database.sqlite.SQLiteDatabase
import fr.perso.debitsdoubsloue.digues.bench.Generator
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.io.GpkgExport
import fr.perso.debitsdoubsloue.digues.io.GpkgReader
import fr.perso.debitsdoubsloue.digues.io.Importer
import fr.perso.debitsdoubsloue.digues.io.Mapping
import fr.perso.debitsdoubsloue.digues.io.SourceLayer
import fr.perso.debitsdoubsloue.digues.io.Target
import fr.perso.debitsdoubsloue.digues.terrain.PhotoInput
import fr.perso.debitsdoubsloue.digues.terrain.TerrainEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/** v2.2 : singularités, bornes, ré-import par uuid, export enrichi (données fictives). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TerrainV22Test {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val x0 = Generator.X0; private val y0 = Generator.Y0
    private lateinit var db: TerrainDb
    private lateinit var ed: TerrainEditor

    @Before fun setUp() {
        val f = File(ctx.filesDir, "v22/terrain.gpkg"); f.parentFile!!.deleteRecursively(); f.parentFile!!.mkdirs()
        db = TerrainDb.open(f, "appareil-test", { ctx.assets.open("sirs_refs.json").bufferedReader().readText() })
        db.user = "Agent fictif"
        Importer.run(db, SourceLayer("digues", 2154, listOf("nom"), listOf(mapOf<String, Any?>("nom" to "Digue du Pré-Fictif") to Geom.Line(doubleArrayOf(x0, y0, x0 + 1000, y0)))), Mapping(Target.DIGUE, libelle = "nom"))
        Importer.run(
            db, SourceLayer("troncons", 2154, listOf("nom", "code", "digue"), listOf(mapOf<String, Any?>("nom" to "T fictif", "code" to "T-01", "digue" to "Digue du Pré-Fictif") to Geom.Line(doubleArrayOf(x0, y0, x0 + 1000, y0)))),
            Mapping(Target.TRONCON, libelle = "nom", code = "code", parent = "digue"),
        )
        Importer.run(db, SourceLayer("bornes", 2154, listOf("num"), (0..5).map { i -> mapOf<String, Any?>("num" to "B${i * 2}") to (Geom.Point(x0 + i * 200, y0) as Geom) }), Mapping(Target.BORNE, libelle = "num"))
        ed = TerrainEditor(db)
    }

    @Test fun importSingularites() {
        val cols = listOf("libelle", "classe", "type", "type_libelle", "cote", "position", "description", "troncon", "pr_debut", "commune", "cours_eau", "acces",
            "ancien_code_systeme", "num_source", "couche_source", "a_verifier")
        fun row(vararg v: Pair<String, Any?>) = cols.associateWith { c -> v.firstOrNull { it.first == c }?.second }
        val src = SourceLayer("singularites_fictives", 2154, cols, listOf(
            row("libelle" to "Clapet fictif n°1", "classe" to "OuvrageHydrauliqueAssocie", "type" to "5", "type_libelle" to "Clapet", "cote" to "1", "troncon" to "T-01",
                "commune" to "Fictiveville", "acces" to "chemin", "ancien_code_systeme" to "SE-X") to Geom.Point(x0 + 310, y0 - 4),
            row("libelle" to "Échelle", "classe" to "EchelleLimnimetrique", "type" to "5", "a_verifier" to "à confirmer") to Geom.Point(x0 + 700, y0 + 6),
            row("libelle" to "Mystère", "classe" to "Inconnue", "type" to "3") to Geom.Point(x0 + 500, y0 + 300),
        ))
        assertEquals(Target.SINGULARITE, Importer.suggestTarget(src))
        val r = Importer.run(db, src, Importer.guess(src, Target.SINGULARITE), 50.0)
        assertEquals(3, r.imported); assertEquals(2, r.linked)
        assertTrue(r.warnings.joinToString(), r.warnings.any { it.contains("« Inconnue »") })
        val s = db.query("singularite", listOf("libelle", "classe", "type", "description", "pr_debut", "borne_ref_id", "a_verifier"), orderBy = "fid")
        assertEquals("5", s[0].str("type")); assertEquals(310.0, s[0].attrs["pr_debut"] as Double, 1e-6)
        assertTrue(s[0].str("description")!!.contains("commune : Fictiveville")); assertTrue(s[0].str("description")!!.contains("ancien_code_systeme : SE-X"))
        assertEquals("5", s[1].str("type")) // échelle limnimétrique = ouvrage particulier n°5
        assertEquals("à confirmer", s[1].str("a_verifier"))
        assertNull(s[2].str("classe")); assertNull(s[2].str("type"))
    }

    @Test fun libelleAutoEtBornes() {
        val g = Geom.Point(x0 + 450, y0 - 5)
        assertEquals("Clapet Pré-Fictif n°1", ed.nextLibelle("OuvrageHydrauliqueAssocie", "5", g))
        ed.createSingularite(mapOf("classe" to "OuvrageHydrauliqueAssocie", "type" to "5", "libelle" to ed.nextLibelle("OuvrageHydrauliqueAssocie", "5", g)), g)
        assertEquals("Clapet Pré-Fictif n°2", ed.nextLibelle("OuvrageHydrauliqueAssocie", "5", Geom.Point(x0 + 900, y0)))
        // désordre au PR 450 : borne de référence B4 (PR 400), 50 m en aval
        val d = ed.createDesordre(mapOf("categorie" to "1"), emptyMap(), Geom.Point(x0 + 450, y0 + 6)).desordreUuid
        assertEquals(50.0, ed.desordre(d)!!.attrs["distance_borne"] as Double, 1e-6)
        // nouvelle borne au PR 430 : les repères du tronçon sont recalculés
        assertEquals("B11", ed.nextBorneLibelle(x0 + 430, y0))
        val b = ed.createBorne("B4bis", Geom.Point(x0 + 430, y0 + 2))
        val dd = ed.desordre(d)!!
        assertEquals(b, dd.str("borne_ref_id")); assertEquals(20.0, dd.attrs["distance_borne"] as Double, 1e-6)
        assertEquals(430.0, db.query("borne", listOf("pr"), "uuid=?", arrayOf(b)).single().attrs["pr"] as Double, 1e-6)
        // borne déplacée au PR 460 : le désordre repasse en amont de celle-ci → B4, 50 m
        ed.move("borne", b, Geom.Point(x0 + 460, y0))
        assertEquals(50.0, ed.desordre(d)!!.attrs["distance_borne"] as Double, 1e-6)
        assertEquals("recalcul repère", db.history("desordre", d).first().operation)
    }

    @Test fun reimportParUuid() {
        val a = ed.createDesordre(mapOf("categorie" to "1", "type" to "1", "description" to "avant"), mapOf("urgence" to "2"), Geom.Point(x0 + 100, y0 - 5)).desordreUuid
        val b = ed.createDesordre(mapOf("categorie" to "2"), emptyMap(), Geom.Point(x0 + 600, y0 - 5)).desordreUuid
        db.checkpoint()
        // relecture comme un fichier QGIS, puis corrections : a déplacé et décrit, b inchangé, un nouveau
        val src = GpkgReader.layers(db.file).first { it.name == "desordre" }
        val feats = src.features.map { (attrs, g) ->
            if (attrs["uuid"] == a) attrs + mapOf("description" to "corrigé dans QGIS") to (Geom.Point(x0 + 150, y0 - 5) as Geom) else attrs to g
        } + (mapOf<String, Any?>("uuid" to null, "categorie" to "3", "description" to "nouveau") to (Geom.Point(x0 + 800, y0 - 5) as Geom))
        val layer = SourceLayer("desordre", 2154, src.fields, feats)
        val m = Importer.guess(layer, Target.DESORDRE)
        val p = Importer.preview(db, layer, m)
        assertEquals("1 modifié, 1 nouveau, 0 supprimé (1 inchangé)", p.summary())
        assertEquals(2, db.count("desordre")) // l'aperçu n'a rien écrit
        val r = Importer.run(db, layer, m)
        assertEquals(1, r.updated); assertEquals(1, r.imported); assertEquals(1, r.unchanged)
        assertEquals(3, db.count("desordre"))
        val da = ed.desordre(a)!!
        assertEquals("corrigé dans QGIS", da.str("description")); assertEquals(150.0, da.attrs["pr_debut"] as Double, 1e-6)
        assertEquals("1", da.str("type")) // champs non modifiés conservés
        assertEquals(1, ed.observations(a).size) // pas de nouvelle observation
        assertTrue(db.history("desordre", a).first().detail!!.contains("position d'origine"))
        assertEquals(1, db.history("desordre", b).size) // b inchangé : rien d'écrit
    }

    @Test fun exportEnrichi() {
        val s = ed.createDesordre(mapOf("categorie" to "1", "type" to "1", "cote" to "1"), mapOf("urgence" to "3"), Geom.Point(x0 + 100, y0 - 5), listOf(PhotoInput("photos/p1.jpg")))
        ed.addObservation(s.desordreUuid, mapOf("urgence" to "4", "evolution" to "AGGRAVE"))
        ed.createSingularite(mapOf("classe" to "EchelleLimnimetrique", "type" to "5"), Geom.Point(x0 + 200, y0))
        db.checkpoint()
        val copy = File(ctx.cacheDir, "export_test.gpkg"); db.file.copyTo(copy, overwrite = true)
        GpkgExport.enrich(copy)
        val x = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY)
        x.rawQuery("SELECT categorie_libelle, type_libelle, cote_libelle FROM desordre", null).use {
            it.moveToFirst(); assertEquals("Érosion externe", it.getString(0)); assertTrue(it.getString(1).isNotBlank()); assertEquals("Rivière", it.getString(2))
        }
        x.rawQuery("SELECT type_libelle FROM singularite", null).use { it.moveToFirst(); assertEquals("Echelle limnimétrique", it.getString(0)) }
        x.rawQuery("SELECT urgence_niveau, evolution_libelle, nb_observations, derniere_photo, troncon_libelle, uuid FROM ${GpkgExport.VIEW}", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("3", it.getString(0)); assertEquals("Aggravé", it.getString(1)); assertEquals(2, it.getInt(2))
            assertEquals("photos/p1.jpg", it.getString(3)); assertEquals("T fictif", it.getString(4)); assertEquals(s.desordreUuid, it.getString(5))
        }
        x.rawQuery("SELECT COUNT(*) FROM gpkg_geometry_columns WHERE table_name=?", arrayOf(GpkgExport.VIEW)).use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        x.close()
        // la base de travail n'a pas de colonnes *_libelle
        db.db.rawQuery("PRAGMA table_info(desordre)", null).use { c -> while (c.moveToNext()) assertTrue(!c.getString(1).endsWith("_libelle")) }
        // ZIP : GeoPackage + photos
        val photos = File(ctx.cacheDir, "photos_test").apply { mkdirs() }; File(photos, "p1.jpg").writeText("fictif")
        val zip = File(ctx.cacheDir, "export_test.zip")
        GpkgExport.zip(copy, photos, zip, "terrain.gpkg")
        ZipFile(zip).use { z -> assertEquals(setOf("terrain.gpkg", "photos/p1.jpg"), z.entries().toList().map { it.name }.toSet()) }
        // ré-import du fichier exporté : *_libelle ignorés, rien de nouveau
        val back = GpkgReader.layers(copy).first { it.name == "desordre" }
        val p = Importer.preview(db, back, Importer.guess(back, Target.DESORDRE))
        assertEquals(0, p.imported); assertEquals(0, p.updated)
    }
}
