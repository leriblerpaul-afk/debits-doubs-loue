package fr.perso.debitsdoubsloue.qualite

import kotlin.math.ceil

/** 5 classes de qualité, couleurs normalisées (SEQ-Eau et état DCE : bleu, vert, jaune, orange, rouge). */
enum class Classe(val label: String, val argb: Long, val darkText: Boolean) {
    TRES_BON("Très bon", 0xFF0070C0, false),
    BON("Bon", 0xFF00B050, false),
    MOYEN("Moyen", 0xFFFFE000, true),
    MEDIOCRE("Médiocre", 0xFFFFA000, true),
    MAUVAIS("Mauvais", 0xFFE53935, false);

    companion object {
        fun worst(list: Iterable<Classe?>): Classe? = list.filterNotNull().maxByOrNull { it.ordinal }
    }
}

/**
 * Paramètre physico-chimique de la grille SEQ-Eau v2 (« Grilles d'évaluation version 2 », MEDD & Agences de l'eau,
 * 21 mars 2003, classes d'aptitude à la biologie). [seuils] = limites supérieures des 4 premières classes
 * (bleu, vert, jaune, orange) ; au-delà : rouge. [decroissant] : la qualité baisse quand la valeur baisse (oxygène).
 */
data class Param(
    val code: String,
    val nom: String,
    val unite: String,
    val alteration: String,
    val seuils: DoubleArray?,
    val decroissant: Boolean = false,
    /** pH : second jeu de seuils côté bas (pH mini). */
    val seuilsMin: DoubleArray? = null,
    val note: String? = null,
)

object SeqEau {
    const val SOURCE = "SEQ-Eau v2 (MEDD et agences de l'eau, 2003) : classes d'aptitude à la biologie ; " +
        "nitrates : classes de qualité de l'eau (2, 10, 25, 50 mg/L). Classe annuelle : 90e percentile des mesures " +
        "(10e pour l'oxygène) dès 10 mesures, sinon la plus défavorable."

    val params: List<Param> = listOf(
        Param("1311", "Oxygène dissous", "mg/L", "Matières organiques et oxydables", doubleArrayOf(8.0, 6.0, 4.0, 3.0), decroissant = true),
        Param("1312", "Saturation en oxygène", "%", "Matières organiques et oxydables", doubleArrayOf(90.0, 70.0, 50.0, 30.0), decroissant = true),
        Param("1313", "DBO5", "mg/L O2", "Matières organiques et oxydables", doubleArrayOf(3.0, 6.0, 10.0, 25.0)),
        Param("1314", "DCO", "mg/L O2", "Matières organiques et oxydables", doubleArrayOf(20.0, 30.0, 40.0, 80.0)),
        Param("1841", "Carbone organique", "mg/L C", "Matières organiques et oxydables", doubleArrayOf(5.0, 7.0, 10.0, 15.0)),
        Param("1335", "Ammonium", "mg/L NH4", "Matières azotées (hors nitrates)", doubleArrayOf(0.1, 0.5, 2.0, 5.0)),
        Param("1319", "Azote Kjeldahl", "mg/L N", "Matières azotées (hors nitrates)", doubleArrayOf(1.0, 2.0, 4.0, 10.0)),
        Param("1339", "Nitrites", "mg/L NO2", "Matières azotées (hors nitrates)", doubleArrayOf(0.03, 0.3, 0.5, 1.0)),
        Param("1340", "Nitrates", "mg/L NO3", "Nitrates", doubleArrayOf(2.0, 10.0, 25.0, 50.0)),
        Param("1433", "Orthophosphates", "mg/L PO4", "Matières phosphorées", doubleArrayOf(0.1, 0.5, 1.0, 2.0)),
        Param("1350", "Phosphore total", "mg/L P", "Matières phosphorées", doubleArrayOf(0.05, 0.2, 0.5, 1.0)),
        Param("1439", "Chlorophylle a", "µg/L", "Proliférations végétales", doubleArrayOf(10.0, 60.0, 120.0, 240.0)),
        Param("1305", "Matières en suspension", "mg/L", "Particules en suspension", doubleArrayOf(25.0, 50.0, 100.0, 150.0)),
        Param("1295", "Turbidité", "NFU", "Particules en suspension", doubleArrayOf(15.0, 35.0, 70.0, 100.0)),
        Param("1301", "Température de l'eau", "°C", "Température", doubleArrayOf(20.0, 21.5, 25.0, 28.0), note = "seuils des cours d'eau de 1re catégorie piscicole"),
        Param("1302", "pH", "", "Acidification", doubleArrayOf(8.2, 9.0, 9.5, 10.0), seuilsMin = doubleArrayOf(6.5, 6.0, 5.5, 4.5)),
        Param("1303", "Conductivité", "µS/cm", "Minéralisation", null, note = "pas de classe dans la grille biologie"),
    )
    val byCode = params.associateBy { it.code }
    val codes = params.joinToString(",") { it.code }
    /** Ordre d'affichage des altérations. */
    val alterations = params.map { it.alteration }.distinct()

