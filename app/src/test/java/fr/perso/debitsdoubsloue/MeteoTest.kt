package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.meteo.GeoTiff
import fr.perso.debitsdoubsloue.meteo.Grid
import fr.perso.debitsdoubsloue.meteo.PrecipColors
import fr.perso.debitsdoubsloue.meteo.PrecipUnits
import fr.perso.debitsdoubsloue.meteo.RateLimiter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

/** Générateur de petits GeoTIFF de test (une bande, une seule bande de lignes). */
object TiffWriter {
    fun write(
        w: Int, h: Int, data: FloatArray,
        bits: Int = 32, sampleFormat: Int = 3, compression: Int = 1, predictor: Int = 1,
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN, noData: String? = null,
        west: Double = 5.0, north: Double = 47.5, d: Double = 0.025,
    ): ByteArray {
        val bps = bits / 8
        val raw = ByteBuffer.allocate(w * h * bps).order(order)
        data.forEach { v ->
            when {
                sampleFormat == 3 && bits == 32 -> raw.putFloat(v)
                bits == 16 -> raw.putShort(v.toInt().toShort())
                bits == 32 -> raw.putInt(v.toInt())
                else -> raw.put(v.toInt().toByte())
            }
        }
        var pix = raw.array()
        if (predictor == 2) {
            val bb = ByteBuffer.wrap(pix.copyOf()).order(order)
            for (y in 0 until h) for (x in w - 1 downTo 1) {
                val p = (y * w + x) * bps; val q = p - bps
                when (bps) { 2 -> bb.putShort(p, (bb.getShort(p) - bb.getShort(q)).toShort()); 4 -> bb.putInt(p, bb.getInt(p) - bb.getInt(q)); 1 -> bb.put(p, (bb.get(p) - bb.get(q)).toByte()) }
            }
            pix = bb.array()
        }
        if (predictor == 3) {
            // octets de poids fort d'abord, entrelacés par plan, puis différences horizontales
            val be = ByteBuffer.allocate(pix.size).order(ByteOrder.BIG_ENDIAN); data.forEach { be.putFloat(it) }
            val src = be.array(); val out = ByteArray(src.size); val rowLen = w * bps
            for (y in 0 until h) {
                val base = y * rowLen
                for (s in 0 until w) for (b in 0 until bps) out[base + b * w + s] = src[base + s * bps + b]
                for (i in rowLen - 1 downTo 1) out[base + i] = (out[base + i] - out[base + i - 1]).toByte()
            }
            pix = out
        }
        val strip = when (compression) {
            8 -> { val def = Deflater(); def.setInput(pix); def.finish(); val o = ByteArrayOutputStream(); val t = ByteArray(4096); while (!def.finished()) o.write(t, 0, def.deflate(t)); o.toByteArray() }
            5 -> lzw(pix)
            else -> pix
        }
        // Mise en page : en-tête (8) | données | IFD | valeurs hors IFD
        val entries = mutableListOf<Triple<Int, Int, Any>>() // tag, type, valeur
        entries += Triple(256, 3, intArrayOf(w)); entries += Triple(257, 3, intArrayOf(h))
        entries += Triple(258, 3, intArrayOf(bits)); entries += Triple(259, 3, intArrayOf(compression))
        entries += Triple(262, 3, intArrayOf(1)); entries += Triple(273, 4, intArrayOf(8))
        entries += Triple(277, 3, intArrayOf(1)); entries += Triple(278, 3, intArrayOf(h))
        entries += Triple(279, 4, intArrayOf(strip.size)); entries += Triple(317, 3, intArrayOf(predictor))
        entries += Triple(339, 3, intArrayOf(sampleFormat))
        entries += Triple(33550, 12, doubleArrayOf(d, d, 0.0))
        entries += Triple(33922, 12, doubleArrayOf(0.0, 0.0, 0.0, west, north, 0.0))
        if (noData != null) entries += Triple(42113, 2, noData + "\u0000")
        entries.sortBy { it.first }
        val ifdOff = 8 + strip.size + (strip.size % 2)
        val extraStart = ifdOff + 2 + entries.size * 12 + 4
        val extra = ByteBuffer.allocate(4096).order(order)
        val ifd = ByteBuffer.allocate(2 + entries.size * 12 + 4).order(order)
        ifd.putShort(entries.size.toShort())
        for ((tag, type, v) in entries) {
            ifd.putShort(tag.toShort()); ifd.putShort(type.toShort())
            when (v) {
                is IntArray -> { ifd.putInt(v.size); if (type == 3) { ifd.putShort(v[0].toShort()); ifd.putShort(0) } else ifd.putInt(v[0]) }
                is DoubleArray -> { ifd.putInt(v.size); ifd.putInt(extraStart + extra.position()); v.forEach { extra.putDouble(it) } }
                is String -> { val b = v.toByteArray(); ifd.putInt(b.size); if (b.size <= 4) { ifd.put(b.copyOf(4)) } else { ifd.putInt(extraStart + extra.position()); extra.put(b) } }
            }
        }
        ifd.putInt(0)
        val out = ByteArrayOutputStream()
        val head = ByteBuffer.allocate(8).order(order)
        head.put(if (order == ByteOrder.LITTLE_ENDIAN) 'I'.code.toByte() else 'M'.code.toByte())
        head.put(if (order == ByteOrder.LITTLE_ENDIAN) 'I'.code.toByte() else 'M'.code.toByte())
        head.putShort(42); head.putInt(ifdOff)
        out.write(head.array()); out.write(strip); if (strip.size % 2 == 1) out.write(0)
        out.write(ifd.array()); out.write(extra.array(), 0, extra.position())
        return out.toByteArray()
    }

