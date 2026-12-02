package fr.perso.debitsdoubsloue.data.model

/** Piézomètre suivi. */
data class PiezoDef(
    val bssId: String,
    val codeBss: String,
    val commune: String,
    val departement: String?,
    val nappe: String?,
    val shortName: String,
    val group: String,
    val altitude: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

object PiezoNaming {
    /** « Alluvions de la basse vallée de la Loue entre Quingey et … » → « Alluvions de la basse vallée de la Loue ». */
    fun group(nappe: String?, departement: String?): String {
        if (nappe.isNullOrBlank()) return departement?.let { "Département $it" } ?: "Autres"
        var s: String = nappe
        for (cut in listOf(" entre ", " depuis ", " et formations", " - ", " (", ",")) {
            val i = s.indexOf(cut)
            if (i > 12) s = s.substring(0, i)
        }
        s = s.trim()
        return if (s.length > 48) s.take(46).trimEnd() + "…" else s
    }

    fun shortName(commune: String?, codeBss: String): String = commune?.takeIf { it.isNotBlank() } ?: codeBss
}

/** Piézomètres actifs proposés par défaut sur le territoire Doubs-Loue (modifiables dans l'appli). */
object DefaultPiezos {
    val piezos = listOf(
        PiezoDef("BSS001GBRY", "04738X0150/P", "Branne", "25", "Alluvions de la vallée du Doubs", "Branne", "Alluvions du Doubs"),
        PiezoDef("BSS001JGKK", "05025X0138/F", "Saint-Vit", "25", "Alluvions de la vallée du Doubs", "Saint-Vit", "Alluvions du Doubs"),
        PiezoDef("BSS001KWDK", "05301X0042/CN", "Scey-Maisières", "25", "Calcaires jurassiques BV Loue, Lison, Cusancin et RG Doubs depuis Isle sur le Doubs", "Scey-Maisières", "Karst Loue – Lison"),
        PiezoDef("BSS001KVGB", "05295X0025/Q5-17", "Arc-et-Senans", "25", "Alluvions de la basse vallée de la Loue entre Quingey et la confluence avec le Doubs", "Arc-et-Senans", "Alluvions de la Loue"),
        PiezoDef("BSS001LZQG", "05553X0009/S2", "Oussières", "39", "Cailloutis pliocènes de la Forêt de Chaux et formations miocènes sous couverture du confluent Saône-Doubs", "Oussières", "Forêt de Chaux"),
        PiezoDef("BSS001KUDJ", "05288X0053/F3", "Chatelay", "39", "Cailloutis pliocènes de la Forêt de Chaux et formations miocènes sous couverture du confluent Saône-Doubs", "Chatelay", "Forêt de Chaux"),
        PiezoDef("BSS001KTSM", "05285X0374/P7", "Molay", "39", "Alluvions du confluent Saone-Doubs", "Molay", "Confluence Saône – Doubs"),
    )
}
