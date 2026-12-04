package fr.perso.debitsdoubsloue.digues.docs

import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/** Document tel qu'affiché dans une liste. */
data class DocInfo(
    val uuid: String,
    val titre: String,
    val type: String?,
    val date: String?,
    val taille: Long?,
    val mime: String?,
    val chemin: String?,
    val motsCles: String?,
    val auteur: String?,
    val driveId: String?,
    /** Fichier présent sur ce téléphone (consultable hors ligne). */
    val local: Boolean,
    /** Document rattaché à un objet parent (affiché en grisé) : nom de ce parent, sinon null. */
    val inheritedFrom: String? = null,
) {
    val isPdf get() = mime == "application/pdf" || chemin?.endsWith(".pdf", true) == true
    val isImage get() = mime?.startsWith("image/") == true
}

/** Objet auquel un document est rattaché. */
data class DocLink(val table: String, val uuid: String)

/**
 * Documents par ouvrage. La base ne contient que les métadonnées (table `document`) et les rattachements
 * (`document_lien`) ; les fichiers sont rangés à part, dans `documents/` à côté de la base.
 */
class Documents(private val db: TerrainDb) {
    val dir = File(db.file.parentFile, "documents")
    fun file(chemin: String) = File(db.file.parentFile, chemin)

    data class Stored(val chemin: String, val taille: Long, val empreinte: String)