    private fun lzw(data: ByteArray): ByteArray {
        val bits = ArrayList<Boolean>()
        fun emit(code: Int, len: Int) { for (i in len - 1 downTo 0) bits.add((code shr i) and 1 == 1) }
        val dict = HashMap<List<Byte>, Int>()
        fun reset() { dict.clear(); for (i in 0 until 256) dict[listOf(i.toByte())] = i }
        reset(); var next = 258; var len = 9
        emit(256, len)
        var w = listOf<Byte>()
        for (b in data) {
            val wc = w + b
            if (dict.containsKey(wc)) { w = wc } else {
                emit(dict[w]!!, len)
                dict[wc] = next++
                if (next + 1 >= 512 && len == 9) len = 10 else if (next + 1 >= 1024 && len == 10) len = 11 else if (next + 1 >= 2048 && len == 11) len = 12
                w = listOf(b)
            }
        }
        if (w.isNotEmpty()) emit(dict[w]!!, len)
        emit(257, len)
        val out = ByteArray((bits.size + 7) / 8)
        bits.forEachIndexed { i, b -> if (b) out[i / 8] = (out[i / 8].toInt() or (1 shl (7 - i % 8))).toByte() }
        return out
    }
}

class GeoTiffTest {
    private val w = 5; private val h = 3
    private val data = FloatArray(w * h) { it * 0.5f }

    private fun check(bytes: ByteArray, expected: FloatArray = data) {
        val g = GeoTiff.decode(bytes)
        assertEquals(w, g.width); assertEquals(h, g.height)
        assertArrayEquals(expected, g.values, 1e-5f)
        assertEquals(5.0, g.west, 1e-9); assertEquals(47.5, g.north, 1e-9); assertEquals(0.025, g.dLon, 1e-12)
    }

