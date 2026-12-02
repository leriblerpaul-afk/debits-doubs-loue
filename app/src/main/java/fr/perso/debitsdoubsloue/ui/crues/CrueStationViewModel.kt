package fr.perso.debitsdoubsloue.ui.crues

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Point
import fr.perso.debitsdoubsloue.data.local.AlertRuleEntity
import fr.perso.debitsdoubsloue.vigicrues.VcForecast
import fr.perso.debitsdoubsloue.vigicrues.VcStation
import fr.perso.debitsdoubsloue.work.AlertWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CrueStationState(
    val station: VcStation? = null,
    val grandeur: String = "H",
    val hours: Long = 72,
    val series: List<Point> = emptyList(),
    val hasQ: Boolean = true,
    val forecast: VcForecast? = null,
    val level: Int? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

class CrueStationViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    val code: String = checkNotNull(handle["code"])
    private val repo = application.app.vigicrues
    private val _state = MutableStateFlow(CrueStationState())
    val state: StateFlow<CrueStationState> = _state.asStateFlow()
    val rules: StateFlow<List<AlertRuleEntity>> = repo.observeRulesFor(code).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private var job: Job? = null

    init {
        viewModelScope.launch {
            val st = repo.station(code)
            _state.update { it.copy(station = st) }
            if (st != null) {
                val full = runCatching { repo.ensureInfo(st) }.getOrDefault(st)
                _state.update { it.copy(station = full) }
                val v = repo.vigilance()
                _state.update { it.copy(level = v?.second?.get(full.tronconCode)?.second) }
            }
        }
        load()
    }

    fun setGrandeur(g: String) { if (g != _state.value.grandeur) { _state.update { it.copy(grandeur = g, forecast = null, series = emptyList()) }; load() } }
    fun setHours(h: Long) { if (h != _state.value.hours) { _state.update { it.copy(hours = h) }; load() } }

    private fun load() {
        job?.cancel()
        val s = _state.value
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val pts = runCatching { repo.observations(code, s.grandeur, s.hours) }.getOrDefault(emptyList())
            val fc = repo.forecast(code, s.grandeur)
            val hasQ = if (s.grandeur == "Q") pts.isNotEmpty() || _state.value.hasQ
            else runCatching { repo.observations(code, "Q", 6).isNotEmpty() }.getOrDefault(true)
            _state.update {
                it.copy(
                    series = pts, forecast = fc, hasQ = hasQ, loading = false,
                    error = if (pts.isEmpty()) "Aucune mesure disponible (connexion ?)." else null,
                )
            }
        }
    }

    fun addRule(grandeur: String, value: Double, label: String) = viewModelScope.launch {
        val st = _state.value.station
        val latest = _state.value.takeIf { it.grandeur == grandeur }?.series?.lastOrNull()?.v
        repo.saveRule(
            AlertRuleEntity(
                station = code, stationName = st?.name ?: code, grandeur = grandeur, value = value, label = label.trim(),
                // si déjà au-dessus à la création : pas de notification immédiate, seulement au retour sous le seuil puis au prochain dépassement
                above = latest != null && latest >= value,
            ),
        )
        AlertWorker.runNow(getApplication())
    }

    fun toggle(r: AlertRuleEntity) = viewModelScope.launch { repo.saveRule(r.copy(enabled = !r.enabled)) }
    fun delete(r: AlertRuleEntity) = viewModelScope.launch { repo.deleteRule(r.id) }
}
