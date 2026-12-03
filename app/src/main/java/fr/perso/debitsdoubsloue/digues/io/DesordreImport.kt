package fr.perso.debitsdoubsloue.digues.io

import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LineMerge
import fr.perso.debitsdoubsloue.digues.terrain.TerrainEditor
import java.time.LocalDate
import java.util.UUID

/**
 * Import des désordres (fichiers préparés pour le Syndicat ou exportés de QGIS).
 * Un objet du fichier → 1 désordre + 1 observation ; codes SIRS vérifiés ; rattachement au tronçon
 * (code_externe, sinon le plus proche) et repérage recalculé ; colonnes en plus gardées dans la description.
 */
object DesordreImport {
    /** Champs reconnus : champ du modèle → (table, liste de valeurs éventuelle). */
    private val known: Map<String, Pair<String, String?>> = linkedMapOf(
        "troncon" to ("lien" to null),
        "categorie" to ("desordre" to "RefCategorieDesordre"), "type" to ("desordre" to "RefTypeDesordre"),
        "cote" to ("desordre" to "RefCote"), "position" to ("desordre" to "RefPosition"), "source" to ("desordre" to "RefSource"),
        "statut" to ("desordre" to "LocalStatutDesordre"), "lieu_dit" to ("desordre" to null), "description" to ("desordre" to null),
        "date_debut" to ("desordre" to null), "date_fin" to ("desordre" to null), "a_verifier" to ("desordre" to null),
        "pr_debut" to ("lien" to null),
        "date" to ("observation" to null), "urgence" to ("observation" to "RefUrgence"), "origine" to ("observation" to "LocalOrigine"),
        "suite" to ("observation" to "RefSuiteApporter"), "evolution" to ("observation" to "LocalEvolution"),
        "observateur" to ("observation" to null), "longueur" to ("observation" to null), "largeur" to ("observation" to null),
        "profondeur" to ("observation" to null), "visite" to ("lien" to null),
    )
    val fieldNames: List<String> get() = known.keys.toList()
    val fieldLabels = mapOf(
        "troncon" to "Tronçon (code d'origine)", "categorie" to "Catégorie", "type" to "Type", "cote" to "Côté", "position" to "Position",
        "source" to "Source", "statut" to "Statut", "lieu_dit" to "Lieu-dit", "description" to "Description", "date_debut" to "Date de début",
        "date_fin" to "Date de fin", "a_verifier" to "À vérifier", "pr_debut" to "PR (si non rattaché)", "date" to "Date de l'observation",
        "urgence" to "Urgence", "origine" to "Origine", "suite" to "Suite à apporter", "evolution" to "Évolution", "observateur" to "Observateur",
        "longueur" to "Longueur (m)", "largeur" to "Largeur (m)", "profondeur" to "Profondeur (m)", "visite" to "Visite",
    )

    /** Colonnes ignorées : relecture QGIS (`*_libelle`) et techniques. */
    fun ignored(col: String): Boolean {
        val n = col.lowercase()
        return n.endsWith("_libelle") || n == "fid" || n == "ogc_fid" || n == "geom" || n == "geometry" || n == "the_geom"
    }

    /** Correspondance automatique : colonne portant le nom du champ (sans tenir compte des accents ni de la casse). */
    fun guess(cols: List<String>): Map<String, String?> = known.keys.associateWith { k ->
        cols.firstOrNull { !ignored(it) && Importer.norm(it) == Importer.norm(k) }
    }