    @Test fun float32Uncompressed() = check(TiffWriter.write(w, h, data))
    @Test fun float32BigEndian() = check(TiffWriter.write(w, h, data, order = ByteOrder.BIG_ENDIAN))
    @Test fun float32Deflate() = check(TiffWriter.write(w, h, data, compression = 8))
    @Test fun float32DeflateFloatPredictor() = check(TiffWriter.write(w, h, data, compression = 8, predictor = 3))
    @Test fun float32Lzw() = check(TiffWriter.write(w, h, data, compression = 5))
    @Test fun int16DeflateHorizontalPredictor() {
        val ints = FloatArray(w * h) { (it * 7 - 20).toFloat() }
        check(TiffWriter.write(w, h, ints, bits = 16, sampleFormat = 2, compression = 8, predictor = 2), ints)
    }
    @Test fun noDataBecomesNaN() {
        val d = data.copyOf().also { it[3] = -9999f }
        val g = GeoTiff.decode(TiffWriter.write(w, h, d, noData = "-9999"))
        assertTrue(g.values[3].isNaN())
        assertEquals(1.0f, g.values[2], 1e-6f)
    }
    @Test fun geoLookup() {
        val g = GeoTiff.decode(TiffWriter.write(w, h, data))
        // maille (x=2, y=1) : lon 5,05–5,075 ; lat 47,475–47,45
        assertEquals(data[1 * w + 2], g.valueAt(5.06, 47.46)!!, 1e-6f)
        assertNull(g.valueAt(4.9, 47.4))
    }
    @Test(expected = GeoTiff.FormatException::class) fun rejectsNonTiff() { GeoTiff.decode("hello world".toByteArray()) }
}

class PrecipMathTest {
    private fun grid(vararg v: Float) = Grid(v.size, 1, 5.0, 47.0, 0.1, 0.1, v)

    @Test fun cumulFromRunAccumulations() {
        val at6 = grid(10f, 2f, Float.NaN, 5f)
        val at3 = grid(4f, 2.5f, 1f, 5f)
        val d = Grid.difference(at6, at3)
        assertEquals(6f, d.values[0], 1e-6f)
        assertEquals(0f, d.values[1], 1e-6f) // jamais négatif
        assertTrue(d.values[2].isNaN())
        assertEquals(0f, d.values[3], 1e-6f)
        assertEquals(10f, Grid.difference(at6, null).values[0], 1e-6f)
    }

    @Test fun cumulBySum() {
        val s = Grid.sum(listOf(grid(1f, 2f), grid(0.5f, 0f), grid(2f, 1f)))!!
        assertArrayEquals(floatArrayOf(3.5f, 3f), s.values, 1e-6f)
        assertNull(Grid.sum(emptyList()))
    }

    @Test fun units() {
        assertEquals(12f, PrecipUnits.kgm2ToMm(12f), 0f)
        assertEquals(3.6f, PrecipUnits.rateToMmPerHour(0.001f), 1e-5f)
    }

    @Test fun colorScales() {
        assertEquals(0, PrecipColors.color(0.05f, cumul = false))
        assertEquals(0, PrecipColors.color(Float.NaN, cumul = false))
        val light = PrecipColors.color(0.2f, cumul = false)
        val heavy = PrecipColors.color(60f, cumul = false)
        assertTrue(light != 0 && heavy != 0 && light != heavy)
        assertEquals(PrecipColors.color(12f, true), PrecipColors.color(14.9f, true)) // même classe 10–15 mm
        assertEquals(0x80, (PrecipColors.color(5f, true, alpha = 0.5f) ushr 24) and 0xFF)
        assertEquals(PrecipColors.INTENSITY.size, PrecipColors.colors(false).size)
        assertEquals(PrecipColors.CUMUL.size, PrecipColors.colors(true).size)
    }
}

class RateLimiterTest {
    @Test fun spacingAndQuota() = runTest {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val rl = RateLimiter(maxPerMinute = 3, minSpacingMs = 250, clock = { now }, sleeper = { sleeps += it; now += it })
        rl.acquire(); rl.acquire(); rl.acquire()
        assertEquals(listOf(250L, 250L), sleeps)    // espacement minimal
        rl.acquire()                                 // 4e requête : attendre la fin de la minute glissante
        assertEquals(60_000L, now)
        rl.penalize(5_000)
        val before = now
        rl.acquire()
        assertTrue(now - before >= 5_000)           // pause après 429
    }
}

