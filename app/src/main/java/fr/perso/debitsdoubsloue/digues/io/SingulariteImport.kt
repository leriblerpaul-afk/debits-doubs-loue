package fr.perso.debitsdoubsloue.digues.io

import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.terrain.Reperage
import fr.perso.debitsdoubsloue.digues.terrain.TerrainEditor

/**
 * Import des singularités (réseaux, ouvrages, échelles…) : classe SIRS → type dans la liste de la classe,
 * rattachement et repérage comme pour les désordres, colonnes en plus gardées dans la description,
 * mise à jour par `uuid` pour un fichier exporté par l'appli.
 */
object SingulariteImport {
    private val known = listOf(
        "libelle", "classe", "type", "cote", "position", "description", "troncon", "pr_debut", "largeur", "diametre", "date_debut", "date_fin", "a_verifier",
    )
    private val ownKeys = listOf("libelle", "classe", "type", "cote", "position", "largeur", "diametre", "date_debut", "date_fin", "a_verifier")
    val fieldNames get() = known
    val fieldLabels = mapOf(
        "libelle" to "Libellé", "classe" to "Classe SIRS", "type" to "Type", "cote" to "Côté", "position" to "Position", "description" to "Description",
        "troncon" to "Tronçon (code d'origine)", "pr_debut" to "PR (si non rattaché)", "largeur" to "Largeur (m)", "diametre" to "Diamètre (m)",
        "date_debut" to "Date de début", "date_fin" to "Date de fin", "a_verifier" to "À vérifier",
    )

    fun guess(cols: List<String>) = ImportSupport.guess(cols, known)

    fun run(db: TerrainDb, source: SourceLayer, map: Mapping, maxDist: Double): ImportResult {
        val layer = source.toL93()
        val x = ImportSupport(db, layer, map.fields, fieldLabels, "singularite")
        if (layer.epsg == null) x.warn("Système de coordonnées inconnu : coordonnées supposées en Lambert-93.")
        val ed = TerrainEditor(db)
        val rep = ed.reperage()
        val existing = if (x.uuidCol != null) db.uuids("singularite") else emptySet()
        val rows = ArrayList<Pair<Map<String, Any?>, Geom?>>()
        val geoms = ArrayList<Geom?>()
        var linked = 0; var unlinked = 0; var updated = 0; var unchanged = 0
        layer.features.forEachIndexed { i, (a, g0) ->
            val name = x.raw(a, "libelle") ?: "objet n° ${i + 1}"
            val g = x.geometry(g0)
            geoms += g
            val v = HashMap<String, Any?>()
            val classe = x.code(a, "classe", "LocalClasseSingularite", name)
            v["classe"] = classe
            val list = ed.typeList(classe)
            v["type"] = when {
                x.raw(a, "type") == null -> null
                list == null -> { if (classe == null) x.warn("« $name » : type sans classe connue (laissé vide)."); null }
                else -> x.code(a, "type", list, name)
            }
            v["cote"] = x.code(a, "cote", "RefCote", name); v["position"] = x.code(a, "position", "RefPosition", name)
            v["libelle"] = x.raw(a, "libelle"); v["a_verifier"] = x.raw(a, "a_verifier")
            v["largeur"] = x.num(a, "largeur"); v["diametre"] = x.num(a, "diametre")
            v["date_debut"] = x.raw(a, "date_debut"); v["date_fin"] = x.raw(a, "date_fin")
            val more = x.extrasText(a)
            v["description"] = (listOfNotNull(x.raw(a, "description")) + more).joinToString("\n").ifEmpty { null }
            val wanted = x.raw(a, "troncon")
            val t = rep.byCode(wanted)
            if (wanted != null && t == null) x.warn("« $name » : tronçon « $wanted » introuvable, rattachement au plus proche.")
            val (cols, r) = rep.columns(g, maxDist, t)
            if (r != null) { linked++; v.putAll(cols) } else {
                unlinked++
                v.putAll(Reperage.emptyCols); v["pr_debut"] = x.num(a, "pr_debut"); v["pr_fin"] = x.num(a, "pr_debut")
            }
            val uuid = x.uuidCol?.let { a[it]?.toString()?.trim() }?.takeIf { it in existing }
            if (uuid != null) {
                val keep = ownKeys.filter { x.mapped(it) } + Reperage.emptyCols.keys + if (x.mapped("description") || more.isNotEmpty()) listOf("description") else emptyList()
                if (db.update("singularite", uuid, v.filterKeys { it in keep }, g, operation = "mise à jour (import ${source.name})", skipIfUnchanged = true)) updated++ else unchanged++
                return@forEachIndexed
            }
            rows += v to g
        }
        if (unlinked > 0) x.warn("$unlinked singularité(s) sans tronçon à moins de ${maxDist.toInt()} m : importées sans rattachement.")
        val n = if (rows.isEmpty()) 0 else db.insertMany("singularite", rows.asSequence(), "import ${source.name}")
        return ImportResult(n, linked, x.warnings.distinct().take(30), x.warningCount, ImportSupport.extent(geoms), updated, unchanged)
    }
}
