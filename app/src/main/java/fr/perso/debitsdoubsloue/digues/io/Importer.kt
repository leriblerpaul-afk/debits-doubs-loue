package fr.perso.debitsdoubsloue.digues.io

import fr.perso.debitsdoubsloue.digues.data.Schema
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LineMerge
import fr.perso.debitsdoubsloue.digues.geo.LinearRef
import fr.perso.debitsdoubsloue.digues.geo.RTree
import java.text.Normalizer

/** Couche cible de l'import. */
enum class Target(val table: String, val label: String) {
    SYSTEME("systeme_endiguement", "Systèmes d'endiguement"),
    DIGUE("digue", "Digues"),
    TRONCON("troncon", "Tronçons de gestion"),
    BORNE("borne", "Bornes"),
    DESORDRE("desordre", "Désordres"),
    SINGULARITE("singularite", "Singularités"),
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
    /** Désordres : champ du modèle → colonne du fichier (correspondance automatique par nom). */
    val fields: Map<String, String?> = emptyMap(),
)

/** Résultat d'un import. [warnings] : messages distincts (les 30 premiers), [warningCount] : nombre total d'alertes. */
data class ImportResult(
    val imported: Int,
    val linked: Int,
    val warnings: List<String>,
    val warningCount: Int = warnings.size,
    /** Emprise Lambert-93 des objets importés (minX, minY, maxX, maxY), pour cadrer la carte. */
    val extent: DoubleArray? = null,
    /** Ré-import par uuid : objets mis à jour, et objets retrouvés mais identiques. */
    val updated: Int = 0,
    val unchanged: Int = 0,
) {
    /** Résumé d'un aperçu : « 12 modifiés, 3 nouveaux, 0 supprimé ». */
    fun summary() = "$updated modifié${if (updated > 1) "s" else ""}, $imported nouveau${if (imported > 1) "x" else ""}, 0 supprimé" +
        if (unchanged > 0) " ($unchanged inchangé${if (unchanged > 1) "s" else ""})" else ""
    val hasWarnings get() = warningCount > 0
    /** Titre du bandeau d'avertissement, ou null s'il n'y en a pas. */
    fun warningTitle(): String? = when (warningCount) {
        0 -> null
        1 -> "1 avertissement : à vérifier avant d'aller sur le terrain"
        else -> "$warningCount avertissements : à vérifier avant d'aller sur le terrain"
    }
}

object Importer {
    /** Interruption tolérée entre deux parties d'un tronçon (m) avant avertissement. */
    const val MAX_GAP = 5.0

    /** Type d'objet proposé d'après la géométrie et le nom de la couche. */
    fun suggestTarget(layer: SourceLayer): Target {
        val n = norm(layer.name)
        return when {
            "desordre" in n -> Target.DESORDRE
            "singular" in n -> Target.SINGULARITE
            layer.isPoint -> Target.BORNE
            "syst" in n -> Target.SYSTEME
            layer.isPolygon -> Target.SYSTEME
            "digue" in n && "tron" !in n -> Target.DIGUE
            else -> Target.TRONCON
        }
    }