/** Petit écrivain GRIB2 (simple packing) pour les tests. */
object GribWriter {
    fun write(ni: Int, nj: Int, values: DoubleArray, la1: Double, lo1: Double, d: Double, scan: Int = 0, nbits: Int = 16, e: Int = -10, bitmap: BooleanArray? = null): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun sec(num: Int, body: ByteArray) {
            val bb = ByteBuffer.allocate(5 + body.size); bb.putInt(5 + body.size); bb.put(num.toByte()); bb.put(body); out.write(bb.array())
        }
        fun sm32(v: Long): Int = if (v < 0) ((-v).toInt() or Int.MIN_VALUE) else v.toInt()
        val la2 = if (scan and 0x40 != 0) la1 + (nj - 1) * d else la1 - (nj - 1) * d
        val lo2 = lo1 + (ni - 1) * d
        out.write(byteArrayOf('G'.code.toByte(), 'R'.code.toByte(), 'I'.code.toByte(), 'B'.code.toByte(), 0, 0, 0, 2) + ByteArray(8))
        sec(1, ByteArray(16))
        val s3 = ByteBuffer.allocate(67) // octets 6..72
        s3.put(0); s3.putInt(ni * nj); s3.put(0); s3.put(0); s3.putShort(0) // 6..14
        s3.position(30 - 5); s3.putInt(ni); s3.putInt(nj)
        s3.position(46 - 5); s3.putInt(sm32((la1 * 1e6).toLong())); s3.putInt(sm32((lo1 * 1e6).toLong())); s3.put(48)
        s3.putInt(sm32((la2 * 1e6).toLong())); s3.putInt(sm32((lo2 * 1e6).toLong()))
        s3.putInt((d * 1e6).toInt()); s3.putInt((d * 1e6).toInt()); s3.put(scan.toByte())
        sec(3, s3.array())
        sec(4, ByteArray(29))
        val present = values.indices.filter { bitmap?.get(it) ?: true }
        val s5 = ByteBuffer.allocate(16); s5.putInt(present.size); s5.putShort(0); s5.putFloat(0f)
        s5.putShort((if (e < 0) (-e or 0x8000) else e).toShort()); s5.putShort(0); s5.put(nbits.toByte()); s5.put(0)
        sec(5, s5.array())
        if (bitmap == null) sec(6, byteArrayOf(255.toByte())) else {
            val bm = ByteArray((values.size + 7) / 8); bitmap.forEachIndexed { i, v -> if (v) bm[i / 8] = (bm[i / 8].toInt() or (1 shl (7 - i % 8))).toByte() }
            sec(6, byteArrayOf(0) + bm)
        }
        val bits = java.util.BitSet(); var pos = 0
        for (i in present) { val x = Math.round(values[i] / Math.pow(2.0, e.toDouble())); for (k in nbits - 1 downTo 0) { if ((x shr k) and 1L == 1L) bits.set(pos); pos++ } }
        val data = ByteArray((pos + 7) / 8); for (i in 0 until pos) if (bits[i]) data[i / 8] = (data[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
        sec(7, data)
        out.write("7777".toByteArray())
        return out.toByteArray()
    }
}

class Grib2Test {
    private val ni = 4; private val nj = 3
    private val v = DoubleArray(ni * nj) { it * 0.25 }

    @Test fun simplePackingNorthToSouth() {
        val g = fr.perso.debitsdoubsloue.meteo.Grib2.decode(GribWriter.write(ni, nj, v, la1 = 47.95, lo1 = 4.855, d = 0.01))
        assertEquals(4, g.width); assertEquals(3, g.height)
        assertArrayEquals(v.map { it.toFloat() }.toFloatArray(), g.values, 1e-3f)
        assertEquals(4.85, g.west, 1e-6); assertEquals(47.955, g.north, 1e-6)
        assertEquals(v[1 * ni + 2].toFloat(), g.valueAt(4.876, 47.94)!!, 1e-3f)
    }

