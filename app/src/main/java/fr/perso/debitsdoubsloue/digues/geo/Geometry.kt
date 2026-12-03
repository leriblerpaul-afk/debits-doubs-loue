package fr.perso.debitsdoubsloue.digues.geo

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** Rectangle englobant (coordonnées de la couche, ici Lambert-93). */
data class BBox(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
    fun intersects(o: BBox) = minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY
    fun expand(m: Double) = BBox(minX - m, minY - m, maxX + m, maxY + m)
    val width get() = maxX - minX
    val height get() = maxY - minY
    companion object {
        fun of(xy: DoubleArray): BBox {
            var a = Double.MAX_VALUE; var b = Double.MAX_VALUE; var c = -Double.MAX_VALUE; var d = -Double.MAX_VALUE
            var i = 0
            while (i < xy.size) { a = min(a, xy[i]); c = max(c, xy[i]); b = min(b, xy[i + 1]); d = max(d, xy[i + 1]); i += 2 }
            return BBox(a, b, c, d)
        }
    }
}

/**
 * Géométrie 2D simple. Les coordonnées sont rangées à plat (x0, y0, x1, y1…).
 * Un polygone = liste d'anneaux ; les « multi » = listes de parties.
 */
sealed interface Geom {
    val bbox: BBox
    data class Point(val x: Double, val y: Double) : Geom { override val bbox get() = BBox(x, y, x, y) }
    class Line(val xy: DoubleArray) : Geom { override val bbox by lazy { BBox.of(xy) } }
    class Polygon(val rings: List<DoubleArray>) : Geom { override val bbox by lazy { BBox.of(rings.first()) } }
    class Multi(val kind: Int, val parts: List<Geom>) : Geom {
        override val bbox by lazy {
            parts.map { it.bbox }.reduce { a, b -> BBox(min(a.minX, b.minX), min(a.minY, b.minY), max(a.maxX, b.maxX), max(a.maxY, b.maxY)) }
        }
    }

    fun map(f: (DoubleArray) -> DoubleArray): Geom = when (this) {
        is Point -> f(doubleArrayOf(x, y)).let { Point(it[0], it[1]) }
        is Line -> Line(f(xy))
        is Polygon -> Polygon(rings.map(f))
        is Multi -> Multi(kind, parts.map { it.map(f) })
    }

    /** Lignes (pour un tronçon importé en MultiLineString, on prend les parties bout à bout). */
    fun lines(): List<DoubleArray> = when (this) {
        is Line -> listOf(xy)
        is Multi -> parts.flatMap { it.lines() }
        else -> emptyList()
    }

    val typeName: String get() = when (this) {
        is Point -> "POINT"; is Line -> "LINESTRING"; is Polygon -> "POLYGON"
        is Multi -> when (kind) { 4 -> "MULTIPOINT"; 5 -> "MULTILINESTRING"; 6 -> "MULTIPOLYGON"; else -> "GEOMETRYCOLLECTION" }
    }
}

/** Lecture / écriture WKB (2D ; Z et M ignorés à la lecture) et en-tête binaire GeoPackage. */
object Wkb {
    fun write(g: Geom): ByteArray {
        val size = sizeOf(g)
        val bb = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        put(bb, g)
        return bb.array()
    }

    private fun sizeOf(g: Geom): Int = when (g) {
        is Geom.Point -> 21
        is Geom.Line -> 9 + g.xy.size * 8
        is Geom.Polygon -> 9 + g.rings.sumOf { 4 + it.size * 8 }
        is Geom.Multi -> 9 + g.parts.sumOf { sizeOf(it) }
    }

    private fun put(bb: ByteBuffer, g: Geom) {
        bb.put(1)
        when (g) {
            is Geom.Point -> { bb.putInt(1); bb.putDouble(g.x); bb.putDouble(g.y) }
            is Geom.Line -> { bb.putInt(2); bb.putInt(g.xy.size / 2); g.xy.forEach { bb.putDouble(it) } }
            is Geom.Polygon -> { bb.putInt(3); bb.putInt(g.rings.size); g.rings.forEach { r -> bb.putInt(r.size / 2); r.forEach { bb.putDouble(it) } } }
            is Geom.Multi -> { bb.putInt(g.kind); bb.putInt(g.parts.size); g.parts.forEach { put(bb, it) } }
        }
    }

