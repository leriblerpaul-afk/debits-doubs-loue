package fr.perso.debitsdoubsloue.digues.io

import fr.perso.debitsdoubsloue.digues.data.Schema
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LinearRef
import fr.perso.debitsdoubsloue.digues.geo.RTree
import java.text.Normalizer

/** Couche cible de l'import. */
enum class Target(val table: String, val label: String) {
    SYSTEME("systeme_endiguement", "Systèmes d'endiguement"),
    DIGUE("digue", "Digues"),
    TRONCON("troncon", "Tronçons de gestion"),
    BORNE("borne", "Bornes"),
}

/**
 * Correspondance des champs du fichier source avec le modèle.
 * [parent] = champ contenant le nom (ou l'identifiant) de l'objet parent : SE pour une digue, digue pour un tronçon,
 * tronçon pour une borne. Rapprochement par libellé ou identifiant d'origine, sans tenir compte des accents ni de la casse.
 */
data class Mapping(
    val target: Target,
    val libelle: String? = null,
    val code: String? = null,
    val parent: String? = null,
    val pr: String? = null,
    val commentaire: String? = null,
)

data class ImportResult(val imported: Int, val linked: Int, val warnings: List<String>)

object Importer {
    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]"), "")

    /** Propose une correspondance d'après les noms de champs courants. */
    fun guess(layer: SourceLayer, target: Target): Mapping {
        fun find(vararg keys: String) = layer.fields.firstOrNull { f -> keys.any { k -> norm(f) == k } }
            ?: layer.fields.firstOrNull { f -> keys.any { k -> norm(f).contains(k) } }
        val parentKeys = when (target) {
            Target.SYSTEME -> emptyArray()
            Target.DIGUE -> arrayOf("systeme", "se", "systemeendiguement", "systemeid")
            Target.TRONCON -> arrayOf("digue", "digueid", "nomdigue")
            Target.BORNE -> arrayOf("troncon", "tronconid", "lineaire", "linearid")
        }
        return Mapping(
            target,
            libelle = find("libelle", "nom", "name", "designation", "intitule", "lib"),
            code = find("id", "identifiant", "code", "uuid", "idsirs"),
            parent = if (parentKeys.isEmpty()) null else find(*parentKeys),
            pr = if (target == Target.BORNE) find("pr", "valeurpr", "pk", "prborne") else null,
            commentaire = find("commentaire", "comment", "remarque", "observation"),
        )
    }

    /** Dictionnaire libellé/identifiant d'origine → UUID pour une table déjà importée. */
    private fun index(db: TerrainDb, table: String): Map<String, String> {
        val m = HashMap<String, String>()
        db.query(table, listOf("libelle", "code_externe")).forEach { f ->
            f.str("libelle")?.let { m[norm(it)] = f.uuid }
            f.str("code_externe")?.let { m[norm(it)] = f.uuid }
            m[norm(f.uuid)] = f.uuid
        }
        return m
    }

    fun run(db: TerrainDb, source: SourceLayer, map: Mapping): ImportResult {
        val layer = source.toL93()
        val warnings = ArrayList<String>()
        if (layer.epsg == null) warnings += "Système de coordonnées inconnu : coordonnées supposées en Lambert-93."
        val parentIndex = when (map.target) {
            Target.SYSTEME -> emptyMap()
            Target.DIGUE -> index(db, "systeme_endiguement")
            Target.TRONCON -> index(db, "digue")
            Target.BORNE -> index(db, "troncon")
        }
        var linked = 0
        // bornes sans tronçon : rattachement au tronçon le plus proche (≤ 50 m) et calcul du PR
        val troncons = if (map.target == Target.BORNE) db.query("troncon", listOf("libelle")).filter { it.geom != null } else emptyList()
        val tIndex = if (troncons.isNotEmpty()) RTree.build(LongArray(troncons.size) { it.toLong() }, Array(troncons.size) { troncons[it].geom!!.bbox }) else null

        val rows = layer.features.mapNotNull { (a, g0) ->
            fun s(k: String?) = k?.let { a[it] }?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val g: Geom = when (map.target) {
                Target.TRONCON -> {
                    val lines = g0.lines()
                    if (lines.isEmpty()) { warnings += "Objet ignoré : un tronçon doit être une ligne."; return@mapNotNull null }
                    Geom.Line(lines.reduce { acc, l -> acc + l })
                }
                Target.BORNE -> when (g0) {
                    is Geom.Point -> g0
                    is Geom.Multi -> (g0.parts.firstOrNull() as? Geom.Point) ?: return@mapNotNull null
                    else -> { warnings += "Objet ignoré : une borne doit être un point."; return@mapNotNull null }
                }
                else -> g0
            }
            val values = HashMap<String, Any?>()
            values["libelle"] = s(map.libelle)
            values["code_externe"] = s(map.code)
            values["commentaire"] = s(map.commentaire)
            val parentUuid = s(map.parent)?.let { parentIndex[norm(it)] }
            if (s(map.parent) != null && parentUuid == null) warnings += "« ${s(map.parent)} » introuvable parmi les objets parents déjà importés."
            if (parentUuid != null) linked++
            when (map.target) {
                Target.DIGUE -> values["systeme_id"] = parentUuid
                Target.TRONCON -> { values["digue_id"] = parentUuid; values["longueur"] = LinearRef.length((g as Geom.Line).xy) }
                Target.BORNE -> {
                    val p = g as Geom.Point
                    var tronconId = parentUuid
                    var pr = s(map.pr)?.replace(',', '.')?.toDoubleOrNull()
                    if (tIndex != null && (tronconId == null || pr == null)) {
                        val cand = tIndex.search(p.bbox.expand(50.0)).map { troncons[it.toInt()] }
                            .filter { tronconId == null || it.uuid == tronconId }
                            .map { t -> t to LinearRef.project((t.geom as Geom.Line).xy, p.x, p.y) }
                            .minByOrNull { it.second.distance }
                        if (cand != null && cand.second.distance <= 50.0) {
                            if (tronconId == null) { tronconId = cand.first.uuid; linked++ }
                            if (pr == null) pr = cand.second.pr
                        }
                    }
                    values["troncon_id"] = tronconId; values["pr"] = pr; values["fictive"] = false
                }
                Target.SYSTEME -> Unit
            }
            values to g
        }
        val n = db.insertMany(map.target.table, rows.asSequence(), "import ${source.name}")
        return ImportResult(n, linked, warnings.distinct().take(20))
    }

    /** Recalcule le PR et le tronçon des bornes (après l'import des tronçons, par exemple). */
    fun recomputeBornes(db: TerrainDb, maxDist: Double = 50.0): Int {
        val troncons = db.query("troncon", emptyList()).filter { it.geom is Geom.Line }
        if (troncons.isEmpty()) return 0
        val idx = RTree.build(LongArray(troncons.size) { it.toLong() }, Array(troncons.size) { troncons[it].geom!!.bbox })
        var n = 0
        for (b in db.query("borne", listOf("troncon_id", "pr"))) {
            val p = b.geom as? Geom.Point ?: continue
            val best = idx.search(p.bbox.expand(maxDist)).map { troncons[it.toInt()] }
                .map { t -> t to LinearRef.project((t.geom as Geom.Line).xy, p.x, p.y) }
                .minByOrNull { it.second.distance } ?: continue
            if (best.second.distance > maxDist) continue
            db.update(Schema.borne.name, b.uuid, mapOf("troncon_id" to best.first.uuid, "pr" to best.second.pr))
            n++
        }
        return n
    }
}
