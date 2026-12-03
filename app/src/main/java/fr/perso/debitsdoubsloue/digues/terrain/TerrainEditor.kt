package fr.perso.debitsdoubsloue.digues.terrain

import fr.perso.debitsdoubsloue.digues.data.Feature
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.hypot

/** Rôle de l'agent. Pour l'instant tout le monde peut supprimer ; plus tard, seulement le référent. */
enum class Role { AGENT, REFERENT }

/** Photo à enregistrer (le fichier est déjà écrit dans le dossier de la base). */
data class PhotoInput(
    val chemin: String,
    val x: Double? = null,
    val y: Double? = null,
    val date: String = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(),
    val precision: Double? = null,
    val azimut: Double? = null,
    val orientation: String? = null,
    val cote: String? = null,
    val legende: String? = null,
)

/** Objets créés en une saisie (pour « Annuler » pendant 5 s). */
data class Saved(val desordreUuid: String, val observationUuid: String, val photoUuids: List<String>)

data class ToComplete(val uuid: String, val label: String, val missing: List<String>, val x: Double, val y: Double)

/**
 * Saisie et modification des objets de terrain, selon les règles SIRS :
 * un désordre durable + des observations datées (jamais réécrites), photos rattachées à une observation,
 * repérage linéaire recalculé à chaque création ou déplacement, rien n'est effacé.
 */
class TerrainEditor(val db: TerrainDb) {
    @Volatile private var rep: Reperage? = null
    /** Distance maximale d'aimantation sur un tronçon (m) ; 0 = aimantation désactivée. */
    @Volatile var snapDistance = 30.0
    /** Suppression réservée au référent (paramètre prévu, désactivé pour l'instant). */
    @Volatile var deleteNeedsReferent = false
    @Volatile var role = Role.AGENT

    fun reperage(): Reperage = rep ?: loadReperage().also { rep = it }
    /** À appeler après un import ou une modification de tronçons / bornes. */
    fun invalidate() { rep = null }

    private fun loadReperage(): Reperage {
        val bornes = db.query("borne", listOf("libelle", "pr", "troncon_id"))
            .filter { it.attrs["troncon_id"] != null && it.attrs["pr"] != null }
            .groupBy { it.attrs["troncon_id"].toString() }
        val tr = db.query("troncon", listOf("libelle", "code_externe", "rive")).mapNotNull { f ->
            val line = f.geom as? Geom.Line ?: return@mapNotNull null
            TronconRef(
                f.uuid, f.str("libelle") ?: "Tronçon", f.str("code_externe"), line.xy, f.str("rive"),
                (bornes[f.uuid] ?: emptyList()).map { Triple(it.uuid, it.str("libelle") ?: "borne", (it.attrs["pr"] as Number).toDouble()) }.sortedBy { it.third },
            )
        }
        return Reperage(tr)
    }

    /** Repérage d'un point (aimantation), ou null si aucun tronçon assez proche. */
    fun repere(x: Double, y: Double, maxDist: Double = snapDistance): Repere? = if (maxDist <= 0) null else reperage().snap(x, y, maxDist)

    private fun today() = LocalDate.now().toString()
    private fun nowMinute() = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString()

    // ------------------------------------------------------------------ désordres

    /**
     * Crée un désordre, sa première observation et ses photos, en une transaction.
     * [snap] : repérage automatique (tronçon, PR, borne) à partir de la géométrie.
     */
    fun createDesordre(values: Map<String, Any?>, observation: Map<String, Any?>, geom: Geom, photos: List<PhotoInput> = emptyList(), snap: Boolean = true): Saved = db.tx {
        val cols = if (snap && snapDistance > 0) reperage().columns(geom, snapDistance).first else emptyMap()
        val v = HashMap<String, Any?>(cols)
        v["source"] = "4" // « Vu sur le terrain par l'observateur »
        v["statut"] = "OUVERT"
        v["date_debut"] = today()
        values.forEach { (k, x) -> if (x != null || k !in v) v[k] = x }
        val d = db.insert("desordre", v, geom)
        val o = newObservation(d, observation)
        val ph = photos.map { addPhoto(it, o, "desordre", d) }
        Saved(d, o, ph)
    }