    /** Copie un fichier dans le dossier des documents (empreinte SHA-256 calculée au passage). */
    fun store(input: InputStream, extension: String): Stored {
        dir.mkdirs()
        val name = UUID.randomUUID().toString() + if (extension.isNotBlank()) ".$extension" else ""
        val out = File(dir, name)
        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L
        input.use { inp ->
            out.outputStream().buffered().use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) { val r = inp.read(buf); if (r < 0) break; md.update(buf, 0, r); o.write(buf, 0, r); n += r }
            }
        }
        return Stored("documents/$name", n, md.digest().joinToString("") { "%02x".format(it) })
    }

    /** Crée la fiche document et ses rattachements (plusieurs objets possibles). */
    fun add(meta: Map<String, Any?>, links: List<DocLink>): String = db.tx {
        val u = db.insert("document", meta)
        links.distinct().forEach { l -> db.insert("document_lien", mapOf("document_id" to u, "objet_table" to l.table, "objet_id" to l.uuid)) }
        u
    }

    fun update(uuid: String, meta: Map<String, Any?>) = db.update("document", uuid, meta)

    /** Remplace les rattachements (les liens retirés sont supprimés logiquement). */
    fun setLinks(uuid: String, links: List<DocLink>) = db.tx {
        val cur = db.query("document_lien", listOf("objet_table", "objet_id"), "supprime=0 AND document_id=?", arrayOf(uuid))
        val want = links.distinct().toSet()
        cur.forEach { c -> if (DocLink(c.str("objet_table")!!, c.str("objet_id")!!) !in want) db.softDelete("document_lien", c.uuid) }
        val have = cur.map { DocLink(it.str("objet_table")!!, it.str("objet_id")!!) }.toSet()
        (want - have).forEach { l -> db.insert("document_lien", mapOf("document_id" to uuid, "objet_table" to l.table, "objet_id" to l.uuid)) }
    }

    fun links(uuid: String): List<DocLink> =
        db.query("document_lien", listOf("objet_table", "objet_id"), "supprime=0 AND document_id=?", arrayOf(uuid)).map { DocLink(it.str("objet_table")!!, it.str("objet_id")!!) }

    fun delete(uuid: String) = db.tx {
        db.query("document_lien", emptyList(), "supprime=0 AND document_id=?", arrayOf(uuid)).forEach { db.softDelete("document_lien", it.uuid) }
        db.softDelete("document", uuid)
    }

    private val cols = listOf("titre", "type", "date", "taille", "mime", "chemin", "mots_cles", "auteur", "drive_id")

    private fun info(f: fr.perso.debitsdoubsloue.digues.data.Feature, inherited: String? = null) = DocInfo(
        f.uuid, f.str("titre") ?: f.str("nom_fichier") ?: "Document", f.str("type"), f.str("date"), (f.attrs["taille"] as? Number)?.toLong(),
        f.str("mime"), f.str("chemin"), f.str("mots_cles"), f.str("auteur"), f.str("drive_id"),
        f.str("chemin")?.let { file(it).exists() } == true, inherited,
    )

    fun get(uuid: String): DocInfo? = db.query("document", cols, "uuid=?", arrayOf(uuid)).firstOrNull()?.let { info(it) }

    private fun direct(table: String, uuid: String): List<fr.perso.debitsdoubsloue.digues.data.Feature> {
        val ids = db.query("document_lien", listOf("document_id"), "supprime=0 AND objet_table=? AND objet_id=?", arrayOf(table, uuid)).mapNotNull { it.str("document_id") }
        if (ids.isEmpty()) return emptyList()
        return db.query("document", cols, "supprime=0 AND uuid IN (${ids.joinToString(",") { "?" }})", ids.toTypedArray())
    }

    /** Parents d'un objet (tronçon → digue → système), avec leur libellé, du plus proche au plus lointain. */
    fun ancestors(table: String, uuid: String): List<Triple<String, String, String>> {
        val out = ArrayList<Triple<String, String, String>>()
        var t = table; var u: String? = uuid
        repeat(4) {
            val (parentCol, parentTable) = when (t) {
                "desordre", "singularite", "borne" -> "troncon_id" to "troncon"
                "troncon" -> "digue_id" to "digue"
                "digue" -> "systeme_id" to "systeme_endiguement"
                else -> return out
            }
            val p = db.query(t, listOf(parentCol), "uuid=?", arrayOf(u!!)).firstOrNull()?.str(parentCol) ?: return out
            val label = db.query(parentTable, listOf("libelle"), "uuid=?", arrayOf(p)).firstOrNull()?.str("libelle") ?: parentTable
            out += Triple(parentTable, p, label)
            t = parentTable; u = p
        }
        return out
    }

    /**
     * Documents d'un objet, triés par date (récents d'abord) : les siens, puis ceux de ses parents
     * (« hérités », affichés en grisé), sans doublon.
     */
    fun forObject(table: String, uuid: String): List<DocInfo> {
        val own = direct(table, uuid).map { info(it) }
        val seen = own.map { it.uuid }.toMutableSet()
        val inherited = ancestors(table, uuid).flatMap { (t, u, label) ->
            direct(t, u).filter { seen.add(it.uuid) }.map { info(it, label) }
        }
        return own.sortedByDescending { it.date ?: "" } + inherited.sortedByDescending { it.date ?: "" }
    }

    fun countFor(table: String, uuid: String) = forObject(table, uuid).size

    /** Recherche globale : titre, mots-clés, type (code ou libellé), date ; [type] filtre éventuel. */
    fun search(query: String, type: String? = null, limit: Int = 300): List<DocInfo> {
        val q = "%${query.trim().replace("%", "")}%"
        val typeCodes = if (query.isBlank()) emptyList() else db.refs("LocalTypeDocument", false)
            .filter { TypeMatch.matches(it.libelle, query) || it.code.equals(query.trim(), true) }.map { it.code }
        val where = buildString {
            append("supprime=0")
            if (query.isNotBlank()) {
                append(" AND (titre LIKE ? OR mots_cles LIKE ? OR date LIKE ? OR nom_fichier LIKE ?")
                if (typeCodes.isNotEmpty()) append(" OR type IN (${typeCodes.joinToString(",") { "?" }})")
                append(")")
            }
            if (type != null) append(" AND type=?")
        }
        val args = buildList {
            if (query.isNotBlank()) { repeat(4) { add(q) }; addAll(typeCodes) }
            if (type != null) add(type)
        }
        return db.query("document", cols, where, args.toTypedArray(), orderBy = "date DESC, fid DESC", limit = limit).map { info(it) }
    }

    /** Objets auxquels on peut rattacher un document, cherchés par nom. */
    fun findObjects(query: String, limit: Int = 30): List<Triple<DocLink, String, String>> {
        val q = "%${query.trim().replace("%", "")}%"
        val out = ArrayList<Triple<DocLink, String, String>>()
        listOf("systeme_endiguement" to "Système", "digue" to "Digue", "troncon" to "Tronçon", "singularite" to "Singularité").forEach { (t, l) ->
            db.query(t, listOf("libelle"), "supprime=0 AND libelle LIKE ?", arrayOf(q), limit = limit).forEach { f -> out += Triple(DocLink(t, f.uuid), f.str("libelle") ?: l, l) }
        }
        db.query("desordre", listOf("lieu_dit", "description"), "supprime=0 AND (lieu_dit LIKE ? OR description LIKE ?)", arrayOf(q, q), limit = limit).forEach { f ->
            out += Triple(DocLink("desordre", f.uuid), f.str("lieu_dit") ?: f.str("description")?.take(40) ?: "Désordre", "Désordre")
        }
        return out.take(limit)
    }

    /** Libellé d'un objet rattaché. */
    fun label(l: DocLink): String {
        val col = if (l.table == "desordre") "description" else "libelle"
        val name = db.query(l.table, listOf(col), "uuid=?", arrayOf(l.uuid)).firstOrNull()?.str(col)?.take(50)
        val kind = when (l.table) { "systeme_endiguement" -> "Système"; "digue" -> "Digue"; "troncon" -> "Tronçon"; "desordre" -> "Désordre"; "singularite" -> "Singularité"; "borne" -> "Borne"; else -> l.table }
        return "$kind · ${name ?: "sans nom"}"
    }

    /** Fichiers de documents présents localement (pour le cache). */
    fun cacheEntries(pinned: Set<String>): List<CachePolicy.Entry> {
        val byPath = db.query("document", listOf("chemin", "drive_id"), "chemin IS NOT NULL").associate { it.str("chemin")!! to (it.uuid to (it.str("drive_id") != null)) }
        return dir.listFiles()?.filter { it.isFile }?.map { f ->
            val meta = byPath["documents/${f.name}"]
            CachePolicy.Entry("documents/${f.name}", f.length(), f.lastModified(), meta?.first in pinned, meta?.second == true)
        } ?: emptyList()
    }

    /** Applique la limite du cache ; renvoie le nombre d'octets libérés. */
    fun trimCache(limit: Long, pinned: Set<String>): Long =
        CachePolicy.toEvict(cacheEntries(pinned), limit).sumOf { e -> val f = file(e.key); val n = f.length(); if (f.delete()) n else 0L }

    /** Marque un fichier comme ouvert à l'instant (pour l'ordre du cache). */
    fun touch(chemin: String) { file(chemin).setLastModified(System.currentTimeMillis()) }
}

/** Correspondance souple d'un mot cherché avec un libellé (sans accents ni majuscules). */
object TypeMatch {
    private fun n(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
    fun matches(label: String, query: String) = query.isNotBlank() && n(label).contains(n(query.trim()))
}
