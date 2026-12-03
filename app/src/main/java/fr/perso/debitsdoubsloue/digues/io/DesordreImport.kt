package fr.perso.debitsdoubsloue.digues.io

import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.terrain.TerrainEditor
import java.time.LocalDate
import java.util.UUID

/**
 * Import des désordres (fichiers préparés pour le Syndicat ou exportés de QGIS).
 * Un objet du fichier → 1 désordre + 1 observation ; codes SIRS vérifiés ; rattachement au tronçon
 * (code_externe, sinon le plus proche) et repérage recalculé ; colonnes en plus gardées dans la description.
 * Colonne `uuid` d'un objet existant → mise à jour du désordre (pas de nouvelle observation).
 */
object DesordreImport {
    /** Champ du modèle → liste de valeurs éventuelle. */
    private val known: Map<String, String?> = linkedMapOf(
        "troncon" to null, "categorie" to "RefCategorieDesordre", "type" to "RefTypeDesordre", "cote" to "RefCote", "position" to "RefPosition",
        "source" to "RefSource", "statut" to "LocalStatutDesordre", "lieu_dit" to null, "description" to null, "date_debut" to null, "date_fin" to null,
        "a_verifier" to null, "pr_debut" to null,
        "date" to null, "urgence" to "RefUrgence", "origine" to "LocalOrigine", "suite" to "RefSuiteApporter", "evolution" to "LocalEvolution",
        "observateur" to null, "longueur" to null, "largeur" to null, "profondeur" to null, "visite" to null,
    )
    private val desordreKeys = listOf("categorie", "type", "cote", "position", "source", "statut", "lieu_dit", "date_debut", "date_fin", "a_verifier")
    val fieldNames: List<String> get() = known.keys.toList()
    val fieldLabels = mapOf(
        "troncon" to "Tronçon (code d'origine)", "categorie" to "Catégorie", "type" to "Type", "cote" to "Côté", "position" to "Position",
        "source" to "Source", "statut" to "Statut", "lieu_dit" to "Lieu-dit", "description" to "Description", "date_debut" to "Date de début",
        "date_fin" to "Date de fin", "a_verifier" to "À vérifier", "pr_debut" to "PR (si non rattaché)", "date" to "Date de l'observation",
        "urgence" to "Urgence", "origine" to "Origine", "suite" to "Suite à apporter", "evolution" to "Évolution", "observateur" to "Observateur",
        "longueur" to "Longueur (m)", "largeur" to "Largeur (m)", "profondeur" to "Profondeur (m)", "visite" to "Visite",
    )

    fun ignored(col: String) = ImportSupport.ignored(col)
    fun guess(cols: List<String>): Map<String, String?> = ImportSupport.guess(cols, known.keys)