    private fun newObservation(desordre: String, values: Map<String, Any?>): String {
        val v = HashMap<String, Any?>()
        v["desordre_id"] = desordre
        v["date"] = nowMinute()
        v["observateur"] = db.user.ifBlank { null }
        values.forEach { (k, x) -> if (x != null) v[k] = x }
        return db.insert("observation", v)
    }

    /** Nouvelle observation d'un désordre existant (on ne réécrit jamais les anciennes). */
    fun addObservation(desordre: String, values: Map<String, Any?>, photos: List<PhotoInput> = emptyList()): String = db.tx {
        val o = newObservation(desordre, values)
        photos.forEach { addPhoto(it, o, "desordre", desordre) }
        db.update("desordre", desordre, emptyMap(), operation = "nouvelle observation")
        o
    }

    /** Photo rattachée à une observation (désordre) ou directement à un objet (singularité). */
    fun addPhoto(p: PhotoInput, observation: String?, objetTable: String, objetId: String): String {
        val g = if (p.x != null && p.y != null) Geom.Point(p.x, p.y) else db.query(objetTable, emptyList(), "uuid=?", arrayOf(objetId)).firstOrNull()?.geom?.let { g ->
            (g as? Geom.Point) ?: g.bbox.let { Geom.Point((it.minX + it.maxX) / 2, (it.minY + it.maxY) / 2) }
        }
        return db.insert(
            "photo",
            mapOf(
                "observation_id" to observation, "objet_table" to objetTable, "objet_id" to objetId, "chemin" to p.chemin, "date" to p.date,
                "precision_gps" to p.precision, "azimut" to p.azimut, "orientation" to p.orientation, "cote" to p.cote, "legende" to p.legende,
                "auteur" to db.user.ifBlank { null },
            ),
            g,
        )
    }

    fun updatePhoto(uuid: String, values: Map<String, Any?>) = db.update("photo", uuid, values)

    /** Modifie des attributs (les mêmes champs SIRS que la saisie). */
    fun updateAttributes(table: String, uuid: String, values: Map<String, Any?>) = db.update(table, uuid, values)

    /** Déplace un objet : géométrie, tronçon, PR et borne recalculés ; la position d'origine reste dans le journal. */
    fun move(table: String, uuid: String, geom: Geom, snap: Boolean = true) {
        if (table == "borne" && geom is Geom.Point) return moveBorne(uuid, geom)
        val cols = if (snap && snapDistance > 0 && table != "borne") reperage().columns(geom, snapDistance).first.ifEmpty { Reperage.emptyCols } else emptyMap()
        db.update(table, uuid, cols, geom, operation = "déplacement")
    }

    /** Statut : Ouvert → Surveillé → Traité → Clos. Clore exige une date de fin. */
    fun setStatus(uuid: String, statut: String, dateFin: String? = null) {
        if (statut == "CLOS") require(!dateFin.isNullOrBlank()) { "Date de fin obligatoire pour clore un désordre." }
        db.update("desordre", uuid, mapOf("statut" to statut, "date_fin" to if (statut == "CLOS") dateFin else null), operation = "statut")
    }

    fun canDelete(r: Role = role) = !deleteNeedsReferent || r == Role.REFERENT

    /** Suppression logique (l'objet reste dans la base, marqué supprimé, et c'est tracé). */
    fun delete(table: String, uuid: String, r: Role = role) {
        check(canDelete(r)) { "Suppression réservée au référent." }
        val troncon = if (table == "borne") db.query("borne", listOf("troncon_id"), "uuid=?", arrayOf(uuid)).firstOrNull()?.str("troncon_id") else null
        db.softDelete(table, uuid)
        if (troncon != null) { invalidate(); recomputeTroncon(troncon) }
    }

