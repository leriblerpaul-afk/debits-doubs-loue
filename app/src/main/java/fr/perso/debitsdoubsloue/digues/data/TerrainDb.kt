package fr.perso.debitsdoubsloue.digues.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import fr.perso.debitsdoubsloue.digues.geo.BBox
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.GpkgGeom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.Instant
import java.util.UUID

/** Une ligne lue : identifiants, géométrie (Lambert-93) et attributs. */
class Feature(val fid: Long, val uuid: String, val geom: Geom?, val attrs: Map<String, Any?>) {
    fun str(k: String) = attrs[k]?.toString()?.takeIf { it.isNotBlank() }
    fun num(k: String) = (attrs[k] as? Number)?.toDouble() ?: attrs[k]?.toString()?.toDoubleOrNull()
}

data class RefItem(val liste: String, val code: String, val libelle: String, val abrege: String, val parent: String?, val ordre: Int, val actif: Boolean)

/**
 * Base de travail du module Digues : un fichier GeoPackage 1.3 (lisible tel quel par QGIS et QField).
 * Toutes les écritures passent par ici : UUID, horodatages, appareil, suppression logique et journal.
 * À n'utiliser que hors du thread principal.
 */
class TerrainDb private constructor(val file: File, val db: SQLiteDatabase, val deviceId: String) {
    @Volatile var user: String = ""

    companion object {
        private const val APPLICATION_ID = 0x47504B47 // « GPKG »
        private const val USER_VERSION = 10300
        /** 1 : v2.0 ; 2 : v2.1 (a_verifier, détail du journal) ; 3 : v2.4 (documents : mime, nom de fichier, Drive). */
        const val SCHEMA_VERSION = 3

        private val L93_WKT = """PROJCS["RGF93 v1 / Lambert-93",GEOGCS["RGF93 v1",DATUM["Reseau_Geodesique_Francais_1993_v1",SPHEROID["GRS 1980",6378137,298.257222101]],PRIMEM["Greenwich",0],UNIT["degree",0.0174532925199433],AUTHORITY["EPSG","4171"]],PROJECTION["Lambert_Conformal_Conic_2SP"],PARAMETER["latitude_of_origin",46.5],PARAMETER["central_meridian",3],PARAMETER["standard_parallel_1",49],PARAMETER["standard_parallel_2",44],PARAMETER["false_easting",700000],PARAMETER["false_northing",6600000],UNIT["metre",1],AXIS["Easting",EAST],AXIS["Northing",NORTH],AUTHORITY["EPSG","2154"]]"""
        private val WGS84_WKT = """GEOGCS["WGS 84",DATUM["WGS_1984",SPHEROID["WGS 84",6378137,298.257223563]],PRIMEM["Greenwich",0],UNIT["degree",0.0174532925199433],AUTHORITY["EPSG","4326"]]"""

        /** Ouvre (ou crée) la base. [refsJson] = contenu de l'asset sirs_refs.json, pour l'amorçage. */
        fun open(file: File, deviceId: String, refsJson: () -> String): TerrainDb {
            file.parentFile?.mkdirs()
            val fresh = !file.exists()
            val db = SQLiteDatabase.openOrCreateDatabase(file, null)
            val t = TerrainDb(file, db, deviceId)
            if (fresh || !t.hasTable("gpkg_contents")) t.create(refsJson()) else t.migrate()
            return t
        }
    }

