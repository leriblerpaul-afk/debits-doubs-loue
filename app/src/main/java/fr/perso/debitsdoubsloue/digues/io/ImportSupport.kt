package fr.perso.debitsdoubsloue.digues.io

import fr.perso.debitsdoubsloue.digues.data.RefItem
import fr.perso.debitsdoubsloue.digues.data.Schema
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LineMerge

/** Outils communs aux imports d'objets de terrain (désordres, singularités). */
class ImportSupport(val db: TerrainDb, val layer: SourceLayer, val fields: Map<String, String?>, val labels: Map<String, String>, table: String) {
    val warnings = ArrayList<String>()
    var warningCount = 0
    fun warn(w: String) { warningCount++; warnings += w }

    private val refCache = HashMap<String, List<RefItem>>()
    fun refs(list: String) = refCache.getOrPut(list) { db.refs(list, activeOnly = false) }

    /** Colonnes du fichier qui ne correspondent à rien : gardées dans la description (« clé : valeur »). */
    val extras: List<String> = run {
        val used = fields.values.filterNotNull().toSet()
        val def = Schema.table(table)
        val schemaCols = (Schema.common + def.cols).map { it.name }.toSet() + setOf("date_debut", "date_fin", "fid", "uuid")
        layer.fields.filter { c -> c !in used && !ignored(c) && c.lowercase() !in schemaCols }
    }
    /** Colonne `uuid` du fichier (fichier exporté par l'appli puis corrigé dans QGIS). */
    val uuidCol: String? = layer.fields.firstOrNull { it.equals("uuid", true) }

    fun raw(a: Map<String, Any?>, k: String) = fields[k]?.let { a[it] }?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "NULL" }
    fun num(a: Map<String, Any?>, k: String) = raw(a, k)?.replace(',', '.')?.toDoubleOrNull()
    fun mapped(k: String) = fields[k] != null

    /** Code SIRS vérifié : code exact, sinon libellé identique ; sinon vide + avertissement. */
    fun code(a: Map<String, Any?>, k: String, list: String?, name: String): String? {
        val v = raw(a, k) ?: return null
        list ?: return v
        val c = v.removeSuffix(".0")
        val l = refs(list)
        l.firstOrNull { it.code == c }?.let { return it.code }
        l.firstOrNull { Importer.norm(it.libelle) == Importer.norm(v) }?.let { return it.code }
        warn("« $name » : valeur « $v » inconnue pour « ${labels[k] ?: k} » (champ laissé vide).")
        return null
    }

    fun extrasText(a: Map<String, Any?>) = extras.mapNotNull { c -> a[c]?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "NULL" }?.let { "$c : $it" } }

    /** Géométrie simplifiée : multipoint → point, multiligne → ligne assemblée. */
    fun geometry(g0: Geom): Geom = when (g0) {
        is Geom.Multi -> when (g0.kind) { 4 -> g0.parts.first(); 5 -> Geom.Line(LineMerge.merge(g0.lines()).xy); else -> g0 }
        else -> g0
    }

    companion object {
        /** Colonnes ignorées : relecture QGIS (`*_libelle`) et techniques. */
        fun ignored(col: String): Boolean {
            val n = col.lowercase()
            return n.endsWith("_libelle") || n == "fid" || n == "ogc_fid" || n == "geom" || n == "geometry" || n == "the_geom"
        }

        fun guess(cols: List<String>, names: Collection<String>): Map<String, String?> = names.associateWith { k ->
            cols.firstOrNull { !ignored(it) && Importer.norm(it) == Importer.norm(k) }
        }

        fun extent(geoms: List<Geom?>) = geoms.mapNotNull { it?.bbox }.takeIf { it.isNotEmpty() }?.let { b ->
            doubleArrayOf(b.minOf { it.minX }, b.minOf { it.minY }, b.maxOf { it.maxX }, b.maxOf { it.maxY })
        }
    }
}
