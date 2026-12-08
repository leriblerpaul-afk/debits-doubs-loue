package fr.perso.debitsdoubsloue.ui.crues

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Point
import fr.perso.debitsdoubsloue.data.Trend
import fr.perso.debitsdoubsloue.data.Trends
import fr.perso.debitsdoubsloue.data.local.AlertRuleEntity
import fr.perso.debitsdoubsloue.vigicrues.HistoricFlood
import fr.perso.debitsdoubsloue.vigicrues.VcStation
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import fr.perso.debitsdoubsloue.data.LiveRefresh
import fr.perso.debitsdoubsloue.app
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant

data class CrueSnapshot(
    val station: VcStation,
    val h: Point?,
    val q: Point?,
    val trend: Trend?,
    val spark: List<Point>,
    val level: Int,
    /** Crue historique la plus basse encore au-dessus de la hauteur actuelle. */
    val nextFlood: HistoricFlood?,
)

data class CruesState(
    val items: List<CrueSnapshot> = emptyList(),
    val vigilance: Map<String, Pair<String, Int>> = emptyMap(),
    val vigilanceUpdated: Instant? = null,
    val refreshing: Boolean = false,
    val lastRefresh: Long? = null,
    val error: String? = null,
)

class CruesViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val repo = application.app.vigicrues
    private val _state = MutableStateFlow(CruesState())
    val state: StateFlow<CruesState> = _state.asStateFlow()
    val rules: StateFlow<List<AlertRuleEntity>> = repo.observeRules().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private var lastStations: List<String> = emptyList()

    init {
        // indicateur de chargement partagé : aussi pendant le préchargement lancé ailleurs
        viewModelScope.launch {
            app.live.busy.map { LiveRefresh.Domain.CRUES in it }.distinctUntilChanged().collect { b -> _state.update { it.copy(refreshing = b) } }
        }
        viewModelScope.launch {
            repo.observeStations().collect { l ->
                val codes = l.map { it.code }
                if (codes != lastStations) {
                    val added = lastStations.isNotEmpty() && codes.any { it !in lastStations }
                    lastStations = codes
                    launchLoad()
                    if (added) refresh(0)
                }
            }
        }
        // mise à jour faite ailleurs (préchargement, alertes…) : on recharge depuis le cache
        viewModelScope.launch {
            app.live.updated.map { it[LiveRefresh.Domain.CRUES] }.distinctUntilChanged().collect { t ->
                if (t != null) { launchLoad(); _state.update { it.copy(lastRefresh = t) } }
            }
        }
    }

    /** Mise à jour réseau groupée (vigilance + mesures de toutes les stations en 3 requêtes), le cache restant affiché. */
    fun refresh(minIntervalMs: Long = 0) {
        if (_state.value.refreshing) return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = !app.live.isFresh(LiveRefresh.Domain.CRUES, minIntervalMs)) }
            val ok = app.live.refresh(LiveRefresh.Domain.CRUES, minIntervalMs)
            job?.join()
            load(repo.stations())
            _state.update {
                it.copy(
                    refreshing = false,
                    error = when {
                        !ok -> "Mesures indisponibles (connexion ?) : affichage des dernières valeurs en mémoire."
                        repo.cachedVigilance() == null -> "Vigilance indisponible pour le moment (connexion ?)."
                        else -> null
                    },
                )
            }
            // fiches VigiCrues (crues historiques) manquantes : en arrière-plan, une fois par session
            val missing = repo.stations().filter { repo.needsInfo(it) }
            if (missing.isNotEmpty()) {
                missing.forEach { runCatching { repo.ensureInfo(it) } }
                launchLoad()
            }
        }
    }

    private var job: kotlinx.coroutines.Job? = null
    private fun launchLoad() {
        job?.cancel()
        job = viewModelScope.launch { load(repo.stations()) }
    }

    /** Résumé d'une station à partir du cache local (aucun appel réseau). */
    private suspend fun snapshot(s: VcStation, level: Int): CrueSnapshot {
        val now = System.currentTimeMillis() / 1000
        val hs = hydroSeries(s.code, "H", now)
        val qs = hydroSeries(s.code, "Q", now)
        val h = hs.lastOrNull()
        val next = h?.let { cur -> s.floods.filter { (it.height ?: 0.0) > cur.v }.minByOrNull { it.height!! } }
        return CrueSnapshot(s, h, qs.lastOrNull(), Trends.compute(hs, false), hs, level, next)
    }

    private suspend fun hydroSeries(code: String, g: String, now: Long) = app.repository.series(code, g, now - 48 * 3600)

    private suspend fun load(stations: List<VcStation>) {
        val vigi = repo.cachedVigilance()
        val items = stations.map { s ->
            runCatching { snapshot(s, vigi?.second?.get(s.tronconCode)?.second ?: 1) }.getOrElse { CrueSnapshot(s, null, null, null, emptyList(), 1, null) }
        }
        _state.update {
            it.copy(items = items, vigilance = vigi?.second ?: it.vigilance, vigilanceUpdated = vigi?.first ?: it.vigilanceUpdated)
        }
    }

    fun toggleRule(r: AlertRuleEntity) = viewModelScope.launch { repo.saveRule(r.copy(enabled = !r.enabled)) }
}