    internal fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]"), "")

    /** Propose une correspondance d'après les noms de champs courants. */
    fun guess(layer: SourceLayer, target: Target): Mapping {
        if (target == Target.DESORDRE) return Mapping(target, fields = DesordreImport.guess(layer.fields))
        if (target == Target.SINGULARITE) return Mapping(target, fields = SingulariteImport.guess(layer.fields))
        fun find(vararg keys: String) = layer.fields.firstOrNull { f -> keys.any { k -> norm(f) == k } }
            ?: layer.fields.firstOrNull { f -> keys.any { k -> norm(f).contains(k) } }
        val parentKeys = when (target) {
            Target.SYSTEME -> emptyArray()
            Target.DIGUE -> arrayOf("systeme", "se", "systemeendiguement", "systemeid")
            Target.TRONCON -> arrayOf("digue", "digueid", "nomdigue")
            Target.BORNE -> arrayOf("troncon", "tronconid", "lineaire", "linearid")
            Target.DESORDRE, Target.SINGULARITE -> emptyArray()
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

    /** Aperçu sans rien écrire : combien d'objets seraient modifiés, créés, inchangés. */
    fun preview(db: TerrainDb, source: SourceLayer, map: Mapping, maxDist: Double = 50.0): ImportResult = db.dryRun { run(db, source, map, maxDist) }

    fun run(db: TerrainDb, source: SourceLayer, map: Mapping, maxDist: Double = 50.0): ImportResult {
        if (map.target == Target.DESORDRE) return DesordreImport.run(db, source, map, maxDist)
        if (map.target == Target.SINGULARITE) return SingulariteImport.run(db, source, map, maxDist)
        val layer = source.toL93()
        val warnings = ArrayList<String>()
        var warningCount = 0
        fun warn(w: String) { warningCount++; warnings += w }
        if (layer.epsg == null) warn("Système de coordonnées inconnu : coordonnées supposées en Lambert-93.")
        val uuidCol = layer.fields.firstOrNull { it.equals("uuid", true) }
        val existing = if (uuidCol != null) db.uuids(map.target.table) else emptySet()
        var updated = 0; var unchanged = 0
        val parentIndex = when (map.target) {
            Target.SYSTEME -> emptyMap()
            Target.DIGUE -> index(db, "systeme_endiguement")
            Target.TRONCON -> index(db, "digue")
            Target.BORNE -> index(db, "troncon")
            Target.DESORDRE, Target.SINGULARITE -> emptyMap()
        }
        var linked = 0
        // bornes sans tronçon : rattachement au tronçon le plus proche (≤ 50 m) et calcul du PR
        val troncons = if (map.target == Target.BORNE) db.query("troncon", listOf("libelle")).filter { it.geom != null } else emptyList()
        val tIndex = if (troncons.isNotEmpty()) RTree.build(LongArray(troncons.size) { it.toLong() }, Array(troncons.size) { troncons[it].geom!!.bbox }) else null

        val rows = layer.features.mapIndexedNotNull { idx, (a, g0) ->
            fun s(k: String?) = k?.let { a[it] }?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val name = s(map.libelle) ?: s(map.code) ?: "objet n° ${idx + 1}"
            val g: Geom = when (map.target) {
                Target.TRONCON -> {
                    val lines = g0.lines()
                    if (lines.isEmpty()) { warn("Objet ignoré : un tronçon doit être une ligne."); return@mapIndexedNotNull null }
                    val merged = LineMerge.merge(lines)
                    merged.gapsOver(MAX_GAP).forEach { gap ->
                        warn("Tronçon « $name » : interruption de ${"%.0f".format(gap)} m entre deux parties (raccordées en ligne droite).")
                    }
                    Geom.Line(merged.xy)
                }
                Target.BORNE -> when (g0) {
                    is Geom.Point -> g0
                    is Geom.Multi -> (g0.parts.firstOrNull() as? Geom.Point) ?: return@mapIndexedNotNull null
                    else -> { warn("Objet ignoré : une borne doit être un point."); return@mapIndexedNotNull null }
                }
                else -> g0
            }
            val values = HashMap<String, Any?>()
            values["libelle"] = s(map.libelle)
            values["code_externe"] = s(map.code)
            values["commentaire"] = s(map.commentaire)
            val parentUuid = s(map.parent)?.let { parentIndex[norm(it)] }
            if (s(map.parent) != null && parentUuid == null) warn("« ${s(map.parent)} » introuvable parmi les objets parents déjà importés (« $name » importé sans rattachement).")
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
                Target.SYSTEME, Target.DESORDRE, Target.SINGULARITE -> Unit
            }
            // ré-import d'un fichier exporté par l'appli : mise à jour (champs du fichier seulement) au lieu d'une création
            val uuid = uuidCol?.let { a[it]?.toString()?.trim() }?.takeIf { it in existing }
            if (uuid != null) {
                val keep = buildSet {
                    if (map.libelle != null) add("libelle"); if (map.code != null) add("code_externe"); if (map.commentaire != null) add("commentaire")
                    when (map.target) {
                        Target.DIGUE -> if (map.parent != null) add("systeme_id")
                        Target.TRONCON -> { add("longueur"); if (map.parent != null) add("digue_id") }
                        Target.BORNE -> { add("troncon_id"); add("pr") }
                        else -> Unit
                    }
                }
                if (db.update(map.target.table, uuid, values.filterKeys { it in keep }, g, operation = "mise à jour (import ${source.name})", skipIfUnchanged = true)) updated++ else unchanged++
                return@mapIndexedNotNull null
            }
            values to g
        }
        if (map.target == Target.BORNE) rows.count { it.first["troncon_id"] == null }.takeIf { it > 0 }?.let {
            warn("$it borne(s) sans tronçon (aucun tronçon à moins de 50 m) : PR non calculé.")
        }
        val n = if (rows.isEmpty()) 0 else db.insertMany(map.target.table, rows.asSequence(), "import ${source.name}")
        val ext = rows.mapNotNull { it.second?.bbox }.takeIf { it.isNotEmpty() }?.let { b ->
            doubleArrayOf(b.minOf { it.minX }, b.minOf { it.minY }, b.maxOf { it.maxX }, b.maxOf { it.maxY })
        }
        return ImportResult(n, linked, warnings.distinct().take(30), warningCount, ext, updated, unchanged)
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