    /** « Annuler » juste après une saisie : tout ce qui vient d'être créé est retiré (suppression logique). */
    fun undo(s: Saved) = db.tx {
        s.photoUuids.forEach { db.softDelete("photo", it, "annulation saisie") }
        db.softDelete("observation", s.observationUuid, "annulation saisie")
        db.softDelete("desordre", s.desordreUuid, "annulation saisie")
    }

    // ------------------------------------------------------------------ singularités

    /** Crée une singularité (réseau, ouvrage…) ; photos rattachées directement à l'objet. */
    fun createSingularite(values: Map<String, Any?>, geom: Geom, photos: List<PhotoInput> = emptyList(), snap: Boolean = true): String = db.tx {
        val cols = if (snap && snapDistance > 0) reperage().columns(geom, snapDistance).first else emptyMap()
        val v = HashMap<String, Any?>(cols)
        v["date_debut"] = today()
        values.forEach { (k, x) -> if (x != null || k !in v) v[k] = x }
        val u = db.insert("singularite", v, geom)
        photos.forEach { addPhoto(it, null, "singularite", u) }
        u
    }

    /** Liste SIRS des types d'une classe de singularité (les échelles limnimétriques sont des « ouvrages particuliers »). */
    fun typeList(classe: String?): String? = when (classe) {
        null -> null
        "EchelleLimnimetrique" -> "RefOuvrageParticulier"
        else -> fr.perso.debitsdoubsloue.digues.data.Schema.singulariteTypes[classe]
    }

    /**
     * Libellé proposé : type (ou classe) + digue + numéro suivant, par ex. « Clapet Petit-Noir n°3 ».
     * La digue est celle du tronçon le plus proche ; à défaut, le nom du tronçon.
     */
    fun nextLibelle(classe: String?, type: String?, geom: Geom?): String {
        val base = typeList(classe)?.let { l -> type?.let { t -> db.refs(l, false).firstOrNull { it.code == t }?.libelle } }
            ?: classe?.let { c -> db.refs("LocalClasseSingularite", false).firstOrNull { it.code == c }?.libelle } ?: "Singularité"
        val short = base.substringBefore(" (").substringBefore(",").trim()
        val c = geom?.bbox
        val r = c?.let { repere((it.minX + it.maxX) / 2, (it.minY + it.maxY) / 2, maxOf(snapDistance, 50.0)) }
        val digueId = r?.let { db.query("troncon", listOf("digue_id"), "uuid=?", arrayOf(it.tronconUuid)).firstOrNull()?.str("digue_id") }
        val digue = digueId?.let { db.query("digue", listOf("libelle"), "uuid=?", arrayOf(it)).firstOrNull()?.str("libelle") }
            ?.replace(Regex("^(digue|levée|levee)\\s+(du |de la |de l'|des |de |d')?", RegexOption.IGNORE_CASE), "")?.trim()?.ifEmpty { null }
        val place = digue ?: r?.tronconLibelle
        // numéro suivant parmi les singularités de même type (ou classe) sur la même digue / le même tronçon
        val troncons = digueId?.let { d -> db.query("troncon", emptyList(), "supprime=0 AND digue_id=?", arrayOf(d)).map { it.uuid } } ?: listOfNotNull(r?.tronconUuid)
        val same = if (troncons.isEmpty()) 0 else db.db.rawQuery(
            "SELECT COUNT(*) FROM singularite WHERE supprime=0 AND ${if (type != null) "type=?" else "classe=?"} AND troncon_id IN (${troncons.joinToString(",") { "?" }})",
            (listOf(type ?: classe ?: "") + troncons).toTypedArray(),
        ).use { it.moveToFirst(); it.getInt(0) }
        return listOfNotNull(short, place).joinToString(" ") + " n°${same + 1}"
    }

    // ------------------------------------------------------------------ bornes

    /**
     * Crée une borne : rattachée au tronçon le plus proche, PR calculé (ou imposé) ;
     * puis les bornes de référence des objets du tronçon sont recalculées.
     */
    fun createBorne(libelle: String?, geom: Geom.Point, pr: Double? = null, fictive: Boolean = false): String = db.tx {
        val r = repere(geom.x, geom.y, maxOf(snapDistance, 50.0))
        val u = db.insert("borne", mapOf("libelle" to libelle, "troncon_id" to r?.tronconUuid, "pr" to (pr ?: r?.pr), "fictive" to fictive), geom)
        invalidate()
        r?.let { recomputeTroncon(it.tronconUuid) }
        u
    }