    /** Classe d'une valeur. */
    fun classe(p: Param, v: Double): Classe? {
        val s = p.seuils ?: return null
        if (p.seuilsMin != null) {
            // pH : la plus défavorable des deux grilles (côté acide, côté basique)
            return Classe.worst(listOf(up(s, v), down(p.seuilsMin, v)))
        }
        return if (p.decroissant) down(s, v) else up(s, v)
    }

    private fun up(s: DoubleArray, v: Double) = Classe.entries[s.indexOfFirst { v <= it }.let { if (it < 0) 4 else it }]
    private fun down(s: DoubleArray, v: Double) = Classe.entries[s.indexOfFirst { v >= it }.let { if (it < 0) 4 else it }]

    /** Valeur retenue sur une période : 90e percentile (10e pour une grandeur décroissante) dès 10 mesures, sinon la pire. */
    fun retained(p: Param, values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        if (p.seuilsMin != null) return null // pH : traité à part (deux côtés)
        if (sorted.size < 10) return if (p.decroissant) sorted.first() else sorted.last()
        return if (p.decroissant) percentile(sorted, 10.0) else percentile(sorted, 90.0)
    }

    /** Classe sur une période (année) selon la règle du percentile. */
    fun classePeriode(p: Param, values: List<Double>): Classe? {
        if (values.isEmpty() || p.seuils == null) return null
        if (p.seuilsMin != null) {
            val s = values.sorted()
            val hi = if (s.size < 10) s.last() else percentile(s, 90.0)
            val lo = if (s.size < 10) s.first() else percentile(s, 10.0)
            return Classe.worst(listOf(up(p.seuils, hi), down(p.seuilsMin, lo)))
        }
        return retained(p, values)?.let { classe(p, it) }
    }

    /** Percentile par rang (méthode du rang supérieur), [sorted] trié par ordre croissant. */
    fun percentile(sorted: List<Double>, q: Double): Double {
        val rank = ceil(q / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}

/** Indices biologiques : classes (indicatives quand la limite dépend du type de cours d'eau). */
object BioIndices {
    data class Indice(val code: String, val nom: String, val court: String, val groupe: String, val max: Double?, val note: String)

    val I2M2 = Indice("7613", "Indice invertébrés multimétrique", "I2M2", "Macroinvertébrés", 1.0,
        "Classes : limites 0,665 / 0,443 / 0,295 / 0,148 (arrêté du 27 juillet 2018, cas le plus courant ; la limite exacte dépend du type de cours d'eau).")
    val IBGN = Indice("5910", "Indice biologique global (équivalent IBGN)", "IBGN", "Macroinvertébrés", 20.0,
        "Classes indicatives : ≥ 17 très bon, ≥ 13 bon, ≥ 9 moyen, ≥ 5 médiocre (grille SEQ-Bio).")
    val IBD = Indice("5856", "Indice biologique diatomées", "IBD", "Diatomées", 20.0,
        "Classes indicatives : ≥ 17 très bon, ≥ 13 bon, ≥ 9 moyen, ≥ 5 médiocre (grille SEQ-Bio).")
    val IBMR = Indice("2928", "Indice biologique macrophytique en rivière", "IBMR", "Plantes aquatiques", 20.0,
        "Niveau trophique : > 14 très faible, > 12 faible, > 10 moyen, > 8 élevé, sinon très élevé.")
    val all = listOf(I2M2, IBGN, IBD, IBMR)
    val byCode = all.associateBy { it.code }
    val codes = all.joinToString(",") { it.code }

    fun classe(code: String, v: Double): Classe? = when (code) {
        I2M2.code -> when { v >= 0.665 -> Classe.TRES_BON; v >= 0.443 -> Classe.BON; v >= 0.295 -> Classe.MOYEN; v >= 0.148 -> Classe.MEDIOCRE; else -> Classe.MAUVAIS }
        IBGN.code, IBD.code -> when { v >= 17 -> Classe.TRES_BON; v >= 13 -> Classe.BON; v >= 9 -> Classe.MOYEN; v >= 5 -> Classe.MEDIOCRE; else -> Classe.MAUVAIS }
        IBMR.code -> when { v > 14 -> Classe.TRES_BON; v > 12 -> Classe.BON; v > 10 -> Classe.MOYEN; v > 8 -> Classe.MEDIOCRE; else -> Classe.MAUVAIS }
        else -> null
    }

    /** Libellé IBMR (niveau trophique) plutôt que « très bon »… */
    fun libelle(code: String, c: Classe): String = if (code == IBMR.code) when (c) {
        Classe.TRES_BON -> "Trophie très faible"; Classe.BON -> "Trophie faible"; Classe.MOYEN -> "Trophie moyenne"
        Classe.MEDIOCRE -> "Trophie élevée"; Classe.MAUVAIS -> "Trophie très élevée"
    } else c.label

    /** Classe IPR fournie par le service (codes 1 à 5). */
    fun classeIpr(code: Int?): Classe? = when (code) { 1 -> Classe.TRES_BON; 2 -> Classe.BON; 3 -> Classe.MOYEN; 4 -> Classe.MEDIOCRE; 5 -> Classe.MAUVAIS; else -> null }
}
