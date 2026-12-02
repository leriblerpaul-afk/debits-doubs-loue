package fr.perso.debitsdoubsloue.ui.manage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.model.StationDef
import fr.perso.debitsdoubsloue.data.model.StationNaming
import fr.perso.debitsdoubsloue.data.remote.StationDto
import fr.perso.debitsdoubsloue.work.Workers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchState(
    val query: String = "",
    val results: List<StationDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** Station du référentiel en cours d'ajout (vérification des grandeurs disponibles). */
data class Candidate(
    val dto: StationDto,
    val shortName: String,
    val group: String,
    val hasDischarge: Boolean? = null,
)

class ManageViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val repo = app.repository

    val stations: StateFlow<List<StationDef>?> =
        repo.observeStations().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()
    private val _candidate = MutableStateFlow<Candidate?>(null)
    val candidate: StateFlow<Candidate?> = _candidate.asStateFlow()
    private var searchJob: Job? = null

    fun reorder(list: List<StationDef>) = viewModelScope.launch { repo.reorder(list) }
    fun remove(code: String) = viewModelScope.launch { repo.removeStation(code) }
    fun update(def: StationDef) = viewModelScope.launch { repo.updateStation(def) }

    fun setQuery(q: String) {
        _search.update { it.copy(query = q) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(450) // on attend la fin de la frappe : une seule requête
            if (q.trim().length < 2) {
                _search.update { it.copy(results = emptyList(), loading = false, error = null) }
                return@launch
            }
            _search.update { it.copy(loading = true, error = null) }
            runCatching { repo.searchStations(q) }
                .onSuccess { r -> _search.update { it.copy(results = r, loading = false, error = if (r.isEmpty()) "Aucune station trouvée." else null) } }
                .onFailure { _search.update { it.copy(loading = false, error = "Recherche impossible (connexion ?).") } }
        }
    }

    fun pick(dto: StationDto) {
        val label = dto.libelle ?: dto.codeStation
        _candidate.value = Candidate(dto, StationNaming.shortName(label), StationNaming.group(dto.coursEau, label))
        viewModelScope.launch {
            val q = repo.probeDischarge(dto.codeStation)
            _candidate.update { it?.copy(hasDischarge = q) }
        }
    }

    fun editCandidate(shortName: String, group: String) = _candidate.update { it?.copy(shortName = shortName, group = group) }
    fun cancelCandidate() { _candidate.value = null }

    fun confirmCandidate(onDone: () -> Unit) {
        val c = _candidate.value ?: return
        val def = StationDef(
            codeStation = c.dto.codeStation,
            codeSite = c.dto.codeSite ?: c.dto.codeStation.take(8),
            label = c.dto.libelle ?: c.dto.codeStation,
            shortName = c.shortName.trim().ifEmpty { StationNaming.shortName(c.dto.libelle ?: c.dto.codeStation) },
            group = c.group.trim().ifEmpty { "Autres" },
            hasDischarge = c.hasDischarge ?: true,
        )
        viewModelScope.launch {
            repo.addStation(def)
            _candidate.value = null
            // Statistiques de la nouvelle station : calculées dès que le réseau le permet (Wi-Fi si économie activée).
            runCatching { Workers.computeStatsNow(getApplication(), app.prefs.current(), force = false) }
            onDone()
        }
    }
}