    /** Déplace une borne (PR recalculé, sauf PR imposé) et recalcule les repères des tronçons concernés. */
    fun moveBorne(uuid: String, geom: Geom.Point, pr: Double? = null) = db.tx {
        val old = db.query("borne", listOf("troncon_id"), "uuid=?", arrayOf(uuid)).firstOrNull()?.str("troncon_id")
        val r = repere(geom.x, geom.y, maxOf(snapDistance, 50.0))
        db.update("borne", uuid, mapOf("troncon_id" to r?.tronconUuid, "pr" to (pr ?: r?.pr)), geom, operation = "déplacement")
        invalidate()
        setOfNotNull(old, r?.tronconUuid).forEach { recomputeTroncon(it) }
    }

    /** Numéro de borne suivant sur le tronçon le plus proche (« B12 » si la dernière est B11). */
    fun nextBorneLibelle(x: Double, y: Double): String {
        val r = repere(x, y, maxOf(snapDistance, 50.0)) ?: return "B1"
        val t = reperage().byUuid(r.tronconUuid) ?: return "B1"
        val n = t.bornes.mapNotNull { Regex("(\\d+)\\s*$").find(it.second)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
        return "B${n + 1}"
    }

    /**
     * Bornes de référence des désordres et singularités d'un tronçon, recalculées à partir de leurs PR
     * (après création, déplacement ou suppression d'une borne). Renvoie le nombre d'objets modifiés.
     */
    fun recomputeTroncon(tronconUuid: String): Int {
        val t = reperage().byUuid(tronconUuid) ?: return 0
        var n = 0
        for (table in listOf("desordre", "singularite")) {
            val cols = listOf("pr_debut", "pr_fin", "borne_ref_id", "distance_borne", "sens", "borne_fin_id", "distance_borne_fin", "sens_fin")
            db.query(table, cols, "supprime=0 AND troncon_id=?", arrayOf(tronconUuid)).forEach { f ->
                val prD = (f.attrs["pr_debut"] as? Number)?.toDouble() ?: return@forEach
                val prF = (f.attrs["pr_fin"] as? Number)?.toDouble() ?: prD
                val v = reperage().borneCols(t, prD) + reperage().borneCols(t, prF, fin = true)
                val changed = v.any { (k, x) -> val o = f.attrs[k]; if (o is Number && x is Number) kotlin.math.abs(o.toDouble() - x.toDouble()) > 1e-6 else o?.toString() != x?.toString() }
                if (changed) { db.update(table, f.uuid, v, operation = "recalcul repère"); n++ }
            }
        }
        return n
    }

    /** Repérage (tronçon, PR, bornes) de tous les désordres et singularités rattachés, recalculé (après ré-import des tronçons). */
    fun refreshAllReperage(): Int {
        invalidate()
        var n = 0
        for (table in listOf("desordre", "singularite")) {
            db.query(table, listOf("troncon_id"), "supprime=0 AND troncon_id IS NOT NULL").forEach { f ->
                val g = f.geom ?: return@forEach
                val t = reperage().byUuid(f.str("troncon_id")) ?: return@forEach
                val cols = reperage().columns(g, Double.MAX_VALUE, t).first
                if (db.update(table, f.uuid, cols, operation = "recalcul repère", skipIfUnchanged = true)) n++
            }
        }
        return n
    }

    // ------------------------------------------------------------------ lectures

    fun desordre(uuid: String): Feature? =
        db.query("desordre", fr.perso.debitsdoubsloue.digues.data.Schema.desordre.cols.map { it.name } + listOf("date_debut", "date_fin"), "uuid=?", arrayOf(uuid)).firstOrNull()

    fun observations(desordre: String): List<Feature> = db.query(
        "observation", fr.perso.debitsdoubsloue.digues.data.Schema.observation.cols.map { it.name },
        "supprime=0 AND desordre_id=?", arrayOf(desordre), orderBy = "date DESC, fid DESC",
    )

    fun photos(where: String, args: Array<String>): List<Feature> =
        db.query("photo", listOf("observation_id", "objet_id", "chemin", "date", "legende", "cote", "orientation", "azimut"), "supprime=0 AND $where", args, orderBy = "date")

    fun photosOfObservations(obs: List<String>): Map<String, List<Feature>> =
        if (obs.isEmpty()) emptyMap() else photos("observation_id IN (${obs.joinToString(",") { "?" }})", obs.toTypedArray()).groupBy { it.str("observation_id")!! }

    /** Dernière photo d'un désordre (pour comparer avant / après). */
    fun lastPhoto(desordre: String): Feature? = photos("objet_id=?", arrayOf(desordre)).lastOrNull()

    /** Désordres ouverts du même type à moins de [radius] m : probable doublon. */
    fun duplicates(type: String?, x: Double, y: Double, radius: Double = 15.0): List<Feature> {
        type ?: return emptyList()
        return db.query("desordre", listOf("type", "statut", "description"), "supprime=0 AND type=? AND (statut IS NULL OR statut<>'CLOS')", arrayOf(type))
            .mapNotNull { f -> f.geom?.let { g -> f to distance(g, x, y) } }
            .filter { it.second <= radius }.sortedBy { it.second }.map { it.first }
    }

    private fun distance(g: Geom, x: Double, y: Double): Double = when (g) {
        is Geom.Point -> hypot(g.x - x, g.y - y)
        is Geom.Line -> fr.perso.debitsdoubsloue.digues.geo.LinearRef.project(g.xy, x, y).distance
        else -> g.bbox.let { b -> hypot((b.minX + b.maxX) / 2 - x, (b.minY + b.maxY) / 2 - y) }
    }

    /** Nombre de désordres par type (types les plus fréquents en tête du formulaire). */
    fun typeFrequencies(): Map<String, Int> = db.db.rawQuery(
        "SELECT type, COUNT(*) FROM desordre WHERE supprime=0 AND type IS NOT NULL GROUP BY type", null,
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) } }

    /** Champs manquants d'un désordre (badge « À compléter »). */
    fun missing(d: Map<String, Any?>, lastObs: Map<String, Any?>?): List<String> = buildList {
        fun blank(v: Any?) = v == null || v.toString().isBlank()
        if (blank(d["categorie"])) add("catégorie")
        if (blank(d["type"])) add("type")
        if (blank(d["position"])) add("position")
        if (blank(d["cote"])) add("côté")
        if (lastObs == null || blank(lastObs["urgence"])) add("urgence")
        if (lastObs == null || blank(lastObs["origine"])) add("origine")
    }

    /** Liste « À compléter » (pour finir au bureau), désordres non clos. */
    fun toComplete(): List<ToComplete> {
        val obs = HashMap<String, Map<String, Any?>>()
        db.db.rawQuery("SELECT desordre_id, urgence, origine FROM observation WHERE supprime=0 ORDER BY date, fid", null).use { c ->
            while (c.moveToNext()) obs[c.getString(0) ?: continue] = mapOf("urgence" to c.getString(1), "origine" to c.getString(2))
        }
        val types = db.refs("RefTypeDesordre", false).associate { it.code to it.libelle }
        return db.query("desordre", listOf("categorie", "type", "position", "cote", "lieu_dit", "statut"), "supprime=0 AND (statut IS NULL OR statut<>'CLOS')")
            .mapNotNull { f ->
                val m = missing(f.attrs, obs[f.uuid])
                if (m.isEmpty()) return@mapNotNull null
                val c = f.geom?.bbox ?: return@mapNotNull null
                ToComplete(f.uuid, types[f.str("type")] ?: f.str("lieu_dit") ?: "Désordre sans type", m, (c.minX + c.maxX) / 2, (c.minY + c.maxY) / 2)
            }
    }
}
