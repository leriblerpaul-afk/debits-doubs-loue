package fr.perso.debitsdoubsloue.meteo

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Décodeur GeoTIFF minimal (une bande) : entiers 8/16/32 bits ou flottants 32/64 bits,
 * bandes (strips) ou tuiles, sans compression, Deflate ou LZW, prédicteurs 2 et 3.
 * Lit la géoréférence (ModelPixelScale + ModelTiepoint) et la valeur « nodata » GDAL.
 */
object GeoTiff {

    class FormatException(msg: String) : Exception(msg)

    fun decode(bytes: ByteArray): Grid {
        if (bytes.size < 8) throw FormatException("fichier trop court")
        val order = when {
            bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
            bytes[0] == 'M'.code.toByte() && bytes[1] == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
            else -> throw FormatException("ce n'est pas un TIFF")
        }
        val buf = ByteBuffer.wrap(bytes).order(order)
        if (buf.getShort(2).toInt() != 42) throw FormatException("BigTIFF non pris en charge")
        val ifd = buf.getInt(4)
        val tags = readIfd(buf, ifd)

        val width = tags.int(256) ?: throw FormatException("largeur absente")
        val height = tags.int(257) ?: throw FormatException("hauteur absente")
        val bits = tags.int(258) ?: 8
        val compression = tags.int(259) ?: 1
        val spp = tags.int(277) ?: 1
        val predictor = tags.int(317) ?: 1
        val sampleFormat = tags.int(339) ?: 1 // 1 uint, 2 int, 3 float
        val planar = tags.int(284) ?: 1
        if (spp != 1 && planar != 1) throw FormatException("plusieurs bandes séparées non prises en charge")
        val bytesPerSample = bits / 8

        val values = FloatArray(width * height)
        val tiled = tags.containsKey(322)
        val blockW: Int; val blockH: Int; val offsets: LongArray; val counts: LongArray
        if (tiled) {
            blockW = tags.int(322)!!; blockH = tags.int(323)!!
            offsets = tags.longs(324) ?: throw FormatException("TileOffsets absent")
            counts = tags.longs(325) ?: throw FormatException("TileByteCounts absent")
        } else {
            blockW = width
            blockH = tags.int(278) ?: height
            offsets = tags.longs(273) ?: throw FormatException("StripOffsets absent")
            counts = tags.longs(279) ?: throw FormatException("StripByteCounts absent")
        }
        val tilesAcross = (width + blockW - 1) / blockW
        for (b in offsets.indices) {
            val raw = bytes.copyOfRange(offsets[b].toInt(), (offsets[b] + counts[b]).toInt())
            val rowBytes = blockW * spp * bytesPerSample
            val expected = rowBytes * blockH
            var data = when (compression) {
                1 -> raw
                8, 32946 -> inflate(raw, expected)
                5 -> lzw(raw, expected)
                else -> throw FormatException("compression $compression non prise en charge")
            }
            if (data.size < expected) data = data.copyOf(expected)
            when (predictor) {
                2 -> undoHorizontal(data, blockW * spp, blockH, bytesPerSample, order)
                3 -> data = undoFloat(data, blockW * spp, blockH, bytesPerSample)
            }
            val bb = ByteBuffer.wrap(data).order(if (predictor == 3) ByteOrder.BIG_ENDIAN else order)
            val bx = if (tiled) (b % tilesAcross) * blockW else 0
            val by = if (tiled) (b / tilesAcross) * blockH else b * blockH
            for (y in 0 until blockH) {
                val gy = by + y
                if (gy >= height) break
                for (x in 0 until blockW) {
                    val gx = bx + x
                    if (gx >= width) continue
                    val pos = (y * blockW + x) * spp * bytesPerSample
                    values[gy * width + gx] = readSample(bb, pos, bits, sampleFormat)
                }
            }
        }

        // Géoréférence
        val scale = tags.doubles(33550)
        val tie = tags.doubles(33922)
        val noData = tags.ascii(42113)?.trim()?.trimEnd('\u0000')?.toDoubleOrNull()
        if (noData != null) for (i in values.indices) if (values[i].toDouble() == noData || (noData.isNaN() && values[i].isNaN())) values[i] = Float.NaN
        val dx = scale?.getOrNull(0) ?: 1.0
        val dy = scale?.getOrNull(1) ?: 1.0
        val x0 = (tie?.getOrNull(3) ?: 0.0) - (tie?.getOrNull(0) ?: 0.0) * dx
        val y0 = (tie?.getOrNull(4) ?: 0.0) + (tie?.getOrNull(1) ?: 0.0) * dy
        // PixelIsPoint (GTRasterTypeGeoKey = 2) : le point de rattachement est le centre du pixel
        val pixelIsPoint = tags.shorts(34735)?.let { geoKeyValue(it, 1025) == 2 } ?: false
        val west = if (pixelIsPoint) x0 - dx / 2 else x0
        val north = if (pixelIsPoint) y0 + dy / 2 else y0
        return Grid(width, height, west, north, dx, dy, values)
    }

    private fun geoKeyValue(dir: IntArray, key: Int): Int? {
        if (dir.size < 4) return null
        val n = dir[3]
        for (i in 0 until n) {
            val base = 4 + i * 4
            if (base + 3 >= dir.size) break
            if (dir[base] == key && dir[base + 1] == 0) return dir[base + 3]
        }
        return null
    }

