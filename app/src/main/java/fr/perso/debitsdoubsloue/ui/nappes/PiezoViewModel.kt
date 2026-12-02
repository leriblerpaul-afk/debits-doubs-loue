package fr.perso.debitsdoubsloue.ui.nappes

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.PiezoSnapshot
import fr.perso.debitsdoubsloue.data.local.PiezoSeuilsEntity
import fr.perso.debitsdoubsloue.data.model.PiezoDef
import fr.perso.debitsdoubsloue.data.remote.PiezoStationDto
import fr.perso.debitsdoubsloue.stats.DailyValue
import fr.perso.debitsdoubsloue.stats.NappeClass
import fr.perso.debitsdoubsloue.stats.PiezoStats
import fr.perso.debitsdoubsloue.stats.PiezoStatsResult
import fr.perso.debitsdoubsloue.util.Time
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

enum class ChronRange(val label: String) { TR("30 j (horaire)"), Y1("1 an"), Y5("5 ans"), ALL("Tout") }

data class MonthIps(val month: YearMonth, val z: Double?) {
    val cls: NappeClass? get() = z?.let { NappeClass.fromZ(it) }
}

data class PiezoUiState(
    val snapshot: PiezoSnapshot? = null,
    val stats: PiezoStatsResult? = null,
    val daily: List<DailyValue> = emptyList(),
    val years: List<Int> = emptyList(),
    val selectedYears: Set<Int> = emptySet(),
    val monthlyIps: List<MonthIps> = emptyList(),
    /** Comparaison à la même date : année → écart (m) entre maintenant et cette année-là. */
    val comparisons: List<Pair<Int, Double>> = emptyList(),
    val loading: String? = null,
    val error: String? = null,
    val range: ChronRange = ChronRange.Y1,
    val realtime: List<fr.perso.debitsdoubsloue.data.Point> = emptyList(),
)

class PiezoViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    private val repo = application.app.piezoRepository
    private val id: String = handle.get<String>("id").orEmpty()
    val def: PiezoDef = runBlocking { repo.piezo(id) } ?: PiezoDef(id, id, id, null, null, id, "—")

    private val _state = MutableStateFlow(PiezoUiState())
    /** Vrai dès que l'utilisateur a choisi lui-même les années affichées. */
    private var userPickedYears = false
    val state: StateFlow<PiezoUiState> = _state.asStateFlow()
    private val _info = MutableStateFlow<PiezoStationDto?>(null)
    val info: StateFlow<PiezoStationDto?> = _info.asStateFlow()
    private val _seuils = MutableStateFlow<PiezoSeuilsEntity?>(null)
    val seuils: StateFlow<PiezoSeuilsEntity?> = _seuils.asStateFlow()

    init {
        viewModelScope.launch {
            load()
            val full = repo.hasFullChronicle(id)
            if (!full) _state.update { it.copy(loading = "Téléchargement de tout l'historique du piézomètre (une seule fois, environ 50 à 100 Ko)…") }
            val err = runCatching { repo.refresh(def, allowFull = true) }.exceptionOrNull()
            _state.update { it.copy(loading = null, error = err?.let { "Hors connexion : données en mémoire uniquement." }) }
            load()
        }
        viewModelScope.launch { runCatching { repo.stationInfo(id) }.onSuccess { _info.value = it } }
        viewModelScope.launch { repo.observeSeuils(id).collect { _seuils.value = it } }
    }

    private suspend fun load() {
        val snap = repo.snapshot(def)
        val stats = repo.stats(id)
        val days = repo.days(id)
        val daily = days.map { DailyValue(it.date, it.level) }
        val years = daily.map { it.date.year }.distinct().sortedDescending()
        val today = LocalDate.now(Time.PARIS)
        val (ips, comps) = withContext(Dispatchers.Default) {
            val means = PiezoStats.monthlyMeans(daily)
            val last = YearMonth.from(today)
            val ips = (24 downTo 1).map { back ->
                val ym = last.minusMonths(back.toLong())
                MonthIps(ym, means[ym.year to ym.monthValue]?.let { PiezoStats.ipsZ(it, stats?.monthly?.get(ym.monthValue - 1)) })
            }
            val current = snap.latest?.level
            val refYears = listOfNotNull(today.year - 1, 2003.takeIf { it in years }, stats?.recordMin?.year, 2022.takeIf { it in years }, 2018.takeIf { it in years })
                .distinct().filter { it != today.year }
            val comps = if (current == null) emptyList() else refYears.mapNotNull { y ->
                runCatching { today.withYear(y) }.getOrNull()?.let { d -> PiezoStats.valueAt(daily, d)?.let { y to (current - it) } }
            }
            ips to comps
        }
        val default = if (userPickedYears) _state.value.selectedYears else
            listOfNotNull(today.year, today.year - 1, 2003.takeIf { it in years }, stats?.recordMin?.year)
                .filter { it in years }.toSet()
        _state.update {
            it.copy(
                snapshot = snap, stats = stats, daily = daily, years = years, selectedYears = default,
                monthlyIps = ips, comparisons = comps,
                realtime = repo.realtime(id, System.currentTimeMillis() / 1000 - 30 * 86400L)
                    .map { p -> fr.perso.debitsdoubsloue.data.Point(p.t, p.level) },
            )
        }
    }

    fun toggleYear(y: Int) = _state.update {
        userPickedYears = true
        it.copy(selectedYears = if (y in it.selectedYears) it.selectedYears - y else it.selectedYears + y)
    }

    fun setRange(r: ChronRange) = _state.update { it.copy(range = r) }

    fun saveSeuils(s: PiezoSeuilsEntity) = viewModelScope.launch { repo.saveSeuils(s) }
}