    @Test fun southToNorthIsFlipped() {
        // ligne 0 du fichier = sud
        val g = fr.perso.debitsdoubsloue.meteo.Grib2.decode(GribWriter.write(ni, nj, v, la1 = 46.5, lo1 = 4.85, d = 0.01, scan = 0x40))
        assertEquals(v[2 * ni].toFloat(), g.values[0], 1e-3f) // nord-ouest = dernière ligne du fichier
    }

    @Test fun bitmapGivesNaN() {
        val bm = BooleanArray(ni * nj) { it != 5 }
        val g = fr.perso.debitsdoubsloue.meteo.Grib2.decode(GribWriter.write(ni, nj, v, 47.95, 4.85, 0.01, bitmap = bm))
        assertTrue(g.values[5].isNaN())
        assertEquals(v[6].toFloat(), g.values[6], 1e-3f)
    }

    @Test(expected = fr.perso.debitsdoubsloue.meteo.Grib2.FormatException::class)
    fun rejectsGarbage() { fr.perso.debitsdoubsloue.meteo.Grib2.decode(ByteArray(40)) }
}

/** Fichiers réels Météo-France (AROME, PT1H, même champ en GRIB2 et en GeoTIFF float64). */
class RealMeteoFilesTest {
    private fun res(n: String) = javaClass.classLoader!!.getResourceAsStream(n).readBytes()

    @Test fun gribAndTiffAgree() {
        val g = fr.perso.debitsdoubsloue.meteo.Grib2.decode(res("arome_pt1h.grb"))
        val t = GeoTiff.decode(res("arome_pt1h.tif"))
        assertEquals(261, g.width); assertEquals(146, g.height)
        assertEquals(t.width, g.width); assertEquals(t.height, g.height)
        assertEquals(t.west, g.west, 1e-4); assertEquals(t.north, g.north, 1e-4)
        for (i in g.values.indices) assertEquals(t.values[i], g.values[i], 1e-4f)
        assertEquals(4.845, t.west, 1e-6); assertEquals(47.955, t.north, 1e-6) // centres de mailles (PixelIsPoint)
    }
}

class MeteoParsersTest {
    private fun res(n: String) = javaClass.classLoader!!.getResourceAsStream(n).readBytes()

    @Test fun vigilanceDoubsJura() {
        val v = fr.perso.debitsdoubsloue.meteo.MeteoRepository.parseVigilance(res("vigilance.json").decodeToString())
        assertEquals(setOf("25", "39"), v.map { it.dept }.toSet())
        assertEquals(4, v.size) // aujourd'hui et demain pour chaque département
        assertTrue(v.all { it.color in 1..4 })
        assertTrue(v.any { it.period == "demain" })
    }

    @Test fun radarRelayFormat() {
        val p = fr.perso.debitsdoubsloue.meteo.MeteoRepository.parseRadar(res("radar_q15.bin.gz"))
        assertEquals(24, p.grids.size)
        val g = p.grids.last()
        assertEquals(261, g.width); assertEquals(146, g.height)
        assertEquals(4.845, g.west, 1e-6); assertEquals(47.955, g.north, 1e-6)
        assertEquals(0, p.ends.last() % 900) // fin alignée sur le quart d'heure
        assertEquals(1, p.counts.last())       // une image 5 min dans le quart d'heure en cours
        assertTrue(p.grids.first().values.all { it.isNaN() }) // pas encore de données il y a 6 h
    }
}

class AlertLogicTest {
    private val L = fr.perso.debitsdoubsloue.vigicrues.AlertLogic
    private fun fp(t: Long, v: Double) = fr.perso.debitsdoubsloue.vigicrues.ForecastPoint(t, null, v, null)

    @Test fun crossingUpNotifiesOnce() {
        val r1 = L.evaluate(3.0, wasAbove = false, latest = 3.1, forecast = emptyList(), lastForecastNotified = null)
        assertTrue(r1.above && r1.notifyUp && !r1.notifyDown)
        val r2 = L.evaluate(3.0, wasAbove = true, latest = 3.2, forecast = emptyList(), lastForecastNotified = null)
        assertTrue(r2.above && !r2.notifyUp)
    }

