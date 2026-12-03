package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.digues.geo.Crs
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LineMerge
import fr.perso.debitsdoubsloue.digues.geo.LinearRef
import fr.perso.debitsdoubsloue.digues.io.GpkgReader
import fr.perso.debitsdoubsloue.digues.io.ImportResult
import fr.perso.debitsdoubsloue.digues.io.Importer
import fr.perso.debitsdoubsloue.digues.io.SourceLayer
import fr.perso.debitsdoubsloue.digues.io.Target
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Logique d'import pure (sans Android) : données fictives uniquement. */
class DiguesImportLogicTest {
    private fun layer(name: String, g: Geom) = SourceLayer(name, 2154, listOf("nom"), listOf(mapOf<String, Any?>("nom" to "x") to g))
    private val line = Geom.Line(doubleArrayOf(0.0, 0.0, 10.0, 0.0))
    private val poly = Geom.Polygon(listOf(doubleArrayOf(0.0, 0.0, 10.0, 0.0, 10.0, 10.0, 0.0, 0.0)))

    // point 3 : « syst » dans le nom → système d'endiguement, même pour une ligne
    @Test fun typeProposeSelonLeNom() {
        assertEquals(Target.SYSTEME, Importer.suggestTarget(layer("Systemes_endiguement", line)))
        assertEquals(Target.SYSTEME, Importer.suggestTarget(layer("SE_syst_fictifs", poly)))
        assertEquals(Target.SYSTEME, Importer.suggestTarget(layer("zones", poly)))
        assertEquals(Target.DIGUE, Importer.suggestTarget(layer("digues", line)))
        assertEquals(Target.TRONCON, Importer.suggestTarget(layer("troncons_digue", line)))
        assertEquals(Target.BORNE, Importer.suggestTarget(layer("bornes_syst", Geom.Point(1.0, 1.0))))
    }

    // point 2 : projection reconnue par le WKT quand l'organisme n'est pas EPSG
    @Test fun projectionDepuisLaDefinitionWkt() {
        assertEquals(2154, GpkgReader.srsOf("EPSG", "2154", null))
        val l93 = """PROJCS["RGF93 / Lambert-93",GEOGCS["RGF93",DATUM["Reseau_Geodesique_Francais_1993",SPHEROID["GRS 1980",6378137,298.257222101]],PRIMEM["Greenwich",0],UNIT["degree",0.0174532925199433]],PROJECTION["Lambert_Conformal_Conic_2SP"],PARAMETER["standard_parallel_1",49],PARAMETER["standard_parallel_2",44],PARAMETER["latitude_of_origin",46.5],PARAMETER["central_meridian",3],PARAMETER["false_easting",700000],PARAMETER["false_northing",6600000],UNIT["metre",1]]"""
        assertEquals(2154, GpkgReader.srsOf("NONE", "100000", l93))
        assertEquals(2154, GpkgReader.srsOf("IGNF", "LAMB93", "PROJCS[\"RGF93_Lambert_93\",GEOGCS[\"GCS_RGF_1993\"]]"))
        assertEquals(3946, GpkgReader.srsOf(null, null, "PROJCS[\"RGF93_CC46\",GEOGCS[\"RGF93\"]]"))
        assertEquals(4326, GpkgReader.srsOf("custom", "1", "GEOGCS[\"WGS 84\",DATUM[\"WGS_1984\"]]"))
        assertNull(GpkgReader.srsOf("NONE", "0", "undefined"))
        assertNull(GpkgReader.srsOf("NONE", "0", null))
    }

    // point 4 : parties remises dans l'ordre et dans le bon sens, interruptions mesurées
    @Test fun assemblageDesParties() {
        val a = doubleArrayOf(0.0, 0.0, 100.0, 0.0, 200.0, 0.0) // la plus longue : son sens est gardé
        val b = doubleArrayOf(300.0, 0.0, 250.0, 0.0, 200.0, 0.0) // à retourner, jointive avec a
        val c = doubleArrayOf(-10.0, 0.0, -50.0, 0.0) // avant a, à retourner, 10 m de trou
        val d = doubleArrayOf(303.0, 0.0, 350.0, 0.0) // après b, 3 m de trou
        val r = LineMerge.merge(listOf(d, b, c, a))
        assertArrayEquals(
            doubleArrayOf(-50.0, 0.0, -10.0, 0.0, 0.0, 0.0, 100.0, 0.0, 200.0, 0.0, 250.0, 0.0, 300.0, 0.0, 303.0, 0.0, 350.0, 0.0),
            r.xy, 1e-9,
        )
        assertEquals(listOf(10.0, 0.0, 3.0), r.gaps.map { Math.round(it * 10) / 10.0 })
        assertEquals(listOf(10.0), r.gapsOver(Importer.MAX_GAP))
        assertEquals(400.0, LinearRef.length(r.xy), 1e-9) // 13 m de raccords + 387 m de lignes
        // une seule partie : inchangée
        assertArrayEquals(a, LineMerge.merge(listOf(a)).xy, 0.0)
    }

    // point 6 : titre du bandeau d'avertissement
    @Test fun bandeauAvertissements() {
        assertNull(ImportResult(3, 3, emptyList()).warningTitle())
        assertTrue(ImportResult(3, 0, listOf("x")).warningTitle()!!.startsWith("1 avertissement"))
        val r = ImportResult(3, 0, listOf("a", "b"), warningCount = 7)
        assertTrue(r.hasWarnings)
        assertTrue(r.warningTitle()!!.startsWith("7 avertissements"))
    }

    @Test fun crsSupporte() = assertTrue(Crs.supported(3946))
}
