package fr.perso.debitsdoubsloue.data.model

/** Définition d'une station suivie. */
data class StationDef(
    /** Code station Hub'Eau (H et Q temps réel). */
    val codeStation: String,
    /** Code site Hub'Eau (données élaborées obs_elab). */
    val codeSite: String,
    /** Libellé complet. */
    val label: String,
    /** Nom court affiché sur les cartes. */
    val shortName: String,
    /** Groupe (cours d'eau). */
    val group: String,
    /** Faux pour une station de hauteur seule (pas de débit mesuré). */
    val hasDischarge: Boolean = true,
)

data class RiverGroup(val name: String, val subtitle: String?)

/** Suggestions de nom court et de groupe pour une station du référentiel. */
object StationNaming {
    /** « La Loue [rivière] à Parcey » → « Parcey ». */
    fun shortName(label: String): String {
        val noBrackets = label.replace(Regex("\\s*\\[[^\\]]*\\]"), "").trim()
        val i = noBrackets.lastIndexOf(" à ")
        return (if (i >= 0) noBrackets.substring(i + 3) else noBrackets).trim().ifEmpty { label }
    }

    /** « La Loue » → « Loue », « L'Arne » → « Arne ». */
    fun group(coursEau: String?, label: String): String {
        val base = coursEau?.takeIf { it.isNotBlank() }
            ?: label.substringBefore(" à ").replace(Regex("\\s*\\[[^\\]]*\\]"), "")
        return base.trim()
            .replace(Regex("^(La |Le |Les |L')", RegexOption.IGNORE_CASE), "")
            .replaceFirstChar { it.uppercase() }
            .ifEmpty { "Autres" }
    }
}

object DefaultStations {
    fun subtitleOf(group: String): String? = groups.firstOrNull { it.name == group }?.subtitle

    val groups = listOf(
        RiverGroup("Doubs", null),
        RiverGroup("Arne", "affluent du Doubs"),
        RiverGroup("Clauge", "affluent du Doubs"),
        RiverGroup("Loue", null),
        RiverGroup("Cuisance", "affluent de la Loue"),
    )

    /** Rangées par cours d'eau puis d'amont en aval. */
    val stations = listOf(
        StationDef("U251201001", "U2512010", "Le Doubs à Besançon – Moulin Saint-Paul", "Besançon", "Doubs"),
        StationDef("U254201001", "U2542010", "Le Doubs à Rochefort-sur-Nenon", "Rochefort-sur-Nenon", "Doubs"),
        StationDef("U272201001", "U2722010", "Le Doubs à Neublans-Abergement", "Neublans-Abergement", "Doubs"),
        StationDef("U254052001", "U2540520", "L'Arne à Lavans-lès-Dole", "Lavans-lès-Dole", "Arne"),
        StationDef("U256502001", "U2565020", "La Clauge à la Loye", "La Loye", "Clauge"),
        StationDef("U263401001", "U2634010", "La Loue à Champagne-sur-Loue", "Champagne-sur-Loue", "Loue"),
        StationDef("U264000101", "U2640001", "La Loue à Montbarrey [Les trois Ours]", "Montbarrey", "Loue"),
        StationDef("U265402001", "U2654020", "La Loue [rivière] à Parcey", "Parcey", "Loue", hasDischarge = false),
        StationDef("U265503001", "U2655030", "La Cuisance à Mesnay", "Mesnay", "Cuisance"),
        StationDef("U265503101", "U2655031", "La Cuisance à Vaudrey [Champs levés]", "Vaudrey", "Cuisance"),
    )
}
