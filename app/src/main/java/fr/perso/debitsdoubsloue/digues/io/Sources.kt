package fr.perso.debitsdoubsloue.digues.io

import android.database.sqlite.SQLiteDatabase
import fr.perso.debitsdoubsloue.digues.geo.Crs
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.GpkgGeom
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/** Couche lue dans un fichier source (SHP ou GPKG), avant import. */
class SourceLayer(
    val name: String,
    val epsg: Int?,
    val fields: List<String>,
    val features: List<Pair<Map<String, Any?>, Geom>>,
) {
    val geometryKind: String get() = features.firstOrNull()?.second?.typeName ?: "?"
    val isPoint get() = features.firstOrNull()?.second.let { it is Geom.Point || (it is Geom.Multi && it.kind == 4) }
    val isLine get() = features.firstOrNull()?.second.let { it is Geom.Line || (it is Geom.Multi && it.kind == 5) }
    val isPolygon get() = features.firstOrNull()?.second.let { it is Geom.Polygon || (it is Geom.Multi && it.kind == 6) }

    /** Copie reprojetée en Lambert-93. */
    fun toL93(): SourceLayer {
        val e = epsg ?: return this
        if (e == Crs.L93) return this
        require(Crs.supported(e)) { "Système de coordonnées EPSG:$e non géré (Lambert-93, CC42–CC50 ou WGS84 attendus)" }
        return SourceLayer(name, Crs.L93, fields, features.map { (a, g) -> a to g.map { Crs.toL93(e, it) } })
    }
}

/** Lecture des Shapefiles (.shp + .dbf, .prj et .cpg facultatifs). Z et M sont ignorés. */
object Shapefile {
    fun read(name: String, shp: ByteArray, dbf: ByteArray?, prj: String?, cpg: String?): SourceLayer {
        val geoms = readShp(shp)
        val charset = cpg?.trim()?.let { c ->
            runCatching { Charset.forName(if (c.equals("UTF8", true)) "UTF-8" else if (c.matches(Regex("\\d+"))) "windows-$c" else c) }.getOrNull()
        }
        val (fields, records) = if (dbf != null) readDbf(dbf, charset) else emptyList<String>() to emptyList()
        val features = geoms.mapIndexedNotNull { i, g -> g?.let { (records.getOrNull(i) ?: emptyMap()) to it } }
        return SourceLayer(name, prj?.let { Crs.fromWkt(it) }, fields, features)
    }

    fun readShp(b: ByteArray): List<Geom?> {
        val bb = ByteBuffer.wrap(b)
        require(b.size >= 100 && bb.order(ByteOrder.BIG_ENDIAN).getInt(0) == 9994) { "Fichier .shp invalide" }
        val out = ArrayList<Geom?>()
        var pos = 100
        while (pos + 8 <= b.size) {
            bb.order(ByteOrder.BIG_ENDIAN)
            val len = bb.getInt(pos + 4) * 2
            val start = pos + 8
            if (start + len > b.size) break
            bb.order(ByteOrder.LITTLE_ENDIAN)
            out += readRecord(bb, start)
            pos = start + len
        }
        return out
    }

    private fun readRecord(bb: ByteBuffer, start: Int): Geom? {
        val type = bb.getInt(start)
        return when (type) {
            0 -> null
            1, 11, 21 -> Geom.Point(bb.getDouble(start + 4), bb.getDouble(start + 12))
            8, 18, 28 -> {
                val n = bb.getInt(start + 36)
                Geom.Multi(4, List(n) { i -> Geom.Point(bb.getDouble(start + 40 + 16 * i), bb.getDouble(start + 48 + 16 * i)) })
            }
            3, 13, 23, 5, 15, 25 -> {
                val numParts = bb.getInt(start + 36); val numPoints = bb.getInt(start + 40)
                val partIdx = IntArray(numParts) { bb.getInt(start + 44 + 4 * it) }
                val ptsStart = start + 44 + 4 * numParts
                val parts = List(numParts) { p ->
                    val from = partIdx[p]; val to = if (p + 1 < numParts) partIdx[p + 1] else numPoints
                    DoubleArray((to - from) * 2) { k -> bb.getDouble(ptsStart + 16 * from + 8 * k) }
                }
                if (type % 10 == 3) {
                    if (parts.size == 1) Geom.Line(parts[0]) else Geom.Multi(5, parts.map { Geom.Line(it) })
                } else {
                    // anneaux dans le sens horaire = extérieurs, sens trigonométrique = trous du polygone précédent
                    val polys = ArrayList<MutableList<DoubleArray>>()
                    for (r in parts) if (signedArea(r) <= 0 || polys.isEmpty()) polys.add(mutableListOf(r)) else polys.last().add(r)
                    if (polys.size == 1) Geom.Polygon(polys[0]) else Geom.Multi(6, polys.map { Geom.Polygon(it) })
                }
            }
            else -> throw IllegalArgumentException("Type de géométrie Shapefile non géré : $type")
        }
    }

