package fr.perso.debitsdoubsloue.digues.terrain

import fr.perso.debitsdoubsloue.digues.geo.BBox
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LinearRef
import fr.perso.debitsdoubsloue.digues.geo.RTree

/** Tronçon et ses bornes, tels qu'utiles au repérage. */
class TronconRef(
    val uuid: String,
    val libelle: String,
    val codeExterne: String?,
    val xy: DoubleArray,
    /** Code `RefRive` (1 gauche, 2 droite) ou null. */
    val rive: String?,
    /** Bornes du tronçon : (uuid, libellé, PR), triées par PR. */
    val bornes: List<Triple<String, String, Double>>,
)

/** Résultat du repérage d'un point (règles de docs/correspondance_SIRS.md). */
data class Repere(
    val tronconUuid: String,
    val tronconLibelle: String,
    val pr: Double,
    /** Distance du point à l'axe du tronçon (m). */
    val distance: Double,
    /** +1 à gauche de l'axe (sens de numérisation), -1 à droite, 0 dessus. */
    val side: Int,
    val borneUuid: String?,
    val borneLibelle: String?,
    val distanceBorne: Double?,
    /** « amont » ou « aval » de la borne (valeurs de LocalSens). */
    val sens: String?,
    /** Côté proposé (code RefCote) ou null si on ne peut pas le déduire. */
    val cote: String?,
    /** Point projeté sur l'axe (pour l'aimantation). */
    val x: Double,
    val y: Double,
) {
    /** Colonnes de repérage du début de l'objet. */
    fun debut() = mapOf<String, Any?>(
        "troncon_id" to tronconUuid, "pr_debut" to pr, "borne_ref_id" to borneUuid, "distance_borne" to distanceBorne, "sens" to sens,
    )
    fun fin() = mapOf<String, Any?>("pr_fin" to pr, "borne_fin_id" to borneUuid, "distance_borne_fin" to distanceBorne, "sens_fin" to sens)
    fun label() = "$tronconLibelle · PR ${pr.toLong()}" + (borneLibelle?.let { " · ${distanceBorne!!.toLong()} m $sens de $it" } ?: "")
}

object Cote {
    const val RIVIERE = "1"; const val TERRE = "2"; const val DEUX = "5"; const val CRETE = "6"
    /** En deçà de cette distance à l'axe, le point est considéré sur la crête. */
    const val CRETE_M = 1.5

    /**
     * Côté proposé : tronçons numérisés de l'amont vers l'aval (convention SIRS, PR croissants vers l'aval).
     * Digue en rive gauche : la rivière est à droite de l'axe ; en rive droite : à gauche.
     * Rive inconnue : pas de proposition (sauf crête).
     */
    fun propose(side: Int, distance: Double, rive: String?): String? = when {
        distance <= CRETE_M -> CRETE
        rive == "1" -> if (side < 0) RIVIERE else TERRE
        rive == "2" -> if (side > 0) RIVIERE else TERRE
        else -> null
    }
}

/** Index des tronçons pour repérer rapidement un point (R-tree sur les emprises). */
class Reperage(val troncons: List<TronconRef>) {
    private val tree = RTree.build(LongArray(troncons.size) { it.toLong() }, Array(troncons.size) { BBox.of(troncons[it].xy) })
    private val byCode = troncons.filter { !it.codeExterne.isNullOrBlank() }.associateBy { it.codeExterne!!.trim().lowercase() }
    private val byUuid = troncons.associateBy { it.uuid }

    fun byCode(code: String?): TronconRef? = code?.trim()?.lowercase()?.let { byCode[it] } ?: code?.let { byUuid[it] }
    fun byUuid(uuid: String?) = uuid?.let { byUuid[it] }

    /** Tronçon le plus proche à moins de [maxDist] m, ou null. */
    fun snap(x: Double, y: Double, maxDist: Double): Repere? {
        val cands = tree.search(BBox(x, y, x, y).expand(maxDist)).map { troncons[it.toInt()] }
        return cands.map { on(it, x, y) }.filter { it.distance <= maxDist }.minByOrNull { it.distance }
    }

    /** Repérage sur un tronçon imposé. */
    fun on(t: TronconRef, x: Double, y: Double): Repere {
        val p = LinearRef.project(t.xy, x, y)
        val b = LinearRef.borneRef(t.bornes.map { it.third }, p.pr)
        val borne = b?.let { t.bornes[it.borneIndex] }
        return Repere(
            t.uuid, t.libelle, p.pr, p.distance, p.side, borne?.first, borne?.second, b?.distance,
            b?.let { if (it.aval) "aval" else "amont" }, Cote.propose(p.side, p.distance, t.rive), p.x, p.y,
        )
    }

    /** Borne de référence pour un PR donné sur un tronçon : colonnes de début (ou de fin). */
    fun borneCols(t: TronconRef, pr: Double, fin: Boolean = false): Map<String, Any?> {
        val b = fr.perso.debitsdoubsloue.digues.geo.LinearRef.borneRef(t.bornes.map { it.third }, pr)
        val u = b?.let { t.bornes[it.borneIndex].first }
        val sens = b?.let { if (it.aval) "aval" else "amont" }
        return if (fin) mapOf("borne_fin_id" to u, "distance_borne_fin" to b?.distance, "sens_fin" to sens)
        else mapOf("borne_ref_id" to u, "distance_borne" to b?.distance, "sens" to sens)
    }

    /**
     * Colonnes de repérage d'une géométrie : point → PR début = fin ; ligne → début et fin aux extrémités.
     * [troncon] impose le tronçon (sinon le plus proche à moins de [maxDist] m).
     */
    fun columns(g: Geom, maxDist: Double, troncon: TronconRef? = null): Pair<Map<String, Any?>, Repere?> {
        val (a, b) = when (g) {
            is Geom.Point -> doubleArrayOf(g.x, g.y) to null
            is Geom.Line -> doubleArrayOf(g.xy[0], g.xy[1]) to doubleArrayOf(g.xy[g.xy.size - 2], g.xy[g.xy.size - 1])
            else -> { val bb = g.bbox; doubleArrayOf((bb.minX + bb.maxX) / 2, (bb.minY + bb.maxY) / 2) to null }
        }
        val r1 = troncon?.let { on(it, a[0], a[1]) } ?: snap(a[0], a[1], maxDist) ?: return emptyCols to null
        val t = byUuid.getValue(r1.tronconUuid)
        val r2 = b?.let { on(t, it[0], it[1]) } ?: r1
        // début = plus petit PR (sens du tronçon)
        val (d, f) = if (r2.pr < r1.pr) r2 to r1 else r1 to r2
        return d.debut() + f.fin() to r1
    }

    companion object {
        val emptyCols: Map<String, Any?> = mapOf(
            "troncon_id" to null, "pr_debut" to null, "pr_fin" to null, "borne_ref_id" to null, "distance_borne" to null, "sens" to null,
            "borne_fin_id" to null, "distance_borne_fin" to null, "sens_fin" to null,
        )
    }
}
