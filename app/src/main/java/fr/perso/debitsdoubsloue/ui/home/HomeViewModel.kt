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
import kotlinx.coroutines.flow.map
import fr.perso.debitsdoubsloue.data.LiveRefresh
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
        // indicateur de chargement partagé : aussi pendant le préchargement lancé ailleurs
        viewModelScope.launch {
            app.live.busy.map { LiveRefresh.Domain.RIVERS in it }.distinctUntilChanged().collect { b -> _state.update { it.copy(refreshing = b) } }
        }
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
        // mise à jour faite ailleurs (préchargement au lancement, tableau de bord…) : on recharge le cache
        viewModelScope.launch {
            app.live.updated.map { it[LiveRefresh.Domain.RIVERS] }.distinctUntilChanged().collect { t ->
                if (t != null) { reloadFromCache(); _state.update { it.copy(lastRefresh = t) } }
            }
        }
        viewModelScope.launch { runCatching { app.updates.checkIfDue() } }
    }

    private suspend fun reloadFromCache() {
        val list = _state.value.stations ?: return
        val items = list.map { st -> repo.snapshot(st) }
        _state.update { it.copy(items = items) }
    }

    /**
     * Mise à jour réseau (groupée, partagée avec le préchargement) si la dernière date de plus de [minIntervalMs].
     * L'écran affiche le cache pendant ce temps : jamais d'attente sur une liste vide.
     */
    fun refresh(minIntervalMs: Long = 0) {
        if (_state.value.refreshing) return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = !app.live.isFresh(LiveRefresh.Domain.RIVERS, minIntervalMs), error = null) }
            val ok = app.live.refresh(LiveRefresh.Domain.RIVERS, minIntervalMs)
            reloadFromCache()
            _state.update {
                it.copy(refreshing = false, error = if (ok) null else "Pas de connexion à Hub'Eau : affichage des dernières valeurs en mémoire.")
            }
        }
    }

    private suspend fun refreshList(list: List<StationDef>) {
        if (list.isEmpty()) return
        runCatching { repo.refreshStations(list) }
        reloadFromCache()
    }

    fun setCompact(value: Boolean) = viewModelScope.launch { app.prefs.setCompact(value) }
}