    fun read(bytes: ByteArray, offset: Int = 0): Geom = read(ByteBuffer.wrap(bytes).also { it.position(offset) })

    fun read(bb: ByteBuffer): Geom {
        bb.order(if (bb.get().toInt() == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val raw = bb.getInt()
        // ISO (1001, 2001…) ou EWKB (bits 0x80000000 Z, 0x40000000 M, 0x20000000 SRID)
        var srid = false
        var dims = 2
        var type = raw
        if (raw and 0x20000000 != 0) srid = true
        if (raw and 0x80000000.toInt() != 0) dims++
        if (raw and 0x40000000 != 0) dims++
        type = type and 0x0FFFFFFF
        if (type > 1000) { dims = 2 + (if (type / 1000 == 1 || type / 1000 == 3) 1 else 0) + (if (type / 1000 >= 2) 1 else 0); type %= 1000 }
        if (srid) bb.getInt()
        fun coords(n: Int): DoubleArray {
            val out = DoubleArray(n * 2)
            for (i in 0 until n) {
                out[2 * i] = bb.getDouble(); out[2 * i + 1] = bb.getDouble()
                repeat(dims - 2) { bb.getDouble() }
            }
            return out
        }
        return when (type) {
            1 -> coords(1).let { Geom.Point(it[0], it[1]) }
            2 -> Geom.Line(coords(bb.getInt()))
            3 -> Geom.Polygon(List(bb.getInt()) { coords(bb.getInt()) })
            4, 5, 6, 7 -> Geom.Multi(type, List(bb.getInt()) { read(bb) })
            else -> throw IllegalArgumentException("Type de géométrie WKB non géré : $type")
        }
    }
}

object GpkgGeom {
    /** En-tête « GP » v0, enveloppe [minx,maxx,miny,maxy] (sauf points), little-endian. */
    fun encode(g: Geom, srsId: Int): ByteArray {
        val wkb = Wkb.write(g)
        val withEnv = g !is Geom.Point
        val bb = ByteBuffer.allocate(8 + (if (withEnv) 32 else 0) + wkb.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put('G'.code.toByte()); bb.put('P'.code.toByte()); bb.put(0)
        bb.put((if (withEnv) 0b0000_0011 else 0b0000_0001).toByte()) // bit0 = little-endian, bits1-3 = enveloppe
        bb.putInt(srsId)
        if (withEnv) { val b = g.bbox; bb.putDouble(b.minX); bb.putDouble(b.maxX); bb.putDouble(b.minY); bb.putDouble(b.maxY) }
        bb.put(wkb)
        return bb.array()
    }

    private fun envSize(flags: Int) = when ((flags shr 1) and 7) { 0 -> 0; 1 -> 32; 2, 3 -> 48; 4 -> 64; else -> 0 }

    fun decode(b: ByteArray): Geom {
        require(b.size >= 8 && b[0] == 'G'.code.toByte() && b[1] == 'P'.code.toByte()) { "Géométrie GeoPackage invalide" }
        return Wkb.read(b, 8 + envSize(b[3].toInt()))
    }

    fun srsId(b: ByteArray): Int = ByteBuffer.wrap(b, 4, 4).order(if (b[3].toInt() and 1 == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN).getInt()

    /** Rectangle englobant sans décoder toute la géométrie (enveloppe, ou coordonnées d'un point). */
    fun bbox(b: ByteArray): BBox? {
        if (b.size < 8) return null
        val order = if (b[3].toInt() and 1 == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val env = envSize(b[3].toInt())
        if (env >= 32) {
            val bb = ByteBuffer.wrap(b, 8, 32).order(order)
            val minX = bb.getDouble(); val maxX = bb.getDouble(); val minY = bb.getDouble(); val maxY = bb.getDouble()
            return BBox(minX, minY, maxX, maxY)
        }
        return runCatching { decode(b).bbox }.getOrNull()
    }
}
