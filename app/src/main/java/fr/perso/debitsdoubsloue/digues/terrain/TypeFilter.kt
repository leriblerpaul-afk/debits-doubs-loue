package fr.perso.debitsdoubsloue.digues.terrain

import fr.perso.debitsdoubsloue.digues.data.RefItem
import java.text.Normalizer

/**
 * Types de désordres proposés : filtrés par la catégorie (lien SIRS `categorieId` → colonne parent),
 * puis par mot (sans accents ni majuscules), triés : récents d'abord, puis les plus fréquents, puis l'ordre SIRS.
 */
object TypeFilter {
    fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    fun filter(types: List<RefItem>, categorie: String?, query: String, recent: List<String> = emptyList(), frequent: Map<String, Int> = emptyMap()): List<RefItem> {
        val words = norm(query).split(' ', '\'').filter { it.length >= 2 }
        return types.filter { t -> (categorie == null || t.parent == categorie) && words.all { w -> norm(t.libelle).contains(w) } }
            .sortedWith(compareBy<RefItem>({ recent.indexOf(it.code).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { -(frequent[it.code] ?: 0) }, { it.ordre }))
    }
}
