package fr.perso.debitsdoubsloue.data

import fr.perso.debitsdoubsloue.DebitsApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Chef d'orchestre des mises à jour réseau, partagé par tous les écrans.
 *
 * - Requêtes groupées (une par grandeur pour toutes les stations) : chaque appel Hub'Eau coûte 1 à 3 s
 *   côté serveur, quelle que soit sa taille.
 * - Préchargement au lancement : les rubriques sont déjà à jour quand on les ouvre.
 * - Une même mise à jour n'est jamais lancée deux fois en parallèle, ni refaite si elle date de moins de [maxAgeMs].
 * - Les écrans affichent d'abord le cache, puis se rechargent quand [updated] change.
 */
class LiveRefresh(private val app: DebitsApp) {
    enum class Domain { RIVERS, NAPPES, CRUES, RADAR }

    private val _updated = MutableStateFlow<Map<Domain, Long>>(emptyMap())
    /** Heure (ms) de la dernière mise à jour réussie de chaque domaine. */
    val updated: StateFlow<Map<Domain, Long>> = _updated
    private val _busy = MutableStateFlow<Set<Domain>>(emptySet())
    val busy: StateFlow<Set<Domain>> = _busy
    private val locks = Domain.entries.associateWith { Mutex() }

    /** Durée de la dernière mise à jour de chaque domaine (ms), pour les mesures. */
    val durations = java.util.concurrent.ConcurrentHashMap<Domain, Long>()

    fun isFresh(d: Domain, maxAgeMs: Long) = _updated.value[d]?.let { System.currentTimeMillis() - it < maxAgeMs } == true

    /** Met à jour un domaine si nécessaire. Renvoie false en cas d'échec réseau. */
    suspend fun refresh(d: Domain, maxAgeMs: Long = 0): Boolean {
        if (maxAgeMs > 0 && isFresh(d, maxAgeMs)) return true
        return locks.getValue(d).withLock {
            // une mise à jour concurrente vient peut-être de se terminer
            if (maxAgeMs > 0 && isFresh(d, maxAgeMs)) return@withLock true
            _busy.update { it + d }
            val t0 = System.currentTimeMillis()
            try {
                work(d)
                durations[d] = System.currentTimeMillis() - t0
                _updated.update { it + (d to System.currentTimeMillis()) }
                true
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                false
            } finally {
                _busy.update { it - d }
            }
        }
    }

    /** Données partielles déjà enregistrées (les écrans peuvent les afficher avant la fin). */
    private val partial: (Domain) -> (suspend () -> Unit) = { d -> { _updated.update { it + (d to System.currentTimeMillis()) } } }

    private suspend fun work(d: Domain) {
        when (d) {
            Domain.RIVERS -> app.repository.refreshStations(app.repository.stations(), onRecent = partial(d))
            Domain.NAPPES -> {
                val allow = fr.perso.debitsdoubsloue.util.Net.isUnmetered(app) || !app.prefs.current().wifiOnly
                app.piezoRepository.refreshMany(app.piezoRepository.piezos(), allow)
            }
            Domain.CRUES -> {
                val vc = app.vigicrues
                val codes = vc.stations().map { it.code }
                val from = java.time.Instant.now().epochSecond - 48 * 3600
                kotlinx.coroutines.coroutineScope {
                    val v = launch { vc.vigilance(maxAgeMs = 60_000L) }
                    val h = launch { app.repository.refreshRealtimeMany(codes, "H", from, partial(d)) }
                    val q = launch { app.repository.refreshRealtimeMany(codes, "Q", from, partial(d)) }
                    v.join(); h.join(); q.join()
                }
            }
            Domain.RADAR -> app.meteo.radar()
        }
    }

    /** Préchargement de tout, en parallèle et en arrière-plan (au lancement de l'appli). */
    fun prefetchAll(maxAgeMs: Long = 120_000L) {
        Domain.entries.forEach { d -> app.appScope.launch { runCatching { refresh(d, maxAgeMs) } } }
    }
}
