package fr.perso.debitsdoubsloue.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Snapshot
import fr.perso.debitsdoubsloue.data.model.DefaultStations
import fr.perso.debitsdoubsloue.data.snapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class HomeState(
    val items: List<Snapshot> = emptyList(),
    val refreshing: Boolean = false,
    val lastRefresh: Long? = null,
    val error: String? = null,
    val compact: Boolean = false,
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = application.app.repository
    private val prefs = application.app.prefs
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    init {
        viewModelScope.launch { reloadFromCache() }
        viewModelScope.launch { prefs.compact.collect { c -> _state.update { it.copy(compact = c) } } }
        // Les pastilles apparaissent dès que les statistiques sont calculées en arrière-plan.
        viewModelScope.launch { repo.observeStatStamps().distinctUntilChanged().collect { reloadFromCache() } }
    }

    private suspend fun reloadFromCache() {
        val items = DefaultStations.stations.map { st -> repo.snapshot(st) }
        _state.update { it.copy(items = items) }
    }

    /** Rafraîchit si la dernière mise à jour date de plus de [minIntervalMs]. */
    fun refresh(minIntervalMs: Long = 0) {
        val s = _state.value
        if (s.refreshing) return
        if (s.lastRefresh != null && System.currentTimeMillis() - s.lastRefresh < minIntervalMs) return
        _state.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            val sem = Semaphore(4)
            val results = DefaultStations.stations.map { st ->
                async { sem.withPermit { runCatching { repo.refreshStation(st) }.isSuccess } }
            }.awaitAll()
            reloadFromCache()
            val failed = results.count { !it }
            _state.update {
                it.copy(
                    refreshing = false,
                    lastRefresh = if (failed < results.size) System.currentTimeMillis() else it.lastRefresh,
                    error = when {
                        failed == results.size -> "Pas de connexion à Hub'Eau : affichage des dernières valeurs en mémoire."
                        failed > 0 -> "$failed station(s) n'ont pas pu être mises à jour."
                        else -> null
                    },
                )
            }
        }
    }

    fun setCompact(value: Boolean) = viewModelScope.launch { prefs.setCompact(value) }
}
