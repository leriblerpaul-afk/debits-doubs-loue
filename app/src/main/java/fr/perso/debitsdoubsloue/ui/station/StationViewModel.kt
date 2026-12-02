package fr.perso.debitsdoubsloue.ui.station

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.ElabPoint
import fr.perso.debitsdoubsloue.data.HydroRepository
import fr.perso.debitsdoubsloue.data.Point
import fr.perso.debitsdoubsloue.data.Snapshot
import fr.perso.debitsdoubsloue.data.StationStats
import fr.perso.debitsdoubsloue.data.local.OfficialEntity
import fr.perso.debitsdoubsloue.data.model.StationDef
import fr.perso.debitsdoubsloue.data.remote.StationDto
import fr.perso.debitsdoubsloue.data.snapshot
import fr.perso.debitsdoubsloue.stats.HydroStats
import fr.perso.debitsdoubsloue.stats.Situation
import fr.perso.debitsdoubsloue.util.Time
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class DirectRange(val label: String, val hours: Long?) {
    H24("24 h", 24), D3("3 j", 72), D7("7 j", 168), D30("30 j", 720), ALL("Archive", null)
}

/** Grandeurs élaborées proposées dans l'onglet Historique. */
enum class ElabKind(val code: String, val label: String, val isDischarge: Boolean, val monthly: Boolean) {
    QmnJ("QmnJ", "Débit moyen journalier", true, false),
    QmM("QmM", "Débit moyen mensuel", true, true),
    QIXnJ("QIXnJ", "Débit instantané max journalier", true, false),
    QINnJ("QINnJ", "Débit instantané min journalier", true, false),
    QIXM("QIXM", "Débit instantané max mensuel", true, true),
    HIXnJ("HIXnJ", "Hauteur instantanée max journalière", false, false),
    HIXM("HIXM", "Hauteur instantanée max mensuelle", false, true),
}

data class DirectState(
    val grandeur: String = "Q",
    val range: DirectRange = DirectRange.D3,
    val points: List<Point> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val archiveSince: Long? = null,
)

data class HistoryState(
    val kind: ElabKind? = null,
    val from: LocalDate = LocalDate.now(Time.PARIS).withDayOfYear(1),
    val to: LocalDate = LocalDate.now(Time.PARIS),
    val bounds: Pair<LocalDate, LocalDate>? = null,
    val points: List<ElabPoint> = emptyList(),
    val loading: String? = null,
    val error: String? = null,
)

data class StatsState(
    val stats: StationStats? = null,
    val situation: Situation? = null,
    val official: OfficialEntity? = null,
    val loading: String? = null,
    val error: String? = null,
)

class StationViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    private val repo = application.app.repository
    private val code: String = handle.get<String>("code").orEmpty()

    /** Lecture locale très courte (base de données) : la station est nécessaire dès la construction. */
    val station = runBlocking { repo.station(code) }
        ?: StationDef(code, code, code, code, "—", hasDischarge = true)

    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    val snapshot: StateFlow<Snapshot?> = _snapshot.asStateFlow()
    private val _info = MutableStateFlow<StationDto?>(null)
    val info: StateFlow<StationDto?> = _info.asStateFlow()
    private val _direct = MutableStateFlow(DirectState(grandeur = if (station.hasDischarge) "Q" else "H"))
    val direct: StateFlow<DirectState> = _direct.asStateFlow()
    private val _history = MutableStateFlow(HistoryState())
    val history: StateFlow<HistoryState> = _history.asStateFlow()
    private val _stats = MutableStateFlow(StatsState())
    val stats: StateFlow<StatsState> = _stats.asStateFlow()

    val elabKinds: List<ElabKind> = ElabKind.entries.filter { station.hasDischarge || !it.isDischarge }

    private var directJob: Job? = null
    private var autoSwitchedToH = false
    private var historyJob: Job? = null

    init {
        viewModelScope.launch {
            _snapshot.value = repo.snapshot(station)
            runCatching { repo.refreshStation(station) }
            _snapshot.value = repo.snapshot(station)
        }
        viewModelScope.launch { runCatching { repo.stationInfo(station.codeStation) }.onSuccess { _info.value = it } }
        viewModelScope.launch {
            repo.observeOfficial(station.codeStation).collect { o ->
                _stats.update { it.copy(official = o) }
                _snapshot.value = repo.snapshot(station)
            }
        }
        viewModelScope.launch {
            val cached = repo.cachedStats(station.codeStation)
            if (cached != null) {
                _stats.update { it.copy(stats = cached) }
                computeSituation(cached)
            }
        }
        loadDirect()
    }

    // ---------------------------------------------------------------- Direct

    fun setDirectGrandeur(g: String) { _direct.update { it.copy(grandeur = g) }; loadDirect() }
    fun setDirectRange(r: DirectRange) { _direct.update { it.copy(range = r) }; loadDirect() }

    private fun loadDirect() {
        directJob?.cancel()
        directJob = viewModelScope.launch {
            val s = _direct.value
            val now = System.currentTimeMillis() / 1000
            val from = s.range.hours?.let { now - it * 3600 }
            _direct.update { it.copy(loading = true, error = null) }
            suspend fun read() = if (from == null) repo.allSeries(station.codeStation, s.grandeur)
            else repo.series(station.codeStation, s.grandeur, from)
            _direct.update { it.copy(points = read()) }
            val err = runCatching {
                repo.refreshRealtime(station.codeStation, s.grandeur, from ?: (now - 30 * 86400L))
            }.exceptionOrNull()
            _direct.update {
                it.copy(
                    points = read(),
                    loading = false,
                    archiveSince = repo.oldestArchived(station.codeStation, s.grandeur),
                    error = err?.let { "Hors connexion : données en mémoire uniquement." },
                )
            }
            // Pas de débit temps réel publié en ce moment : on bascule une fois sur la hauteur.
            if (err == null && s.grandeur == "Q" && _direct.value.points.isEmpty() && !autoSwitchedToH) {
                autoSwitchedToH = true
                setDirectGrandeur("H")
            }
        }
    }

    // ---------------------------------------------------------------- Historique

    fun openHistory() { if (_history.value.kind == null) selectKind(elabKinds.first()) }

    fun selectKind(k: ElabKind) {
        val today = LocalDate.now(Time.PARIS)
        _history.update {
            it.copy(
                kind = k,
                from = if (k.monthly) LocalDate.of(1900, 1, 1) else it.from,
                to = if (k.monthly) today else it.to,
            )
        }
        loadHistory(download = true)
    }

    fun setHistoryRange(from: LocalDate, to: LocalDate) {
        _history.update { it.copy(from = minOf(from, to), to = maxOf(from, to)) }
        loadHistory(download = false)
    }

    fun setWholeChronicle() {
        _history.update { it.copy(from = it.bounds?.first ?: LocalDate.of(1900, 1, 1), to = it.bounds?.second ?: LocalDate.now()) }
        loadHistory(download = false)
    }

    private fun loadHistory(download: Boolean) {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            val k = _history.value.kind ?: return@launch
            var err: Throwable? = null
            if (download) {
                val first = repo.elabBounds(station.codeStation, k.code) == null
                _history.update {
                    it.copy(
                        loading = if (first) "Téléchargement de toute la chronique ${k.code} (une seule fois, quelques secondes à une minute)…" else "Mise à jour…",
                        error = null,
                    )
                }
                err = runCatching { repo.ensureElab(station, k.code) }.exceptionOrNull()
            }
            val bounds = repo.elabBounds(station.codeStation, k.code)
            val h = _history.value
            val pts = repo.elab(station.codeStation, k.code, h.from, h.to)
            _history.update {
                it.copy(
                    bounds = bounds,
                    points = pts,
                    loading = null,
                    error = when {
                        err != null && bounds == null -> "Impossible de télécharger la chronique (connexion ?)."
                        err != null -> "Hors connexion : données en mémoire."
                        bounds == null -> "Aucune donnée ${k.code} pour cette station."
                        else -> null
                    },
                )
            }
        }
    }

    // ---------------------------------------------------------------- Statistiques

    fun loadStats(force: Boolean = false) {
        if (_stats.value.loading != null) return
        viewModelScope.launch {
            val first = _stats.value.stats == null
            _stats.update {
                it.copy(
                    loading = if (first || force) "Téléchargement de la chronique complète et calcul des statistiques…" else "Vérification…",
                    error = null,
                )
            }
            val res = runCatching { repo.stats(station, force) }
            res.onSuccess { s ->
                _snapshot.value = repo.snapshot(station)
                _stats.update { it.copy(stats = s, loading = null) }
                computeSituation(s)
            }.onFailure {
                _stats.update { it.copy(loading = null, error = "Calcul impossible : vérifiez la connexion puis réessayez.") }
            }
        }
    }

    private suspend fun computeSituation(s: StationStats) {
        val d = s as? StationStats.Discharge ?: return
        val q = repo.series(station.codeStation, "Q", System.currentTimeMillis() / 1000 - 30 * 86400).lastOrNull() ?: return
        val official = repo.official(station.codeStation)
        val module = official?.module ?: d.stats.module
        val daily = repo.dailyValues(station.codeStation, "QmnJ")
        if (daily.isEmpty()) return
        val sit = withContext(Dispatchers.Default) {
            HydroStats.situation(daily, q.v, LocalDate.now(Time.PARIS), module)
        }
        _stats.update { it.copy(situation = sit) }
    }

    fun saveOfficial(o: OfficialEntity) = viewModelScope.launch { repo.saveOfficial(o) }

    fun refValues() = HydroRepository.refValues((stats.value.stats as? StationStats.Discharge)?.stats, stats.value.official)
}