    fun run(db: TerrainDb, source: SourceLayer, map: Mapping, maxDist: Double): ImportResult {
        val layer = source.toL93()
        val x = ImportSupport(db, layer, map.fields, fieldLabels, "desordre")
        if (layer.epsg == null) x.warn("Système de coordonnées inconnu : coordonnées supposées en Lambert-93.")
        val rep = TerrainEditor(db).reperage()
        val typeParent = x.refs("RefTypeDesordre").associate { it.code to it.parent }
        val existing = if (x.uuidCol != null) db.uuids("desordre") else emptySet()
        val visites = HashMap<String, String>()
        db.query("visite", listOf("nom")).forEach { v -> v.str("nom")?.let { visites[Importer.norm(it)] = v.uuid } }
        val today = LocalDate.now().toString()

        val desRows = ArrayList<Pair<Map<String, Any?>, Geom?>>()
        val obsRows = ArrayList<Pair<Map<String, Any?>, Geom?>>()
        val geoms = ArrayList<Geom?>()
        var linked = 0; var unlinked = 0; var updated = 0; var unchanged = 0
        layer.features.forEachIndexed { i, (a, g0) ->
            val name = x.raw(a, "lieu_dit") ?: x.raw(a, "description")?.take(40) ?: "objet n° ${i + 1}"
            fun code(k: String) = x.code(a, k, known[k], name)
            val g = x.geometry(g0)
            geoms += g
            val d = HashMap<String, Any?>()
            var categorie = code("categorie")
            val type = code("type")
            val parent = type?.let { typeParent[it] }
            if (type != null && parent != null) {
                if (categorie == null) categorie = parent
                else if (categorie != parent) x.warn("« $name » : le type ne correspond pas à la catégorie indiquée (vérifier).")
            }
            d["categorie"] = categorie; d["type"] = type
            d["cote"] = code("cote"); d["position"] = code("position"); d["source"] = code("source")
            d["statut"] = code("statut")
            d["lieu_dit"] = x.raw(a, "lieu_dit"); d["a_verifier"] = x.raw(a, "a_verifier")
            d["date_debut"] = x.raw(a, "date_debut") ?: x.raw(a, "date")?.take(10)
            d["date_fin"] = x.raw(a, "date_fin")
            val more = x.extrasText(a)
            d["description"] = (listOfNotNull(x.raw(a, "description")) + more).joinToString("\n").ifEmpty { null }
            // rattachement : code du tronçon, sinon le plus proche, sinon non rattaché (mais importé)
            val wanted = x.raw(a, "troncon")
            val t = rep.byCode(wanted)
            if (wanted != null && t == null) x.warn("« $name » : tronçon « $wanted » introuvable, rattachement au plus proche.")
            val (cols, r) = rep.columns(g, maxDist, t)
            if (r != null) { linked++; d.putAll(cols) } else {
                unlinked++
                d.putAll(fr.perso.debitsdoubsloue.digues.terrain.Reperage.emptyCols)
                d["pr_debut"] = x.num(a, "pr_debut"); d["pr_fin"] = x.num(a, "pr_debut")
            }
            // ré-import : mise à jour des seuls champs présents dans le fichier (+ repérage recalculé)
            val uuid = x.uuidCol?.let { a[it]?.toString()?.trim() }?.takeIf { it in existing }
            if (uuid != null) {
                val keep = desordreKeys.filter { x.mapped(it) || (it == "date_debut" && x.mapped("date")) } + cols.keys.ifEmpty { fr.perso.debitsdoubsloue.digues.terrain.Reperage.emptyCols.keys } +
                    if (x.mapped("description") || more.isNotEmpty()) listOf("description") else emptyList()
                if (db.update("desordre", uuid, d.filterKeys { it in keep }, g, operation = "mise à jour (import ${source.name})", skipIfUnchanged = true)) updated++ else unchanged++
                return@forEachIndexed
            }
            if (d["statut"] == null) d["statut"] = "OUVERT"
            val newUuid = UUID.randomUUID().toString()
            d["uuid"] = newUuid
            desRows += d to g
            // première observation
            val o = HashMap<String, Any?>()
            o["desordre_id"] = newUuid
            o["date"] = x.raw(a, "date") ?: d["date_debut"] ?: today
            o["urgence"] = code("urgence"); o["origine"] = code("origine"); o["suite"] = code("suite"); o["evolution"] = code("evolution")
            o["observateur"] = x.raw(a, "observateur")
            o["longueur"] = x.num(a, "longueur"); o["largeur"] = x.num(a, "largeur"); o["profondeur"] = x.num(a, "profondeur")
            x.raw(a, "visite")?.let { nom ->
                o["visite_id"] = visites.getOrPut(Importer.norm(nom)) { db.insert("visite", mapOf("nom" to nom, "debut" to o["date"])) }
            }
            obsRows += o to null
        }
        if (unlinked > 0) x.warn("$unlinked désordre(s) sans tronçon à moins de ${maxDist.toInt()} m : importés sans rattachement.")
        val n = if (desRows.isEmpty()) 0 else db.tx {
            db.insertMany("desordre", desRows.asSequence(), "import ${source.name}").also {
                db.insertMany("observation", obsRows.asSequence(), "import ${source.name}")
            }
        }
        return ImportResult(n, linked, x.warnings.distinct().take(30), x.warningCount, ImportSupport.extent(geoms), updated, unchanged)
    }
}
