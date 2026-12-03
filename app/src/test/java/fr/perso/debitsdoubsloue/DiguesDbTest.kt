package fr.perso.debitsdoubsloue

import androidx.test.core.app.ApplicationProvider
import fr.perso.debitsdoubsloue.digues.bench.Generator
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Crs
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.io.GpkgReader
import fr.perso.debitsdoubsloue.digues.io.Importer
import fr.perso.debitsdoubsloue.digues.io.Shapefile
import fr.perso.debitsdoubsloue.digues.io.Target
import fr.perso.debitsdoubsloue.digues.map.DLayer
import fr.perso.debitsdoubsloue.digues.map.LayerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Base GeoPackage, journal, listes, import et index de carte — uniquement sur des données fictives. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiguesDbTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun refs() = ctx.assets.open("sirs_refs.json").bufferedReader().readText()
    private fun fresh(name: String): TerrainDb {
        val f = File(ctx.filesDir, "test/$name.gpkg"); f.parentFile!!.mkdirs(); f.delete()
        return TerrainDb.open(f, "appareil-test", ::refs).also { it.user = "Testeur" }
    }

    @Test fun geopackageConforme() {
        val db = fresh("conforme")
        db.db.rawQuery("PRAGMA application_id", null).use { it.moveToFirst(); assertEquals(0x47504B47, it.getInt(0)) }
        db.db.rawQuery("SELECT organization_coordsys_id FROM gpkg_spatial_ref_sys WHERE srs_id=2154", null).use { assertTrue(it.moveToFirst()); assertEquals(2154, it.getInt(0)) }
        db.db.rawQuery("SELECT geometry_type_name FROM gpkg_geometry_columns WHERE table_name='troncon'", null).use { it.moveToFirst(); assertEquals("LINESTRING", it.getString(0)) }
        // aucune table ni colonne « propriétaire » (cadastre public seulement)
        db.db.rawQuery("SELECT name, sql FROM sqlite_master", null).use { c ->
            while (c.moveToNext()) assertTrue(c.getString(0), !(c.getString(1) ?: "").contains("proprietaire", true))
        }
        assertEquals(5, db.refs("RefUrgence").size)
        assertTrue(db.refs("RefTypeDesordre").size > 50)
        db.close()
    }

    @Test fun ecrituresJournaliseesEtSuppressionLogique() {
        val db = fresh("journal")
        val u = db.insert("troncon", mapOf("libelle" to "T fictif"), Geom.Line(doubleArrayOf(600000.0, 6650000.0, 600100.0, 6650000.0)))
        db.update("troncon", u, mapOf("libelle" to "T fictif bis"))
        db.softDelete("troncon", u)
        assertEquals(0, db.count("troncon"))
        db.db.rawQuery("SELECT supprime, cree_par, appareil_id FROM troncon WHERE uuid=?", arrayOf(u)).use {
            assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)); assertEquals("Testeur", it.getString(1)); assertEquals("appareil-test", it.getString(2))
        }
        db.db.rawQuery("SELECT COUNT(*) FROM journal WHERE objet_uuid=?", arrayOf(u)).use { it.moveToFirst(); assertEquals(3, it.getInt(0)) }
        db.close()
    }

    @Test fun listesCsvAllerRetour() {
        val db = fresh("csv")
        val csv = db.exportRefsCsv()
        assertTrue(csv.startsWith("liste;code;libelle"))
        assertEquals(1, db.importRefsCsv("liste;code;libelle\nRefUrgence;5;Très urgente (ajout local)\n"))
        assertEquals(6, db.refs("RefUrgence").size)
        db.close()
    }

    @Test fun jeuDeTestEtIndex() {
        val db = fresh("jeu")
        Generator.generate(db, Generator.Volumes(kmDigues = 10, desordres = 200, photos = 300, parcelles = 2000))
        assertEquals(4, db.count("troncon")) // 10 km / 2,5 km
        assertEquals(200, db.count("desordre"))
        assertEquals(2000, db.count("parcelle"))
        val e = LayerEngine(db).apply { rebuild() }
        assertEquals(200, e.count(DLayer.DESORDRE))
        // vue d'ensemble : pas de parcelles (seuil de zoom), tous les tronçons
        val c = Crs.lambert93.unproject(Generator.X0 + 5000, Generator.Y0)
        val all = e.scene(c[0] - 0.3, c[1] - 0.2, c[0] + 0.3, c[1] + 0.2, 12.0, DLayer.entries.toSet())
        assertEquals(4, all.byLayer[DLayer.TRONCON]!!.size)
        assertEquals(null, all.byLayer[DLayer.PARCELLE])
        // vue rapprochée : quelques parcelles seulement (index spatial)
        val near = e.scene(c[0] - 0.003, c[1] - 0.002, c[0] + 0.003, c[1] + 0.002, 16.0, DLayer.entries.toSet())
        val n = near.byLayer[DLayer.PARCELLE]!!.size
        assertTrue("parcelles visibles : $n", n in 1..400)
        db.close()
    }

    @Test fun importShapefileWgs84EtRattachement() {
        val db = fresh("import")
        // 1) tronçon fictif en WGS84 (shapefile + prj + cpg UTF-8)
        val a = Crs.lambert93.unproject(Generator.X0, Generator.Y0); val b = Crs.lambert93.unproject(Generator.X0 + 1000, Generator.Y0)
        val shp = polylineShp(listOf(doubleArrayOf(a[0], a[1], b[0], b[1])))
        val dbf = dbf(listOf("NOM", "ID_ORIG"), listOf(listOf("Tronçon d'essai", "T-01")))
        val wgs = """GEOGCS["GCS_WGS_1984",DATUM["D_WGS_1984",SPHEROID["WGS_1984",6378137.0,298.257223563]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]]"""
        val layer = Shapefile.read("troncons_fictifs", shp, dbf, wgs, "UTF-8")
        assertEquals(4326, layer.epsg)
        assertEquals("Tronçon d'essai", layer.features[0].first["NOM"])
        val m = Importer.guess(layer, Target.TRONCON)
        assertEquals("NOM", m.libelle)
        assertEquals(1, Importer.run(db, layer, m).imported)
        val t = db.query("troncon", listOf("libelle", "longueur")).single()
        assertEquals(1000.0, (t.attrs["longueur"] as Double), 0.5)
        // 2) bornes en Lambert-93, sans tronçon ni PR : rattachement au plus proche et PR calculé
        val pts = polylineShp(emptyList(), points = listOf(doubleArrayOf(Generator.X0 + 250, Generator.Y0 + 8)))
        val bl = Shapefile.read("bornes", pts, dbf(listOf("NUM"), listOf(listOf("B1"))), null, null)
        val r = Importer.run(db, bl, Importer.guess(bl, Target.BORNE))
        assertEquals(1, r.linked)
        val borne = db.query("borne", listOf("pr", "troncon_id")).single()
        assertEquals(250.0, borne.attrs["pr"] as Double, 0.5)
        assertEquals(t.uuid, borne.attrs["troncon_id"])
        // 3) relecture de la base comme un GeoPackage quelconque (même lecteur que pour l'import)
        db.checkpoint()
        val layers = GpkgReader.layers(db.file)
        assertNotNull(layers.firstOrNull { it.name == "troncon" && it.features.size == 1 && it.epsg == 2154 })
        db.close()
    }

    // --- petits écrivains de fichiers de test (données fictives générées à la volée)

    private fun polylineShp(lines: List<DoubleArray>, points: List<DoubleArray> = emptyList()): ByteArray {
        val recs = ArrayList<ByteArray>()
        lines.forEach { xy ->
            val n = xy.size / 2
            val bb = ByteBuffer.allocate(4 + 32 + 8 + 4 + n * 16).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(3); repeat(4) { bb.putDouble(0.0) }; bb.putInt(1); bb.putInt(n); bb.putInt(0)
            xy.forEach { bb.putDouble(it) }
            recs += bb.array()
        }
        points.forEach { p -> recs += ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).putInt(1).putDouble(p[0]).putDouble(p[1]).array() }
        val type = if (points.isNotEmpty()) 1 else 3
        val out = ByteArrayOutputStream()
        val total = 100 + recs.sumOf { 8 + it.size }
        val h = ByteBuffer.allocate(100)
        h.order(ByteOrder.BIG_ENDIAN).putInt(9994); repeat(5) { h.putInt(0) }; h.putInt(total / 2)
        h.order(ByteOrder.LITTLE_ENDIAN).putInt(1000).putInt(type); repeat(8) { h.putDouble(0.0) }
        out.write(h.array())
        recs.forEachIndexed { i, r ->
            out.write(ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(i + 1).putInt(r.size / 2).array()); out.write(r)
        }
        return out.toByteArray()
    }

    private fun dbf(fields: List<String>, rows: List<List<String>>): ByteArray {
        val len = 40
        val headerLen = 32 + 32 * fields.size + 1
        val recLen = 1 + len * fields.size
        val bb = ByteBuffer.allocate(headerLen + recLen * rows.size + 1).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(3); bb.put(126); bb.put(1); bb.put(1); bb.putInt(rows.size); bb.putShort(headerLen.toShort()); bb.putShort(recLen.toShort())
        repeat(20) { bb.put(0) }
        fields.forEach { f ->
            val name = f.toByteArray().copyOf(11); bb.put(name); bb.put('C'.code.toByte()); bb.putInt(0); bb.put(len.toByte()); bb.put(0); repeat(14) { bb.put(0) }
        }
        bb.put(0x0D)
        rows.forEach { r -> bb.put(' '.code.toByte()); r.forEach { v -> val b = v.toByteArray(Charsets.UTF_8); val cell = ByteArray(len) { ' '.code.toByte() }; b.copyInto(cell, 0, 0, minOf(len, b.size)); bb.put(cell) } }
        bb.put(0x1A)
        return bb.array()
    }
}
