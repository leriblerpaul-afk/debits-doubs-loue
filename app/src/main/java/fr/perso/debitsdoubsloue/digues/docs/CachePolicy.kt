package fr.perso.debitsdoubsloue.digues.docs

/**
 * Cache local des documents : au-delà de la limite, on libère de la place en commençant par les fichiers
 * les moins récemment ouverts. Jamais un fichier épinglé, ni un fichier sans copie dans le Drive partagé
 * (ce serait le seul exemplaire).
 */
object CachePolicy {
    data class Entry(val key: String, val bytes: Long, val lastUsed: Long, val pinned: Boolean, val hasRemoteCopy: Boolean)

    /** Fichiers à retirer pour revenir sous [limit] octets (liste vide si rien à faire ou rien de retirable). */
    fun toEvict(entries: List<Entry>, limit: Long): List<Entry> {
        var total = entries.sumOf { it.bytes }
        if (total <= limit) return emptyList()
        val out = ArrayList<Entry>()
        for (e in entries.filter { !it.pinned && it.hasRemoteCopy }.sortedBy { it.lastUsed }) {
            if (total <= limit) break
            out += e; total -= e.bytes
        }
        return out
    }
}
