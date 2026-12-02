package fr.perso.debitsdoubsloue.ui.nappes

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.PiezoSnapshot
import fr.perso.debitsdoubsloue.data.model.PiezoDef
import fr.perso.debitsdoubsloue.util.Net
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

data class NappesState(
    val piezos: List<PiezoDef>? = null,
    val items: List<PiezoSnapshot> = emptyList(),
    val refreshing: Boolean = false,
    val lastRefresh: Long? = null,
    val error: String? = null,
    /** Chroniques complètes en attente du Wi-Fi (économie de données). */
    val waitingWifi: Boolean = false,
) {
    val groups: List<String> get() = (piezos ?: emptyList()).map { it.group }.distinct()
}

class NappesViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val repo = app.piezoRepository
    private val _state = MutableStateFlow(NappesState())
    val state: StateFlow<NappesState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.observePiezos().distinctUntilChanged().collect { list ->
                val before = _state.value.piezos?.map { it.bssId }?.toSet()
                _state.update { it.copy(piezos = list) }
                reload()
                val added = if (before == null) emptyList() else list.filter { it.bssId !in before }
                if (added.isNotEmpty()) refreshList(added, full = false)
            }
        }
    }

    private suspend fun reload() {
        val list = _state.value.piezos ?: return
        val items = list.map { repo.snapshot(it) }
        val waiting = list.any { !repo.hasFullChronicle(it.bssId) } && !allowFull()
        _state.update { it.copy(items = items, waitingWifi = waiting) }
    }

    private suspend fun allowFull(): Boolean =
        Net.isUnmetered(getApplication()) || !app.prefs.current().wifiOnly

    fun refresh(minIntervalMs: Long = 0) {
        val s = _state.value
        if (s.refreshing) return
        if (s.lastRefresh != null && System.currentTimeMillis() - s.lastRefresh < minIntervalMs) return
        viewModelScope.launch { refreshList(repo.piezos(), full = true) }
    }

    private suspend fun refreshList(list: List<PiezoDef>, full: Boolean) {
        if (list.isEmpty()) return
        _state.update { it.copy(refreshing = true, error = null) }
        val allow = allowFull()
        val sem = Semaphore(3)
        val ok = coroutineScope {
            list.map { p -> async { sem.withPermit { runCatching { repo.refresh(p, allow) }.isSuccess } } }.awaitAll()
        }
        reload()
        val failed = ok.count { !it }
        _state.update {
            it.copy(
                refreshing = false,
                lastRefresh = if (full && failed < ok.size) System.currentTimeMillis() else it.lastRefresh,
                error = when {
                    failed == ok.size -> "Pas de connexion à Hub'Eau : affichage des dernières valeurs en mémoire."
                    failed > 0 -> "$failed piézomètre(s) n'ont pas pu être mis à jour."
                    else -> null
                },
            )
        }
    }
}
