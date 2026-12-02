package fr.perso.debitsdoubsloue.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Snapshot
import fr.perso.debitsdoubsloue.data.UpdateInfo
import fr.perso.debitsdoubsloue.data.model.DefaultStations
import fr.perso.debitsdoubsloue.data.model.RiverGroup
import fr.perso.debitsdoubsloue.data.model.StationDef
import fr.perso.debitsdoubsloue.data.snapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class HomeState(
    val stations: List<StationDef>? = null,
    val items: List<Snapshot> = emptyList(),
    val refreshing: Boolean = false,
    val lastRefresh: Long? = null,
    val error: String? = null,
    val compact: Boolean = false,
    val update: UpdateInfo? = null,
) {
    /** Groupes (cours d'eau) dans l'ordre de leur première station. */
    val groups: List<RiverGroup>
        get() = (stations ?: emptyList()).map { it.group }.distinct().map { RiverGroup(it, DefaultStations.subtitleOf(it)) }
}

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val repo = app.repository
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    init {
        viewModelScope.launch { app.prefs.compact.collect { c -> _state.update { it.copy(compact = c) } } }
        viewModelScope.launch { app.prefs.update.collect { u -> _state.update { it.copy(update = u) } } }
        viewModelScope.launch {
            repo.observeStations().distinctUntilChanged().collect { list ->
                val before = _state.value.stations?.map { it.codeStation }?.toSet()
                _state.update { it.copy(stations = list) }
                reloadFromCache()
                // Nouvelle station : on récupère tout de suite ses mesures.
                val added = if (before == null) emptyList() else list.filter { it.codeStation !in before }
                if (added.isNotEmpty()) refreshList(added)
            }
        }
        // Les pastilles apparaissent dès que les statistiques sont calculées en arrière-plan.
        viewModelScope.launch { repo.observeStatStamps().distinctUntilChanged().collect { reloadFromCache() } }
        viewModelScope.launch { runCatching { app.updates.checkIfDue() } }
    }

    private suspend fun reloadFromCache() {
        val list = _state.value.stations ?: return
        val items = list.map { st -> repo.snapshot(st) }
        _state.update { it.copy(items = items) }
    }

    /** Rafraîchit si la dernière mise à jour date de plus de [minIntervalMs]. */
    fun refresh(minIntervalMs: Long = 0) {
        val s = _state.value
        if (s.refreshing) return
        if (s.lastRefresh != null && System.currentTimeMillis() - s.lastRefresh < minIntervalMs) return
        viewModelScope.launch { refreshList(repo.stations(), full = true) }
    }

    private suspend fun refreshList(list: List<StationDef>, full: Boolean = false) {
        if (list.isEmpty()) return
        _state.update { it.copy(refreshing = true, error = null) }
        val sem = Semaphore(4)
        val results = coroutineScope {
            list.map { st -> async { sem.withPermit { runCatching { repo.refreshStation(st) }.isSuccess } } }.awaitAll()
        }
        reloadFromCache()
        val failed = results.count { !it }
        _state.update {
            it.copy(
                refreshing = false,
                lastRefresh = if (full && failed < results.size) System.currentTimeMillis() else it.lastRefresh,
                error = when {
                    failed == results.size -> "Pas de connexion à Hub'Eau : affichage des dernières valeurs en mémoire."
                    failed > 0 -> "$failed station(s) n'ont pas pu être mises à jour."
                    else -> null
                },
            )
        }
    }

    fun setCompact(value: Boolean) = viewModelScope.launch { app.prefs.setCompact(value) }
}