    private fun readSample(bb: ByteBuffer, pos: Int, bits: Int, fmt: Int): Float = when {
        fmt == 3 && bits == 32 -> bb.getFloat(pos)
        fmt == 3 && bits == 64 -> bb.getDouble(pos).toFloat()
        bits == 8 -> if (fmt == 2) bb.get(pos).toFloat() else (bb.get(pos).toInt() and 0xFF).toFloat()
        bits == 16 -> if (fmt == 2) bb.getShort(pos).toFloat() else (bb.getShort(pos).toInt() and 0xFFFF).toFloat()
        bits == 32 -> if (fmt == 2) bb.getInt(pos).toFloat() else (bb.getInt(pos).toLong() and 0xFFFFFFFFL).toFloat()
        else -> throw FormatException("échantillons de $bits bits non pris en charge")
    }

    private class Tags : HashMap<Int, Any>() {
        fun int(t: Int): Int? = when (val v = this[t]) { is LongArray -> v.firstOrNull()?.toInt(); is IntArray -> v.firstOrNull(); else -> null }
        fun longs(t: Int): LongArray? = when (val v = this[t]) { is LongArray -> v; is IntArray -> LongArray(v.size) { v[it].toLong() }; else -> null }
        fun doubles(t: Int): DoubleArray? = this[t] as? DoubleArray
        fun shorts(t: Int): IntArray? = this[t] as? IntArray
        fun ascii(t: Int): String? = this[t] as? String
    }

    private fun readIfd(buf: ByteBuffer, offset: Int): Tags {
        val tags = Tags()
        val n = buf.getShort(offset).toInt() and 0xFFFF
        for (i in 0 until n) {
            val e = offset + 2 + i * 12
            val tag = buf.getShort(e).toInt() and 0xFFFF
            val type = buf.getShort(e + 2).toInt() and 0xFFFF
            val count = buf.getInt(e + 4)
            val size = when (type) { 1, 2, 6, 7 -> 1; 3, 8 -> 2; 4, 9, 11 -> 4; 5, 10, 12, 16 -> 8; else -> 1 } * count
            val p = if (size <= 4) e + 8 else buf.getInt(e + 8)
            tags[tag] = when (type) {
                3 -> IntArray(count) { buf.getShort(p + it * 2).toInt() and 0xFFFF }
                4 -> LongArray(count) { buf.getInt(p + it * 4).toLong() and 0xFFFFFFFFL }
                16 -> LongArray(count) { buf.getLong(p + it * 8) }
                12 -> DoubleArray(count) { buf.getDouble(p + it * 8) }
                11 -> DoubleArray(count) { buf.getFloat(p + it * 4).toDouble() }
                2 -> String(ByteArray(count) { buf.get(p + it) }, Charsets.US_ASCII)
                1, 7 -> IntArray(count) { buf.get(p + it).toInt() and 0xFF }
                else -> IntArray(0)
            }
        }
        return tags
    }

    private fun inflate(raw: ByteArray, expected: Int): ByteArray {
        val inf = Inflater()
        inf.setInput(raw)
        val out = ByteArrayOutputStream(expected)
        val tmp = ByteArray(64 * 1024)
        while (!inf.finished()) {
            val n = inf.inflate(tmp)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(tmp, 0, n)
        }
        inf.end()
        return out.toByteArray()
    }

    /** LZW TIFF (codes 9 à 12 bits, MSB d'abord). */
    private fun lzw(raw: ByteArray, expected: Int): ByteArray {
        val out = ByteArrayOutputStream(expected)
        val dict = ArrayList<ByteArray>(4096)
        fun reset() { dict.clear(); for (i in 0 until 256) dict.add(byteArrayOf(i.toByte())); dict.add(ByteArray(0)); dict.add(ByteArray(0)) }
        reset()
        var bitPos = 0L
        val totalBits = raw.size * 8L
        var codeLen = 9
        var prev: ByteArray? = null
        while (bitPos + codeLen <= totalBits) {
            var code = 0
            for (i in 0 until codeLen) {
                val bp = bitPos + i
                val bit = (raw[(bp / 8).toInt()].toInt() shr (7 - (bp % 8).toInt())) and 1
                code = (code shl 1) or bit
            }
            bitPos += codeLen
            if (code == 257) break
            if (code == 256) { reset(); codeLen = 9; prev = null; continue }
            val entry: ByteArray = when {
                code < dict.size -> dict[code]
                prev != null -> prev + prev[0]
                else -> throw FormatException("LZW invalide")
            }
            out.write(entry)
            if (prev != null) dict.add(prev + entry[0])
            prev = entry
            codeLen = when { dict.size >= 2047 -> 12; dict.size >= 1023 -> 11; dict.size >= 511 -> 10; else -> 9 }
        }
        return out.toByteArray()
    }

    private fun undoHorizontal(d: ByteArray, samplesPerRow: Int, rows: Int, bps: Int, order: ByteOrder) {
        val bb = ByteBuffer.wrap(d).order(order)
        for (r in 0 until rows) {
            val base = r * samplesPerRow * bps
            for (i in 1 until samplesPerRow) {
                val p = base + i * bps
                val q = p - bps
                when (bps) {
                    1 -> d[p] = (d[p] + d[q]).toByte()
                    2 -> bb.putShort(p, (bb.getShort(p) + bb.getShort(q)).toShort())
                    4 -> bb.putInt(p, bb.getInt(p) + bb.getInt(q))
                }
            }
        }
    }

    /** Prédicteur flottant (3) : différences d'octets puis désentrelacement, résultat en big-endian. */
    private fun undoFloat(d: ByteArray, samplesPerRow: Int, rows: Int, bps: Int): ByteArray {
        val out = ByteArray(d.size)
        val rowLen = samplesPerRow * bps
        for (r in 0 until rows) {
            val base = r * rowLen
            for (i in 1 until rowLen) d[base + i] = (d[base + i] + d[base + i - 1]).toByte()
            for (s in 0 until samplesPerRow) for (b in 0 until bps) out[base + s * bps + b] = d[base + b * samplesPerRow + s]
        }
        return out
    }
}
