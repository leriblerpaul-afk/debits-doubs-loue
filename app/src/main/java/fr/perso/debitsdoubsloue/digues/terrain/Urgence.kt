package fr.perso.debitsdoubsloue.digues.terrain

import fr.perso.debitsdoubsloue.digues.data.RefItem

/**
 * Échelle d'urgence du Syndicat (0 à 3) ↔ codes SIRS `RefUrgence`.
 * Le niveau affiché est l'abrégé SIRS : code 1 → « 0 », 2 → « 1 », 3 → « 2 », 4 → « 3 ». On enregistre le code SIRS.
 */
object UrgenceScale {
    /** Repli si la liste n'est pas disponible (valeurs du référentiel SIRS). */
    private val default = mapOf(0 to "1", 1 to "2", 2 to "3", 3 to "4")

    fun codeFor(level: Int, refs: List<RefItem> = emptyList()): String? =
        refs.firstOrNull { it.abrege == level.toString() }?.code ?: default[level]

    fun levelOf(code: String?, refs: List<RefItem> = emptyList()): Int? {
        code ?: return null
        refs.firstOrNull { it.code == code }?.abrege?.toIntOrNull()?.let { return it }
        return default.entries.firstOrNull { it.value == code }?.key
    }

    /** Niveau lu dans un ancien relevé : « 2 », « 0/1 », « 1/2 »… (on retient le plus haut, par prudence). */
    fun parseLegacy(text: String?): Int? =
        text?.split('/', '-', ' ')?.mapNotNull { it.trim().toIntOrNull() }?.filter { it in 0..3 }?.maxOrNull()
}
