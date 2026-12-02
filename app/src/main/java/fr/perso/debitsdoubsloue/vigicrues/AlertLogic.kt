package fr.perso.debitsdoubsloue.vigicrues

/** Logique pure des alertes (testée) : quand faut-il notifier ? */
object AlertLogic {
    /** Marge de retour sous le seuil (2 %) pour éviter les notifications répétées autour de la valeur. */
    const val HYSTERESIS = 0.02

    data class Result(
        val above: Boolean,
        val notifyUp: Boolean,
        val notifyDown: Boolean,
        /** Premier instant prévu au-dessus du seuil (epoch s), s'il est nouveau. */
        val forecastHit: ForecastPoint?,
        val notifyForecast: Boolean,
    )

    /**
     * @param wasAbove état mémorisé lors du dernier contrôle
     * @param latest dernière valeur observée (null si inconnue)
     * @param forecast prévision VigiCrues (peut être vide)
     * @param lastForecastNotified heure du dépassement prévu déjà signalé
     */
    fun evaluate(threshold: Double, wasAbove: Boolean, latest: Double?, forecast: List<ForecastPoint>, lastForecastNotified: Long?): Result {
        val above = when {
            latest == null -> wasAbove
            wasAbove -> latest >= threshold * (1 - HYSTERESIS)
            else -> latest >= threshold
        }
        val hit = if (above) null else forecast.firstOrNull { it.mean >= threshold }
        // on ne renotifie une prévision que si l'heure de dépassement a avancé d'au moins 3 h
        val notifyFc = hit != null && (lastForecastNotified == null || hit.t < lastForecastNotified - 3 * 3600 || hit.t > lastForecastNotified + 12 * 3600)
        return Result(above, above && !wasAbove, !above && wasAbove && latest != null, hit, notifyFc)
    }

    data class VigiChange(val troncon: String, val name: String, val from: Int, val to: Int)

    /** Changements de vigilance à notifier sur les tronçons suivis (hausse jusqu'à ≥ [minLevel], ou baisse depuis ≥ [minLevel]). */
    fun vigilanceChanges(old: Map<String, Int>, new: Map<String, Pair<String, Int>>, followed: Set<String>, minLevel: Int): List<VigiChange> =
        followed.mapNotNull { t ->
            val (name, level) = new[t] ?: return@mapNotNull null
            val before = old[t] ?: 1
            when {
                level > before && level >= minLevel -> VigiChange(t, name, before, level)
                level < before && before >= minLevel -> VigiChange(t, name, before, level)
                else -> null
            }
        }
}