    @Test fun hysteresisOnTheWayDown() {
        assertTrue(L.evaluate(3.0, true, 2.97, emptyList(), null).above)       // dans la marge de 2 %
        val down = L.evaluate(3.0, true, 2.90, emptyList(), null)
        assertTrue(!down.above && down.notifyDown)
    }

    @Test fun unknownValueKeepsState() {
        val r = L.evaluate(3.0, true, null, emptyList(), null)
        assertTrue(r.above && !r.notifyDown && !r.notifyUp)
    }

    @Test fun forecastWarningNotRepeated() {
        val fc = listOf(fp(1000, 2.5), fp(4600, 3.2), fp(8200, 3.6))
        val r = L.evaluate(3.0, false, 2.4, fc, null)
        assertTrue(r.notifyForecast); assertEquals(4600L, r.forecastHit!!.t)
        assertTrue(!L.evaluate(3.0, false, 2.4, fc, 4600).notifyForecast)
        // dépassement prévu nettement plus tôt : nouvelle alerte
        assertTrue(L.evaluate(3.0, false, 2.4, listOf(fp(100, 3.1)), 20_000).notifyForecast)
    }

    @Test fun vigilanceChangesOnFollowedSections() {
        val now = mapOf("RS41" to ("Loue" to 3), "RS32" to ("Doubs" to 1), "RS70" to ("Doubs aval" to 2), "X" to ("Ailleurs" to 4))
        val ch = L.vigilanceChanges(mapOf("RS41" to 2, "RS32" to 2, "RS70" to 1), now, setOf("RS41", "RS32", "RS70"), minLevel = 2)
        assertEquals(setOf("RS41", "RS32", "RS70"), ch.map { it.troncon }.toSet())
        assertTrue(ch.first { it.troncon == "RS32" }.to == 1) // fin de vigilance signalée
        assertTrue(L.vigilanceChanges(emptyMap(), now, setOf("RS70"), minLevel = 3).isEmpty()) // jaune ignoré si seuil orange
    }
}

class VigicruesParseTest {
    @Test fun forecastFormat() {
        val json = """{"Simul":{"CdStationHydro":"M800001010","GrdSimul":"H","DtProdSimul":"2026-12-02T10:36:20+00:00","CommentSimul":"",
            "Prevs":[{"DtPrev":"2026-12-02T20:20:00+00:00","ResMinPrev":4.06,"ResMoyPrev":4.21,"ResMaxPrev":4.35},
                     {"DtPrev":"2026-12-02T20:10:00+00:00","ResMinPrev":3.93,"ResMoyPrev":4.07,"ResMaxPrev":4.21}]}}"""
        val f = fr.perso.debitsdoubsloue.vigicrues.VigicruesApi.parseForecast(json, "H")
        assertEquals(2, f.points.size)
        assertEquals(4.07, f.points.first().mean, 1e-9) // triée par date
        assertEquals(4.35, f.points.last().max!!, 1e-9)
        assertTrue(f.comment == null)
        assertTrue(fr.perso.debitsdoubsloue.vigicrues.VigicruesApi.parseForecast("""{"Simul":{"Prevs":[]}}""", "Q").points.isEmpty())
    }

    @Test fun relayVigilanceFormat() {
        val (upd, t) = fr.perso.debitsdoubsloue.vigicrues.VigicruesApi.parseVigilance("""{"updated":"2026-12-02T21:04:14+00:00","t":{"RS41":["Loue",3],"RS32":["Doubs de l'Arcier à la Loue",1]}}""")
        assertTrue(upd != null)
        assertEquals("Loue" to 3, t["RS41"])
    }

    @Test fun floodYear() {
        assertEquals("2018", fr.perso.debitsdoubsloue.vigicrues.HistoricFlood("Crue du 23/01/2018", 2.56, 613.0).year)
        assertEquals("1910", fr.perso.debitsdoubsloue.vigicrues.HistoricFlood("Crue de janvier 1910", 8.48, null).year)
    }
}