    private fun signedArea(r: DoubleArray): Double {
        var s = 0.0; var i = 0
        while (i + 3 < r.size) { s += r[i] * r[i + 3] - r[i + 2] * r[i + 1]; i += 2 }
        return s / 2
    }

    fun readDbf(b: ByteArray, charset: Charset?): Pair<List<String>, List<Map<String, Any?>>> {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val n = bb.getInt(4); val headerLen = bb.getShort(8).toInt() and 0xFFFF; val recLen = bb.getShort(10).toInt() and 0xFFFF
        data class F(val name: String, val type: Char, val len: Int, val dec: Int)
        val fields = ArrayList<F>()
        var p = 32
        while (p + 32 <= headerLen && b[p].toInt() != 0x0D) {
            val nm = String(b, p, 11, Charsets.ISO_8859_1).trimEnd('\u0000', ' ')
            fields += F(nm, b[p + 11].toInt().toChar(), b[p + 16].toInt() and 0xFF, b[p + 17].toInt())
            p += 32
        }
        // encodage : .cpg, sinon octet « language driver » (0x57 = ANSI/1252), sinon UTF-8 si valide
        val cs = charset ?: if ((b[29].toInt() and 0xFF) in setOf(0x57, 0x03, 0x02)) Charset.forName("windows-1252") else null
        val records = ArrayList<Map<String, Any?>>(n)
        for (r in 0 until n) {
            val off = headerLen + r * recLen
            if (off + recLen > b.size) break
            if (b[off].toInt() == 0x2A) { records += emptyMap(); continue } // enregistrement supprimé
            var q = off + 1
            val m = LinkedHashMap<String, Any?>()
            for (f in fields) {
                val raw = b.copyOfRange(q, q + f.len)
                val s = decode(raw, cs).trim()
                m[f.name] = when (f.type) {
                    'N', 'F' -> if (s.isEmpty()) null else if (f.dec == 0) s.toLongOrNull() ?: s.toDoubleOrNull() else s.toDoubleOrNull()
                    'L' -> when (s.uppercase()) { "T", "Y" -> true; "F", "N" -> false; else -> null }
                    'D' -> if (s.length == 8) "${s.substring(0, 4)}-${s.substring(4, 6)}-${s.substring(6, 8)}" else s.ifEmpty { null }
                    else -> s.ifEmpty { null }
                }
                q += f.len
            }
            records += m
        }
        return fields.map { it.name } to records
    }

    private fun decode(raw: ByteArray, cs: Charset?): String {
        if (cs != null) return String(raw, cs)
        val dec = Charsets.UTF_8.newDecoder()
        return runCatching { dec.decode(ByteBuffer.wrap(raw)).toString() }.getOrElse { String(raw, Charset.forName("windows-1252")) }
    }
}

/** Lecture des couches vectorielles d'un GeoPackage quelconque (QGIS, QField…). */
object GpkgReader {
    /**
     * Code EPSG d'une projection de gpkg_spatial_ref_sys : directement si l'organisme est « EPSG »,
     * sinon (IGNF, NONE, projection personnalisée de QGIS…) d'après la définition WKT, comme pour un .prj.
     */
    fun srsOf(organization: String?, code: String?, definition: String?): Int? {
        if (organization.equals("EPSG", true)) code?.toIntOrNull()?.let { return it }
        return definition?.takeIf { it.isNotBlank() && it != "undefined" }?.let { Crs.fromWkt(it) }
    }

    fun layers(file: File): List<SourceLayer> {
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val geomCols = db.rawQuery(
                "SELECT g.table_name, g.column_name, s.organization, s.organization_coordsys_id, s.definition FROM gpkg_geometry_columns g " +
                    "LEFT JOIN gpkg_spatial_ref_sys s ON s.srs_id = g.srs_id", null,
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(listOf(c.getString(0), c.getString(1), c.getString(2), if (c.isNull(3)) null else c.getInt(3).toString(), c.getString(4)))
                }
            }
            return geomCols.map { (table, gcol, org, code, def) ->
                val cols = db.rawQuery("PRAGMA table_info(\"$table\")", null).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(1) to (c.getString(2) ?: "")) }
                }
                val attrCols = cols.map { it.first }.filter { it != gcol }
                val feats = db.rawQuery("SELECT \"$gcol\"${attrCols.joinToString("") { ",\"$it\"" }} FROM \"$table\"", null).use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            if (c.isNull(0)) continue
                            val g = runCatching { GpkgGeom.decode(c.getBlob(0)) }.getOrNull() ?: continue
                            val m = LinkedHashMap<String, Any?>()
                            attrCols.forEachIndexed { i, k ->
                                m[k] = when (c.getType(i + 1)) {
                                    android.database.Cursor.FIELD_TYPE_NULL -> null
                                    android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i + 1)
                                    android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i + 1)
                                    android.database.Cursor.FIELD_TYPE_BLOB -> null
                                    else -> c.getString(i + 1)
                                }
                            }
                            add(m to g)
                        }
                    }
                }
                SourceLayer(table!!, srsOf(org, code, def), attrCols, feats)
            }
        } finally { db.close() }
    }
}