    /** Mise à niveau d'une base existante : ajoute les colonnes manquantes (rien n'est supprimé). */
    private fun migrate() {
        val v = db.rawQuery("SELECT valeur FROM app_meta WHERE cle='schema_version'", null).use { if (it.moveToFirst()) it.getString(0).toIntOrNull() ?: 1 else 1 }
        if (v >= SCHEMA_VERSION) return
        db.beginTransaction()
        try {
            for (t in Schema.business + Schema.journal) {
                val have = db.rawQuery("PRAGMA table_info(${t.name})", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
                t.cols.filter { it.name !in have }.forEach { c -> db.execSQL("ALTER TABLE ${t.name} ADD COLUMN ${c.name} ${sqlType(c.type)}") }
            }
            seedLocalLists() // nouvelles valeurs des listes propres à l'appli (les valeurs existantes ne sont pas touchées)
            db.execSQL("INSERT OR REPLACE INTO app_meta VALUES ('schema_version', '$SCHEMA_VERSION')")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun hasTable(name: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use { it.moveToFirst() }

    private fun sqlType(t: String) = when (t) { "INTEGER" -> "INTEGER"; "REAL" -> "REAL"; "BOOLEAN" -> "BOOLEAN"; "DATE" -> "DATE"; "DATETIME" -> "DATETIME"; else -> "TEXT" }

    private fun create(refsJson: String) {
        db.execSQL("PRAGMA application_id = $APPLICATION_ID")
        db.execSQL("PRAGMA user_version = $USER_VERSION")
        db.beginTransaction()
        try {
            db.execSQL(
                """CREATE TABLE gpkg_spatial_ref_sys (srs_name TEXT NOT NULL, srs_id INTEGER NOT NULL PRIMARY KEY,
                organization TEXT NOT NULL, organization_coordsys_id INTEGER NOT NULL, definition TEXT NOT NULL, description TEXT)""",
            )
            val srs = "INSERT INTO gpkg_spatial_ref_sys VALUES (?,?,?,?,?,?)"
            db.execSQL(srs, arrayOf<Any?>("Undefined cartesian SRS", -1, "NONE", -1, "undefined", "undefined cartesian coordinate reference system"))
            db.execSQL(srs, arrayOf<Any?>("Undefined geographic SRS", 0, "NONE", 0, "undefined", "undefined geographic coordinate reference system"))
            db.execSQL(srs, arrayOf<Any?>("WGS 84 geodetic", 4326, "EPSG", 4326, WGS84_WKT, "longitude/latitude coordinates in decimal degrees on the WGS 84 spheroid"))
            db.execSQL(srs, arrayOf<Any?>("RGF93 v1 / Lambert-93", 2154, "EPSG", 2154, L93_WKT, "Lambert-93 (France métropolitaine)"))
            db.execSQL(
                """CREATE TABLE gpkg_contents (table_name TEXT NOT NULL PRIMARY KEY, data_type TEXT NOT NULL, identifier TEXT UNIQUE,
                description TEXT DEFAULT '', last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
                min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE, srs_id INTEGER,
                CONSTRAINT fk_gc_r_srs_id FOREIGN KEY (srs_id) REFERENCES gpkg_spatial_ref_sys(srs_id))""",
            )
            db.execSQL(
                """CREATE TABLE gpkg_geometry_columns (table_name TEXT NOT NULL, column_name TEXT NOT NULL, geometry_type_name TEXT NOT NULL,
                srs_id INTEGER NOT NULL, z TINYINT NOT NULL, m TINYINT NOT NULL, CONSTRAINT pk_geom_cols PRIMARY KEY (table_name, column_name),
                CONSTRAINT fk_gc_tn FOREIGN KEY (table_name) REFERENCES gpkg_contents(table_name),
                CONSTRAINT fk_gc_srs FOREIGN KEY (srs_id) REFERENCES gpkg_spatial_ref_sys (srs_id))""",
            )
            db.execSQL("CREATE TABLE app_meta (cle TEXT PRIMARY KEY, valeur TEXT)")
            db.execSQL("INSERT INTO app_meta VALUES ('schema_version', '$SCHEMA_VERSION')")
            for (t in Schema.business) createTable(t, withCommon = true)
            createTable(Schema.refValeur, withCommon = false)
            db.execSQL("CREATE UNIQUE INDEX ref_valeur_cle ON ref_valeur(liste, code)")
            createTable(Schema.journal, withCommon = false)
            // index utiles aux recherches courantes
            for (t in Schema.business) {
                db.execSQL("CREATE UNIQUE INDEX ${t.name}_uuid ON ${t.name}(uuid)")
                t.cols.filter { it.name.endsWith("_id") }.forEach { c -> db.execSQL("CREATE INDEX ${t.name}_${c.name} ON ${t.name}(${c.name})") }
            }
            seedRefs(refsJson)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun createTable(t: TableDef, withCommon: Boolean) {
        val cols = buildList {
            add("fid INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL")
            if (t.geometry != null) add("${Schema.GEOM} ${t.geometry}")
            if (withCommon) Schema.common.forEach { c -> add("${c.name} ${sqlType(c.type)}" + if (c.name == "supprime") " NOT NULL DEFAULT 0" else if (c.name == "uuid") " NOT NULL" else "") }
            t.cols.forEach { add("${it.name} ${sqlType(it.type)}") }
            if (withCommon && t.dated) { add("date_debut DATE"); add("date_fin DATE") }
        }
        db.execSQL("CREATE TABLE ${t.name} (${cols.joinToString(", ")})")
        db.execSQL(
            "INSERT INTO gpkg_contents (table_name, data_type, identifier, description, srs_id) VALUES (?,?,?,?,?)",
            arrayOf<Any?>(t.name, if (t.geometry != null) "features" else "attributes", t.label, t.label, if (t.geometry != null) Schema.SRS else null),
        )
        if (t.geometry != null) {
            db.execSQL("INSERT INTO gpkg_geometry_columns VALUES (?,?,?,?,0,0)", arrayOf<Any?>(t.name, Schema.GEOM, t.geometry, Schema.SRS))
        }
    }

    // ------------------------------------------------------------------ listes de valeurs

    private fun seedRefs(json: String) {
        val tables = Json.parseToJsonElement(json).jsonObject["tables"]!!.jsonObject
        val st = db.compileStatement("INSERT OR IGNORE INTO ref_valeur (liste, code, libelle, abrege, parent, ordre, actif) VALUES (?,?,?,?,?,?,1)")
        for ((liste, arr) in tables) {
            arr.jsonArray.forEachIndexed { i, e ->
                val o = e.jsonObject
                st.clearBindings()
                st.bindString(1, liste); st.bindString(2, o["id"]!!.jsonPrimitive.content)
                st.bindString(3, o["libelle"]?.jsonPrimitive?.content ?: ""); st.bindString(4, o["abrege"]?.jsonPrimitive?.content ?: "")
                val parent = o["x"]?.jsonObject?.get("categorieId")?.jsonPrimitive?.content?.substringAfter(':')
                if (parent != null) st.bindString(5, parent) else st.bindNull(5)
                st.bindLong(6, i.toLong())
                st.executeInsert()
            }
        }
        seedLocalLists()
    }

    private fun seedLocalLists() {
        val st = db.compileStatement("INSERT OR IGNORE INTO ref_valeur (liste, code, libelle, abrege, parent, ordre, actif) VALUES (?,?,?,?,?,?,1)")
        for ((liste, items) in Schema.localLists) items.forEachIndexed { i, (code, lib) ->
            st.clearBindings()
            st.bindString(1, liste); st.bindString(2, code); st.bindString(3, lib); st.bindString(4, code)
            if (liste == "LocalClasseSingularite") Schema.singulariteTypes[code]?.let { st.bindString(5, it) } ?: st.bindNull(5) else st.bindNull(5)
            st.bindLong(6, i.toLong())
            st.executeInsert()
        }
    }

    fun refs(liste: String, activeOnly: Boolean = true): List<RefItem> =
        db.rawQuery(
            "SELECT liste, code, libelle, abrege, parent, ordre, actif FROM ref_valeur WHERE liste=?" + (if (activeOnly) " AND actif=1" else "") + " ORDER BY ordre, libelle",
            arrayOf(liste),
        ).use { c ->
            buildList { while (c.moveToNext()) add(RefItem(c.getString(0), c.getString(1), c.getString(2) ?: "", c.getString(3) ?: "", c.getString(4), c.getInt(5), c.getInt(6) == 1)) }
        }

    fun refLists(): List<Pair<String, Int>> = db.rawQuery("SELECT liste, COUNT(*) FROM ref_valeur GROUP BY liste ORDER BY liste", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) }
    }

    /** Export CSV (séparateur « ; », UTF-8) de toutes les listes, modifiable dans un tableur. */
    fun exportRefsCsv(): String = buildString {
        append("liste;code;libelle;abrege;parent;ordre;actif\n")
        db.rawQuery("SELECT liste, code, libelle, abrege, parent, ordre, actif FROM ref_valeur ORDER BY liste, ordre", null).use { c ->
            while (c.moveToNext()) {
                append((0..6).joinToString(";") { i -> Csv.escape(c.getString(i) ?: "") }).append('\n')
            }
        }
    }

    /** Import CSV : ajoute ou remplace les valeurs (clé = liste + code). Renvoie le nombre de lignes prises en compte. */
    fun importRefsCsv(text: String): Int {
        val rows = Csv.parse(text)
        if (rows.isEmpty()) return 0
        val head = rows.first().map { it.trim().lowercase() }
        fun idx(n: String) = head.indexOf(n)
        val iL = idx("liste"); val iC = idx("code"); val iLib = idx("libelle")
        require(iL >= 0 && iC >= 0 && iLib >= 0) { "Colonnes attendues : liste;code;libelle (abrege;parent;ordre;actif facultatives)" }
        var n = 0
        db.beginTransaction()
        try {
            for (r in rows.drop(1)) {
                if (r.size <= maxOf(iL, iC, iLib) || r[iL].isBlank() || r[iC].isBlank()) continue
                fun opt(name: String) = idx(name).takeIf { it >= 0 && it < r.size }?.let { r[it].trim() }
                db.execSQL(
                    "INSERT OR REPLACE INTO ref_valeur (liste, code, libelle, abrege, parent, ordre, actif) VALUES (?,?,?,?,?,?,?)",
                    arrayOf<Any?>(
                        r[iL].trim(), r[iC].trim(), r[iLib].trim(), opt("abrege") ?: "", opt("parent")?.ifBlank { null },
                        opt("ordre")?.toIntOrNull() ?: 0, if (opt("actif")?.let { it == "0" || it.equals("non", true) || it.equals("false", true) } == true) 0 else 1,
                    ),
                )
                n++
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return n
    }

    // ------------------------------------------------------------------ écritures

    private fun now() = Instant.now().toString()
    private fun log(table: String, uuid: String, op: String, at: String, detail: String? = null) {
        db.execSQL(
            "INSERT INTO journal (table_nom, objet_uuid, operation, horodatage, appareil_id, cree_par, detail) VALUES (?,?,?,?,?,?,?)",
            arrayOf<Any?>(table, uuid, op, at, deviceId, user, detail),
        )
    }

    /** Ligne d'historique d'un objet. */
    data class HistoryLine(val at: String, val operation: String, val by: String, val device: String, val detail: String?)

    fun history(table: String, uuid: String): List<HistoryLine> =
        db.rawQuery(
            "SELECT horodatage, operation, cree_par, appareil_id, detail FROM journal WHERE table_nom=? AND objet_uuid=? ORDER BY fid DESC",
            arrayOf(table, uuid),
        ).use { c -> buildList { while (c.moveToNext()) add(HistoryLine(c.getString(0), c.getString(1), c.getString(2) ?: "", c.getString(3) ?: "", c.getString(4))) } }

    private fun show(v: Any?): String = when (v) { null -> "∅"; is Double -> "%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.'); else -> v.toString() }

    /** Texte court d'une géométrie pour le journal (position d'origine d'un objet déplacé). */
    private fun geomText(b: ByteArray?): String? = b?.let { runCatching { GpkgGeom.decode(it) }.getOrNull() }?.let { g ->
        when (g) {
            is Geom.Point -> "POINT(%.2f %.2f)".format(java.util.Locale.ROOT, g.x, g.y)
            is Geom.Line -> "LINESTRING(%.2f %.2f … %.2f %.2f)".format(java.util.Locale.ROOT, g.xy[0], g.xy[1], g.xy[g.xy.size - 2], g.xy[g.xy.size - 1])
            else -> g.typeName
        }
    }

    private fun ContentValues.putAny(k: String, v: Any?) = when (v) {
        null -> putNull(k)
        is String -> put(k, v)
        is Int -> put(k, v)
        is Long -> put(k, v)
        is Double -> put(k, v)
        is Float -> put(k, v.toDouble())
        is Boolean -> put(k, if (v) 1 else 0)
        is ByteArray -> put(k, v)
        else -> put(k, v.toString())
    }

    /** Crée un objet. Renvoie son UUID. */
    fun insert(table: String, values: Map<String, Any?>, geom: Geom? = null, uuid: String = UUID.randomUUID().toString()): String {
        val at = now()
        val cv = ContentValues()
        values.forEach { (k, v) -> cv.putAny(k, v) }
        cv.put("uuid", uuid); cv.put("cree_le", at); cv.put("modifie_le", at); cv.put("cree_par", user); cv.put("appareil_id", deviceId); cv.put("supprime", 0)
        if (geom != null) cv.put(Schema.GEOM, GpkgGeom.encode(geom, Schema.SRS))
        db.beginTransaction()
        try {
            db.insertOrThrow(table, null, cv)
            log(table, uuid, "creation", at)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return uuid
    }

    /**
     * Modifie un objet. Le journal garde le détail « champ : ancienne → nouvelle valeur » et,
     * pour un déplacement, la position d'origine.
     */
    fun update(table: String, uuid: String, values: Map<String, Any?>, geom: Geom? = null, operation: String = "modification", skipIfUnchanged: Boolean = false): Boolean {
        val at = now()
        val cv = ContentValues()
        values.forEach { (k, v) -> cv.putAny(k, v) }
        cv.put("modifie_le", at); cv.put("appareil_id", deviceId)
        if (geom != null) cv.put(Schema.GEOM, GpkgGeom.encode(geom, Schema.SRS))
        db.beginTransaction()
        try {
            val keys = values.keys.toList()
            val detail = ArrayList<String>()
            val hasGeom = table in geomTables
            db.rawQuery(
                "SELECT ${(keys + if (hasGeom) listOf(Schema.GEOM) else emptyList()).ifEmpty { listOf("fid") }.joinToString(",")} FROM $table WHERE uuid=?",
                arrayOf(uuid),
            ).use { c ->
                if (c.moveToFirst()) {
                    keys.forEachIndexed { i, k ->
                        val old: Any? = when (c.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> null
                            android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                            android.database.Cursor.FIELD_TYPE_BLOB -> "(binaire)"
                            else -> c.getString(i)
                        }
                        val new = values[k]
                        val same = old?.toString() == new?.toString() || (old is Number && new is Number && old.toDouble() == new.toDouble()) ||
                            (old is Long && new is Boolean && (old == 1L) == new)
                        if (!same) detail += "$k : ${show(old)} → ${show(new)}"
                    }
                    if (geom != null && hasGeom) {
                        val old = if (c.isNull(keys.size)) null else c.getBlob(keys.size)
                        if (old == null || !old.contentEquals(cv.getAsByteArray(Schema.GEOM))) geomText(old)?.let { detail += "position d'origine : $it" } ?: run { detail += "géométrie ajoutée" }
                    }
                }
            }
            if (skipIfUnchanged && detail.isEmpty()) { db.setTransactionSuccessful(); return false }
            db.update(table, cv, "uuid=?", arrayOf(uuid))
            log(table, uuid, operation, at, detail.joinToString(" ; ").ifEmpty { null })
            db.setTransactionSuccessful()
            return detail.isNotEmpty()
        } finally { db.endTransaction() }
    }

    /** Exécute [block] puis annule tout (aperçu d'un import : on compte sans rien écrire). */
    fun <T> dryRun(block: () -> T): T {
        db.beginTransaction()
        try { return block() } finally { db.endTransaction() }
    }

    /** UUID existants (non supprimés) d'une table. */
    fun uuids(table: String): Set<String> = db.rawQuery("SELECT uuid FROM $table WHERE supprime=0", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    /** Exécute [block] dans une seule transaction (plusieurs écritures liées : désordre + observation + photo…). */
    fun <T> tx(block: () -> T): T {
        db.beginTransaction()
        try { return block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    /** Suppression logique (l'objet reste dans la base, marqué supprimé). */
    fun softDelete(table: String, uuid: String, operation: String = "suppression") { update(table, uuid, mapOf("supprime" to 1), operation = operation) }

    /**
     * Écriture en masse (import, jeu de test) dans une seule transaction. Les objets sont journalisés
     * globalement (une ligne « import » par lot) pour ne pas doubler le volume.
     */
    fun insertMany(table: String, rows: Sequence<Pair<Map<String, Any?>, Geom?>>, label: String = "import"): Int {
        val at = now()
        var n = 0
        db.beginTransaction()
        try {
            val cv = ContentValues()
            for ((values, geom) in rows) {
                cv.clear()
                values.forEach { (k, v) -> cv.putAny(k, v) }
                if (!cv.containsKey("uuid")) cv.put("uuid", UUID.randomUUID().toString())
                cv.put("cree_le", at); cv.put("modifie_le", at); cv.put("cree_par", user); cv.put("appareil_id", deviceId); cv.put("supprime", 0)
                if (geom != null) cv.put(Schema.GEOM, GpkgGeom.encode(geom, Schema.SRS))
                db.insertOrThrow(table, null, cv)
                n++
            }
            log(table, "*", "$label ($n)", at)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        updateExtent(table)
        return n
    }

    /** Un import retrouvé dans le journal (une ligne par lot importé). */
    data class ImportRecord(val journalId: Long, val table: String, val label: String, val at: String, val remaining: Int)

    /**
     * Imports encore annulables : lignes « import … » du journal, non encore annulées, dont il reste des objets.
     * Les objets d'un même import partagent le même horodatage de création et le même appareil.
     */
    fun imports(): List<ImportRecord> {
        val undone = HashSet<String>()
        db.rawQuery("SELECT objet_uuid FROM journal WHERE objet_uuid LIKE 'import:%'", null).use { c -> while (c.moveToNext()) undone += c.getString(0) }
        val out = ArrayList<ImportRecord>()
        db.rawQuery(
            // les observations importées avec des désordres s'annulent avec eux
            "SELECT fid, table_nom, operation, horodatage, appareil_id FROM journal WHERE objet_uuid='*' AND operation LIKE 'import %' AND table_nom<>'observation' ORDER BY fid DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                if ("import:$id" in undone) continue
                val table = c.getString(1)
                val n = db.rawQuery(
                    "SELECT COUNT(*) FROM $table WHERE cree_le=? AND appareil_id=? AND supprime=0",
                    arrayOf(c.getString(3), c.getString(4)),
                ).use { k -> k.moveToFirst(); k.getInt(0) }
                if (n > 0) out += ImportRecord(id, table, c.getString(2), c.getString(3), n)
            }
        }
        return out
    }

    /** Annule un import : suppression logique de tous ses objets (rien n'est effacé), journalisée. Renvoie le nombre d'objets. */
    fun undoImport(journalId: Long): Int {
        val rec = imports().firstOrNull { it.journalId == journalId } ?: return 0
        val at = now()
        val device = db.rawQuery("SELECT appareil_id FROM journal WHERE fid=?", arrayOf("$journalId")).use { it.moveToFirst(); it.getString(0) }
        db.beginTransaction()
        try {
            if (rec.table == "desordre") db.execSQL(
                "UPDATE observation SET supprime=1, modifie_le=? WHERE supprime=0 AND desordre_id IN " +
                    "(SELECT uuid FROM desordre WHERE cree_le=? AND appareil_id=? AND supprime=0)",
                arrayOf<Any?>(at, rec.at, device),
            )
            db.execSQL(
                "UPDATE ${rec.table} SET supprime=1, modifie_le=? WHERE cree_le=? AND appareil_id=? AND supprime=0",
                arrayOf<Any?>(at, rec.at, device),
            )
            log(rec.table, "import:$journalId", "annulation ${rec.label} (${rec.remaining})", at)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        updateExtent(rec.table)
        return rec.remaining
    }

    // ------------------------------------------------------------------ lectures

    fun count(table: String): Int = db.rawQuery("SELECT COUNT(*) FROM $table WHERE supprime=0", null).use { it.moveToFirst(); it.getInt(0) }

    /** Rectangles englobants de tous les objets non supprimés (lecture de l'en-tête seulement). */
    fun bboxes(table: String): Pair<LongArray, Array<BBox>> {
        val ids = ArrayList<Long>(); val boxes = ArrayList<BBox>()
        db.rawQuery("SELECT fid, substr(${Schema.GEOM}, 1, 40) FROM $table WHERE supprime=0 AND ${Schema.GEOM} IS NOT NULL", null).use { c ->
            while (c.moveToNext()) {
                val b = GpkgGeom.bbox(c.getBlob(1)) ?: continue
                ids.add(c.getLong(0)); boxes.add(b)
            }
        }
        return ids.toLongArray() to boxes.toTypedArray()
    }

    fun features(table: String, fids: Collection<Long>, cols: List<String>): List<Feature> {
        val out = ArrayList<Feature>(fids.size)
        val colSql = (listOf("fid", "uuid", Schema.GEOM) + cols).joinToString(",")
        fids.chunked(500).forEach { chunk ->
            db.rawQuery("SELECT $colSql FROM $table WHERE fid IN (${chunk.joinToString(",")})", null).use { c -> while (c.moveToNext()) out += read(c, cols) }
        }
        return out
    }

    fun query(table: String, cols: List<String>, where: String = "supprime=0", args: Array<String>? = null, orderBy: String? = null, limit: Int? = null): List<Feature> {
        val sql = "SELECT fid, uuid, ${if (table in geomTables) Schema.GEOM else "NULL"}${cols.joinToString("") { ",$it" }} FROM $table WHERE $where" +
            (orderBy?.let { " ORDER BY $it" } ?: "") + (limit?.let { " LIMIT $it" } ?: "")
        return db.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(read(c, cols)) } }
    }

    private val geomTables = Schema.business.filter { it.geometry != null }.map { it.name }.toSet()

    private fun read(c: android.database.Cursor, cols: List<String>): Feature {
        val g = if (c.isNull(2)) null else runCatching { GpkgGeom.decode(c.getBlob(2)) }.getOrNull()
        val attrs = HashMap<String, Any?>()
        cols.forEachIndexed { i, k ->
            val j = 3 + i
            attrs[k] = when (c.getType(j)) {
                android.database.Cursor.FIELD_TYPE_NULL -> null
                android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(j)
                android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(j)
                else -> c.getString(j)
            }
        }
        return Feature(c.getLong(0), c.getString(1), g, attrs)
    }

    /** Met à jour l'emprise déclarée dans gpkg_contents (utilisée par QGIS pour le zoom sur la couche). */
    fun updateExtent(table: String) {
        if (table !in geomTables) return
        val (_, boxes) = bboxes(table)
        if (boxes.isEmpty()) return
        db.execSQL(
            "UPDATE gpkg_contents SET min_x=?, min_y=?, max_x=?, max_y=?, last_change=? WHERE table_name=?",
            arrayOf<Any?>(boxes.minOf { it.minX }, boxes.minOf { it.minY }, boxes.maxOf { it.maxX }, boxes.maxOf { it.maxY }, now(), table),
        )
    }

    /** Vide le journal WAL dans le fichier principal (avant copie ou export). */
    fun checkpoint() { runCatching { db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } } }

    fun close() = db.close()
}

/** CSV minimal (séparateur « ; » ou « , », guillemets doubles). */
object Csv {
    fun escape(s: String) = if (s.any { it == ';' || it == '"' || it == '\n' || it == ',' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun parse(text: String): List<List<String>> {
        val t = text.removePrefix("﻿")
        val firstLine = t.lineSequence().firstOrNull() ?: return emptyList()
        val sep = if (firstLine.count { it == ';' } >= firstLine.count { it == ',' }) ';' else ','
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>(); val cell = StringBuilder(); var q = false; var i = 0
        while (i < t.length) {
            val ch = t[i]
            when {
                q && ch == '"' && i + 1 < t.length && t[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' -> q = !q
                !q && ch == sep -> { row.add(cell.toString()); cell.clear() }
                !q && (ch == '\n' || ch == '\r') -> {
                    if (ch == '\r' && i + 1 < t.length && t[i + 1] == '\n') i++
                    row.add(cell.toString()); cell.clear()
                    if (row.any { it.isNotEmpty() }) rows.add(row)
                    row = ArrayList()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); if (row.any { it.isNotEmpty() }) rows.add(row) }
        return rows
    }
}