    fun run(db: TerrainDb, source: SourceLayer, map: Mapping, maxDist: Double): ImportResult {
        val layer = source.toL93()
        val warnings = ArrayList<String>()
        var warningCount = 0
        fun warn(w: String) { warningCount++; warnings += w }
        if (layer.epsg == null) warn("Système de coordonnées inconnu : coordonnées supposées en Lambert-93.")
        val f = map.fields
        val used = f.values.filterNotNull().toSet()
        val extras = layer.fields.filter { it !in used && !ignored(it) }
        val rep = TerrainEditor(db).reperage()
        val refs = known.values.mapNotNull { it.second }.distinct().associateWith { db.refs(it, activeOnly = false) }
        val typeParent = refs.getValue("RefTypeDesordre").associate { it.code to it.parent }
        val visites = HashMap<String, String>()
        db.query("visite", listOf("nom")).forEach { v -> v.str("nom")?.let { visites[Importer.norm(it)] = v.uuid } }
        val today = LocalDate.now().toString()

        val desRows = ArrayList<Pair<Map<String, Any?>, Geom?>>()
        val obsRows = ArrayList<Pair<Map<String, Any?>, Geom?>>()
        var linked = 0; var unlinked = 0
        layer.features.forEachIndexed { i, (a, g0) ->
            fun raw(k: String) = f[k]?.let { a[it] }?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "NULL" }
            val name = raw("lieu_dit") ?: raw("description")?.take(40) ?: "objet n° ${i + 1}"
            /** Code SIRS vérifié : code exact, sinon libellé identique ; sinon vide + avertissement. */
            fun code(k: String): String? {
                val v = raw(k) ?: return null
                val list = refs[known.getValue(k).second] ?: return v
                val c = v.removeSuffix(".0")
                list.firstOrNull { it.code == c }?.let { return it.code }
                list.firstOrNull { Importer.norm(it.libelle) == Importer.norm(v) }?.let { return it.code }
                warn("« $name » : valeur « $v » inconnue pour « ${fieldLabels[k]} » (champ laissé vide).")
                return null
            }
            fun num(k: String) = raw(k)?.replace(',', '.')?.toDoubleOrNull()
            val g: Geom = when (g0) {
                is Geom.Multi -> when (g0.kind) {
                    4 -> g0.parts.first()
                    5 -> Geom.Line(LineMerge.merge(g0.lines()).xy)
                    else -> g0
                }
                else -> g0
            }
            val d = HashMap<String, Any?>()
            val uuid = UUID.randomUUID().toString()
            d["uuid"] = uuid
            var categorie = code("categorie")
            val type = code("type")
            val parent = type?.let { typeParent[it] }
            if (type != null && parent != null) {
                if (categorie == null) categorie = parent
                else if (categorie != parent) warn("« $name » : le type ne correspond pas à la catégorie indiquée (vérifier).")
            }
            d["categorie"] = categorie; d["type"] = type
            d["cote"] = code("cote"); d["position"] = code("position"); d["source"] = code("source")
            d["statut"] = code("statut") ?: "OUVERT"
            d["lieu_dit"] = raw("lieu_dit")
            d["a_verifier"] = raw("a_verifier")
            d["date_debut"] = raw("date_debut") ?: raw("date")?.take(10)
            d["date_fin"] = raw("date_fin")
            val more = extras.mapNotNull { c -> a[c]?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "NULL" }?.let { "$c : $it" } }
            d["description"] = (listOfNotNull(raw("description")) + more).joinToString("\n").ifEmpty { null }
            // rattachement : code du tronçon, sinon le plus proche, sinon non rattaché (mais importé)
            val wanted = raw("troncon")
            val t = rep.byCode(wanted)
            if (wanted != null && t == null) warn("« $name » : tronçon « $wanted » introuvable, rattachement au plus proche.")
            val (cols, r) = rep.columns(g, maxDist, t)
            if (r != null) { linked++; d.putAll(cols) } else {
                unlinked++
                d["pr_debut"] = num("pr_debut"); d["pr_fin"] = num("pr_debut")
            }
            desRows += d to g
            // première observation
            val o = HashMap<String, Any?>()
            o["desordre_id"] = uuid
            o["date"] = raw("date") ?: d["date_debut"] ?: today
            o["urgence"] = code("urgence"); o["origine"] = code("origine"); o["suite"] = code("suite"); o["evolution"] = code("evolution")
            o["observateur"] = raw("observateur")
            o["longueur"] = num("longueur"); o["largeur"] = num("largeur"); o["profondeur"] = num("profondeur")
            raw("visite")?.let { nom ->
                o["visite_id"] = visites.getOrPut(Importer.norm(nom)) { db.insert("visite", mapOf("nom" to nom, "debut" to o["date"])) }
            }
            obsRows += o to null
        }
        if (unlinked > 0) warn("$unlinked désordre(s) sans tronçon à moins de ${maxDist.toInt()} m : importés sans rattachement.")
        val n = if (desRows.isEmpty()) 0 else db.tx {
            db.insertMany("desordre", desRows.asSequence(), "import ${source.name}").also {
                db.insertMany("observation", obsRows.asSequence(), "import ${source.name}")
            }
        }
        val ext = desRows.mapNotNull { it.second?.bbox }.takeIf { it.isNotEmpty() }?.let { b ->
            doubleArrayOf(b.minOf { it.minX }, b.minOf { it.minY }, b.maxOf { it.maxX }, b.maxOf { it.maxY })
        }
        return ImportResult(n, linked, warnings.distinct().take(30), warningCount, ext)
    }
}
