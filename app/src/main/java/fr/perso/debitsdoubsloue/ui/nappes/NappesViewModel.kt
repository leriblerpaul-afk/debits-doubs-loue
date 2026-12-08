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
import kotlinx.coroutines.flow.map
import fr.perso.debitsdoubsloue.data.LiveRefresh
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
        // indicateur de chargement partagé : aussi pendant le préchargement lancé ailleurs
        viewModelScope.launch {
            app.live.busy.map { LiveRefresh.Domain.NAPPES in it }.distinctUntilChanged().collect { b -> _state.update { it.copy(refreshing = b) } }
        }
        viewModelScope.launch {
            app.live.updated.map { it[LiveRefresh.Domain.NAPPES] }.distinctUntilChanged().collect { t ->
                if (t != null) { reload(); _state.update { it.copy(lastRefresh = t) } }
            }
        }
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
        if (_state.value.refreshing) return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = !app.live.isFresh(LiveRefresh.Domain.NAPPES, minIntervalMs), error = null) }
            val ok = app.live.refresh(LiveRefresh.Domain.NAPPES, minIntervalMs)
            reload()
            _state.update {
                it.copy(refreshing = false, error = if (ok) null else "Pas de connexion à Hub'Eau : affichage des dernières valeurs en mémoire.")
            }
        }
    }

    private suspend fun refreshList(list: List<PiezoDef>, @Suppress("UNUSED_PARAMETER") full: Boolean) {
        if (list.isEmpty()) return
        runCatching { repo.refreshMany(list, allowFull()) }
        reload()
    }
}
