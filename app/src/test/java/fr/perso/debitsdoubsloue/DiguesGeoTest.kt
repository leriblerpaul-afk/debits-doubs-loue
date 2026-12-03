package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.digues.geo.BBox
import fr.perso.debitsdoubsloue.digues.geo.Crs
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.GpkgGeom
import fr.perso.debitsdoubsloue.digues.geo.LinearRef
import fr.perso.debitsdoubsloue.digues.geo.RTree
import fr.perso.debitsdoubsloue.digues.geo.Wkb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DiguesGeoTest {
    @Test fun lambert93Origin() {
        val p = Crs.lambert93.project(3.0, 46.5)
        assertEquals(700000.0, p[0], 0.01)
        assertEquals(6600000.0, p[1], 0.01)
    }

    @Test fun lambert93KnownPoint() {
        // Valeurs de référence calculées par PROJ (EPSG:4326 → EPSG:2154)
        val p = Crs.lambert93.project(6.02, 47.24)
        assertEquals(928_403.972, p[0], 0.05)
        assertEquals(6_686_556.893, p[1], 0.05)
        val eiffel = Crs.lambert93.project(2.2945, 48.8584)
        assertEquals(648_237.302, eiffel[0], 0.05); assertEquals(6_862_271.682, eiffel[1], 0.05)
        val back = Crs.lambert93.unproject(p[0], p[1])
        assertEquals(6.02, back[0], 1e-8); assertEquals(47.24, back[1], 1e-8)
    }

    @Test fun cc47RoundTrip() {
        val ll = doubleArrayOf(6.02, 47.24)
        val l93 = Crs.toL93(4326, ll)
        val cc = fr.perso.debitsdoubsloue.digues.geo.LambertConic(47.0, 46.25, 47.75, 3.0, 1700000.0, 6200000.0).project(6.02, 47.24)
        assertEquals(1_928_584.382, cc[0], 0.05); assertEquals(6_231_085.870, cc[1], 0.05)
        val viaCc = Crs.toL93(3947, cc)
        assertEquals(l93[0], viaCc[0], 0.01); assertEquals(l93[1], viaCc[1], 0.01)
    }

    @Test fun prjDetection() {
        assertEquals(2154, Crs.fromWkt("""PROJCS["RGF93_Lambert_93",GEOGCS["GCS_RGF_1993",DATUM["D_RGF_1993"]]]"""))
        assertEquals(3947, Crs.fromWkt("""PROJCS["RGF93_CC47",GEOGCS["GCS_RGF_1993"]]"""))
        assertEquals(4326, Crs.fromWkt("""GEOGCS["GCS_WGS_1984",DATUM["D_WGS_1984"]]"""))
    }

    @Test fun wkbAndGpkgRoundTrip() {
        val g = Geom.Multi(5, listOf(Geom.Line(doubleArrayOf(0.0, 0.0, 10.0, 5.0)), Geom.Line(doubleArrayOf(20.0, 20.0, 30.0, 25.0))))
        val b = GpkgGeom.encode(g, 2154)
        assertEquals(2154, GpkgGeom.srsId(b))
        assertEquals(BBox(0.0, 0.0, 30.0, 25.0), GpkgGeom.bbox(b))
        val back = GpkgGeom.decode(b) as Geom.Multi
        assertEquals(2, back.parts.size)
        assertEquals(25.0, (back.parts[1] as Geom.Line).xy[3], 0.0)
        val p = GpkgGeom.decode(GpkgGeom.encode(Geom.Point(1.5, 2.5), 2154)) as Geom.Point
        assertEquals(2.5, p.y, 0.0)
        // WKB avec Z (ISO 1002) : la 3e dimension est ignorée
        val bb = java.nio.ByteBuffer.allocate(9 + 2 * 24).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.put(1); bb.putInt(1002); bb.putInt(2); bb.putDouble(1.0); bb.putDouble(2.0); bb.putDouble(99.0); bb.putDouble(3.0); bb.putDouble(4.0); bb.putDouble(99.0)
        val z = Wkb.read(bb.array()) as Geom.Line
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0), z.xy.toList())
    }

    @Test fun rtreeMatchesBruteForce() {
        val r = Random(7)
        val n = 20_000
        val boxes = Array(n) { val x = r.nextDouble(0.0, 10_000.0); val y = r.nextDouble(0.0, 10_000.0); BBox(x, y, x + r.nextDouble(1.0, 50.0), y + r.nextDouble(1.0, 50.0)) }
        val ids = LongArray(n) { it.toLong() + 1 }
        val tree = RTree.build(ids, boxes)
        repeat(50) {
            val x = r.nextDouble(0.0, 9_000.0); val y = r.nextDouble(0.0, 9_000.0)
            val q = BBox(x, y, x + r.nextDouble(10.0, 1500.0), y + r.nextDouble(10.0, 1500.0))
            val expected = ids.filterIndexed { i, _ -> boxes[i].intersects(q) }.toSet()
            assertEquals(expected, tree.search(q).toSet())
        }
        assertTrue(RTree.build(LongArray(0), emptyArray()).search(BBox(0.0, 0.0, 1.0, 1.0)).isEmpty())
        assertEquals(listOf(9L), RTree.build(longArrayOf(9), arrayOf(BBox(1.0, 1.0, 2.0, 2.0))).search(BBox(0.0, 0.0, 5.0, 5.0)))
    }

    @Test fun linearReferencing() {
        val line = doubleArrayOf(0.0, 0.0, 100.0, 0.0, 100.0, 100.0)
        assertEquals(200.0, LinearRef.length(line), 1e-9)
        val p = LinearRef.project(line, 50.0, 10.0)
        assertEquals(50.0, p.pr, 1e-9); assertEquals(10.0, p.distance, 1e-9); assertEquals(1, p.side) // à gauche
        val q = LinearRef.project(line, 110.0, 50.0)
        assertEquals(150.0, q.pr, 1e-9); assertEquals(-1, q.side) // à droite
        assertEquals(listOf(100.0, 50.0), LinearRef.pointAt(line, 150.0).toList())
        val b = LinearRef.borneRef(listOf(0.0, 100.0, 200.0), 150.0)!!
        assertEquals(1, b.borneIndex); assertTrue(b.aval); assertEquals(50.0, b.distance, 1e-9)
        val c = LinearRef.borneRef(listOf(100.0, 200.0), 30.0)!!
        assertEquals(0, c.borneIndex); assertTrue(!c.aval); assertEquals(70.0, c.distance, 1e-9)
    }
}
