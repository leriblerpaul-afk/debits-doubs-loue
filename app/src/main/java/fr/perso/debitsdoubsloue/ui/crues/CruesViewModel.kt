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
    private val repo = application.app.vigicrues
    private val _state = MutableStateFlow(CruesState())
    val state: StateFlow<CruesState> = _state.asStateFlow()
    val rules: StateFlow<List<AlertRuleEntity>> = repo.observeRules().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private var lastStations: List<String> = emptyList()

    init {
        viewModelScope.launch {
            repo.observeStations().collect { l ->
                val codes = l.map { it.code }
                if (codes != lastStations) {
                    val added = codes.any { it !in lastStations }
                    lastStations = codes
                    if (job == null || added) launchLoad(network = true) else launchLoad(network = false)
                }
            }
        }
    }

    fun refresh(minIntervalMs: Long = 0) {
        val last = _state.value.lastRefresh
        if (last != null && System.currentTimeMillis() - last < minIntervalMs) return
        if (_state.value.refreshing) return
        launchLoad(network = true)
    }

    private var job: kotlinx.coroutines.Job? = null
    private fun launchLoad(network: Boolean) {
        job?.cancel()
        job = viewModelScope.launch { load(repo.stations(), network) }
    }

    private suspend fun snapshot(s: VcStation, network: Boolean, level: Int): CrueSnapshot {
        val now = System.currentTimeMillis() / 1000
        val hs = if (network) repo.observations(s.code, "H", 48) else hydroSeries(s.code, "H", now)
        val qs = if (network) repo.observations(s.code, "Q", 48) else hydroSeries(s.code, "Q", now)
        val st = if (network) runCatching { repo.ensureInfo(s) }.getOrDefault(s) else s
        val h = hs.lastOrNull()
        val next = h?.let { cur -> st.floods.filter { (it.height ?: 0.0) > cur.v }.minByOrNull { it.height!! } }
        return CrueSnapshot(st, h, qs.lastOrNull(), Trends.compute(hs, false), hs, level, next)
    }

    private suspend fun hydroSeries(code: String, g: String, now: Long) =
        getApplication<Application>().app.repository.series(code, g, now - 48 * 3600)

    private suspend fun load(stations: List<VcStation>, network: Boolean) {
        _state.update { it.copy(refreshing = network) }
        val vigi = if (network) repo.vigilance() else null
        val gate = Semaphore(4)
        val items = kotlinx.coroutines.coroutineScope {
            stations.map { s ->
                async { gate.withPermit { runCatching { snapshot(s, network, vigi?.second?.get(s.tronconCode)?.second ?: 1) }.getOrElse { CrueSnapshot(s, null, null, null, emptyList(), 1, null) } } }
            }.awaitAll()
        }
        val noData = network && items.isNotEmpty() && items.all { it.h == null && it.q == null }
        _state.update {
            it.copy(
                items = items,
                vigilance = vigi?.second ?: it.vigilance,
                vigilanceUpdated = vigi?.first ?: it.vigilanceUpdated,
                refreshing = false,
                lastRefresh = if (network) System.currentTimeMillis() else it.lastRefresh,
                error = when {
                    network && vigi == null -> "Vigilance indisponible pour le moment (connexion ?)."
                    noData -> "Mesures indisponibles (connexion ?)."
                    else -> null
                },
            )
        }
    }

    fun toggleRule(r: AlertRuleEntity) = viewModelScope.launch { repo.saveRule(r.copy(enabled = !r.enabled)) }
}
