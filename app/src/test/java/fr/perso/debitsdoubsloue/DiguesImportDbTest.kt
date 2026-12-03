package fr.perso.debitsdoubsloue

import androidx.test.core.app.ApplicationProvider
import fr.perso.debitsdoubsloue.digues.DiguesRepository
import fr.perso.debitsdoubsloue.digues.bench.Generator
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.io.GpkgReader
import fr.perso.debitsdoubsloue.digues.io.Importer
import fr.perso.debitsdoubsloue.digues.io.Mapping
import fr.perso.debitsdoubsloue.digues.io.SourceLayer
import fr.perso.debitsdoubsloue.digues.io.Target
import fr.perso.debitsdoubsloue.digues.map.DLayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Import, annulation et notification de la carte, sur des données fictives. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiguesImportDbTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun refs() = ctx.assets.open("sirs_refs.json").bufferedReader().readText()
    private fun fresh(name: String): TerrainDb {
        val f = File(ctx.filesDir, "test/$name.gpkg"); f.parentFile!!.mkdirs(); f.delete()
        return TerrainDb.open(f, "appareil-test", ::refs)
    }
    private val x0 = Generator.X0; private val y0 = Generator.Y0
    private fun troncons(vararg names: String) = SourceLayer(
        "troncons_fictifs", 2154, listOf("nom"),
        names.mapIndexed { i, n -> mapOf<String, Any?>("nom" to n) to (Geom.Line(doubleArrayOf(x0, y0 + i * 100, x0 + 500, y0 + i * 100)) as Geom) },
    )

    // point 1 : après un import, la version des données augmente et l'emprise importée est proposée au cadrage
    @Test fun importNotifieLaCarte() = runBlocking {
        val repo = DiguesRepository(ctx)
        val b = repo.open()
        assertEquals(0, b.engine.count(DLayer.TRONCON))
        val v0 = repo.changes.value.version
        val r = repo.import(troncons("T1", "T2"), Mapping(Target.TRONCON, libelle = "nom"))
        assertEquals(2, r.imported)
        val c = repo.changes.value
        assertEquals(v0 + 1, c.version)
        val fit = assertNotNull(c.fit).let { c.fit!! }
        assertTrue("ouest < est", fit[0] < fit[2]); assertTrue("sud < nord", fit[1] < fit[3])
        assertTrue(fit[0] in 1.0..3.0 && fit[1] in 46.0..48.0) // territoire fictif (Berry)
        // même objet « base » : c'est bien la version qui porte la nouvelle, et l'index est à jour
        assertTrue(repo.base.value === b)
        assertEquals(2, b.engine.count(DLayer.TRONCON))
        assertNotNull(repo.extent(b))
    }

    // point 2 : relecture d'un GeoPackage dont la projection n'est pas déclarée « EPSG »
    @Test fun gpkgProjectionNonEpsg() {
        val db = fresh("srs")
        db.insert("troncon", mapOf("libelle" to "T"), Geom.Line(doubleArrayOf(x0, y0, x0 + 10, y0)))
        db.db.execSQL("UPDATE gpkg_spatial_ref_sys SET organization='NONE', organization_coordsys_id=999 WHERE srs_id=2154")
        db.checkpoint()
        val l = GpkgReader.layers(db.file).first { it.name == "troncon" }
        assertEquals(2154, l.epsg)
        db.close()
    }

    // point 4 : MultiLineString désordonnée → ligne continue, interruption > 5 m signalée
    @Test fun importMultiLigne() {
        val db = fresh("multi")
        val parts = listOf(
            Geom.Line(doubleArrayOf(x0 + 520, y0, x0 + 700, y0)), // après un trou de 20 m
            Geom.Line(doubleArrayOf(x0 + 500, y0, x0 + 250, y0, x0, y0)), // la plus longue, dessinée vers l'ouest
        )
        val layer = SourceLayer("troncons", 2154, listOf("nom"), listOf(mapOf<String, Any?>("nom" to "T multi") to Geom.Multi(5, parts)))
        val r = Importer.run(db, layer, Mapping(Target.TRONCON, libelle = "nom"))
        assertEquals(1, r.imported)
        assertEquals(1, r.warningCount)
        assertTrue(r.warnings.single(), r.warnings.single().contains("T multi") && r.warnings.single().contains("20 m"))
        val t = db.query("troncon", listOf("longueur")).single()
        val xy = (t.geom as Geom.Line).xy
        // sens de la plus longue partie conservé (vers l'ouest), la partie courte retournée et placée avant
        assertEquals(x0 + 700, xy[0], 1e-6); assertEquals(x0, xy[xy.size - 2], 1e-6)
        assertEquals(700.0, t.attrs["longueur"] as Double, 1e-6)
        db.close()
    }

    // point 5 : annulation d'un import (suppression logique), les autres imports ne bougent pas
    @Test fun annulerUnImport() {
        val db = fresh("annul")
        Importer.run(db, troncons("A1", "A2"), Mapping(Target.TRONCON, libelle = "nom"))
        Thread.sleep(5)
        Importer.run(db, SourceLayer("autres", 2154, listOf("nom"), listOf(mapOf<String, Any?>("nom" to "B1") to Geom.Line(doubleArrayOf(x0, y0 - 50, x0 + 10, y0 - 50)))), Mapping(Target.TRONCON, libelle = "nom"))
        db.insert("troncon", mapOf("libelle" to "saisi à la main"), Geom.Line(doubleArrayOf(x0, y0 - 90, x0 + 10, y0 - 90)))
        val list = db.imports()
        assertEquals(2, list.size)
        val first = list.first { it.label.contains("troncons_fictifs") }
        assertEquals(2, first.remaining)
        assertEquals(2, db.undoImport(first.journalId))
        assertEquals(listOf("B1", "saisi à la main"), db.query("troncon", listOf("libelle"), orderBy = "libelle").map { it.attrs["libelle"] })
        // toujours dans la base, marqués supprimés ; l'annulation est journalisée et ne se refait pas
        db.db.rawQuery("SELECT COUNT(*) FROM troncon WHERE supprime=1", null).use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }
        assertEquals(1, db.imports().size)
        assertEquals(0, db.undoImport(first.journalId))
        db.db.rawQuery("SELECT COUNT(*) FROM journal WHERE operation LIKE 'annulation%'", null).use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.close()
    }

    // point 6 : les avertissements sont produits et comptés (parent introuvable, mauvaise géométrie)
    @Test fun avertissementsImport() {
        val db = fresh("avert")
        val layer = SourceLayer(
            "troncons", 2154, listOf("nom", "digue"),
            listOf(
                mapOf<String, Any?>("nom" to "T1", "digue" to "Digue inconnue") to Geom.Line(doubleArrayOf(x0, y0, x0 + 10, y0)),
                mapOf<String, Any?>("nom" to "T2", "digue" to "Digue inconnue") to Geom.Line(doubleArrayOf(x0, y0 + 10, x0 + 10, y0 + 10)),
                mapOf<String, Any?>("nom" to "P") to Geom.Point(x0, y0),
            ),
        )
        val r = Importer.run(db, layer, Mapping(Target.TRONCON, libelle = "nom", parent = "digue"))
        assertEquals(2, r.imported)
        assertEquals(3, r.warningCount)
        assertTrue(r.warnings.any { it.contains("Digue inconnue") && it.contains("T1") })
        assertTrue(r.warnings.any { it.contains("doit être une ligne") })
        assertTrue(r.warningTitle()!!.startsWith("3 avertissements"))
        db.close()
    }
}
