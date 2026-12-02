package fr.perso.debitsdoubsloue.meteo

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * Décodeur GRIB2 minimal : grille latitude/longitude régulière (gabarit 3.0) et
 * compression « simple packing » (gabarit 5.0), avec ou sans bitmap — exactement ce que
 * renvoie le service WCS Météo-France. Un seul message par fichier.
 */
object Grib2 {
    class FormatException(msg: String) : Exception(msg)

    private fun u32(b: ByteBuffer, p: Int) = b.getInt(p).toLong() and 0xFFFFFFFFL
    /** Entier signé GRIB (bit de signe + magnitude). */
    private fun s32(b: ByteBuffer, p: Int): Long { val v = u32(b, p); return if (v and 0x80000000L != 0L) -(v and 0x7FFFFFFFL) else v }
    private fun s16(b: ByteBuffer, p: Int): Int { val v = b.getShort(p).toInt() and 0xFFFF; return if (v and 0x8000 != 0) -(v and 0x7FFF) else v }

    fun decode(bytes: ByteArray): Grid {
        if (bytes.size < 16 || String(bytes, 0, 4, Charsets.US_ASCII) != "GRIB") throw FormatException("ce n'est pas un GRIB")
        if (bytes[7].toInt() != 2) throw FormatException("seul GRIB édition 2 est pris en charge")
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        var p = 16
        var ni = 0; var nj = 0; var la1 = 0.0; var lo1 = 0.0; var la2 = 0.0; var lo2 = 0.0; var di = 0.0; var dj = 0.0; var scan = 0
        var nPoints = 0; var r = 0f; var e = 0; var d = 0; var nbits = 0
        var bitmap: ByteArray? = null
        var dataPos = -1; var dataLen = 0
        var hasGrid = false; var hasPacking = false
        while (p + 4 <= bytes.size) {
            if (bytes[p] == '7'.code.toByte() && String(bytes, p, 4, Charsets.US_ASCII) == "7777") break
            val len = u32(b, p).toInt()
            if (len <= 4 || p + len > bytes.size) throw FormatException("section invalide")
            when (bytes[p + 4].toInt()) {
                3 -> {
                    val tpl = b.getShort(p + 12).toInt() and 0xFFFF
                    if (tpl != 0) throw FormatException("grille $tpl non prise en charge")
                    ni = u32(b, p + 30).toInt(); nj = u32(b, p + 34).toInt()
                    la1 = s32(b, p + 46) / 1e6; lo1 = s32(b, p + 50) / 1e6
                    la2 = s32(b, p + 55) / 1e6; lo2 = s32(b, p + 59) / 1e6
                    di = u32(b, p + 63) / 1e6; dj = u32(b, p + 67) / 1e6
                    scan = bytes[p + 71].toInt() and 0xFF
                    hasGrid = true
                }
                5 -> {
                    nPoints = u32(b, p + 5).toInt()
                    val tpl = b.getShort(p + 9).toInt() and 0xFFFF
                    if (tpl != 0) throw FormatException("compression $tpl non prise en charge")
                    r = b.getFloat(p + 11); e = s16(b, p + 15); d = s16(b, p + 17); nbits = bytes[p + 19].toInt() and 0xFF
                    hasPacking = true
                }
                6 -> {
                    val ind = bytes[p + 5].toInt() and 0xFF
                    if (ind == 0) bitmap = bytes.copyOfRange(p + 6, p + len)
                    else if (ind != 255) throw FormatException("bitmap prédéfini non pris en charge")
                }
                7 -> { dataPos = p + 5; dataLen = len - 5 }
            }
            p += len
        }
        if (!hasGrid || !hasPacking || dataPos < 0) throw FormatException("message incomplet")
        val total = ni * nj
        val values = FloatArray(total)
        val scaleE = 2.0.pow(e)
        val scaleD = 10.0.pow(-d)
        var bitPos = dataPos.toLong() * 8
        val maxBit = (dataPos.toLong() + dataLen) * 8
        fun readBits(n: Int): Long {
            var v = 0L
            for (k in 0 until n) {
                if (bitPos >= maxBit) throw FormatException("données tronquées")
                val byte = bytes[(bitPos ushr 3).toInt()].toInt()
                v = (v shl 1) or ((byte shr (7 - (bitPos and 7).toInt())) and 1).toLong()
                bitPos++
            }
            return v
        }
        var packed = 0
        for (k in 0 until total) {
            val present = bitmap?.let { (it[k ushr 3].toInt() shr (7 - (k and 7))) and 1 == 1 } ?: true
            if (!present) { values[k] = Float.NaN; continue }
            val x = if (nbits == 0) 0L else readBits(nbits)
            values[k] = ((r + x * scaleE) * scaleD).toFloat()
            packed++
        }
        if (bitmap == null && packed != nPoints && nPoints != 0) throw FormatException("nombre de points incohérent")

        // Réordonner en nord → sud, ouest → est
        val southToNorth = scan and 0x40 != 0
        val eastToWest = scan and 0x80 != 0
        val out = if (!southToNorth && !eastToWest) values else FloatArray(total).also { o ->
            for (j in 0 until nj) for (i in 0 until ni) {
                val sj = if (southToNorth) nj - 1 - j else j
                val si = if (eastToWest) ni - 1 - i else i
                o[j * ni + i] = values[sj * ni + si]
            }
        }
        fun lon(v: Double) = if (v > 180) v - 360 else v
        val north = maxOf(la1, la2); val west = minOf(lon(lo1), lon(lo2))
        // Les coordonnées GRIB désignent les centres des mailles
        return Grid(ni, nj, west - di / 2, north + dj / 2, di, dj, out)
    }
}
