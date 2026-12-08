package fr.perso.debitsdoubsloue.ui.pluie

import android.app.Application
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Settings
import fr.perso.debitsdoubsloue.data.snapshot
import fr.perso.debitsdoubsloue.meteo.Frame
import fr.perso.debitsdoubsloue.meteo.Grid
import fr.perso.debitsdoubsloue.meteo.HydroLayers
import fr.perso.debitsdoubsloue.meteo.MeteoRepository
import fr.perso.debitsdoubsloue.meteo.MfError
import fr.perso.debitsdoubsloue.meteo.Model
import fr.perso.debitsdoubsloue.meteo.PrecipColors
import fr.perso.debitsdoubsloue.meteo.Vigilance
import fr.perso.debitsdoubsloue.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.math.abs

enum class RainMode { INTENSITY, CUMUL }

/** Comme runCatching, mais laisse passer les annulations de coroutines (ce ne sont pas des erreurs). */
private inline fun <T> safe(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

data class CumulChoice(val hours: Int, val past: Boolean) {
    val label get() = (if (past) "Tombé " else "Prévu ") + "$hours h"
}

val CUMUL_PRESETS = listOf(CumulChoice(24, true), CumulChoice(72, true), CumulChoice(6, false), CumulChoice(24, false), CumulChoice(48, false))

/** Résultat affiché : grille en mm/h (intensité) ou mm (cumul). */
data class Shown(val grid: Grid, val cumul: Boolean, val bitmapKey: String)

data class PointInfo(
    val lon: Double,
    val lat: Double,
    val value: Float?,
    /** Barres : (image, mm sur le pas de l'image). */
    val bars: List<Pair<Frame, Float?>>,
    val observed: Float?,
    val forecast: Float?,
)

data class PluieUi(
    val mode: RainMode = RainMode.INTENSITY,
    val source: String = "AUTO",
    val cumul: CumulChoice = CumulChoice(24, false),
    val frames: List<Frame> = emptyList(),
    val nowIndex: Int = 0,
    val index: Int = 0,
    val playing: Boolean = false,
    val speed: Float = 1f,
    val shown: Shown? = null,
    val cumulLabel: String? = null,
    val loaded: Int = 0,
    val message: String? = null,
    val busy: Boolean = false,
    val runs: String = "",
    val vigilance: List<Vigilance> = emptyList(),
    val point: PointInfo? = null,
)

class PluieViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val meteo = app.meteo
    val layers: HydroLayers = HydroLayers.load(application)
    val hasKey: StateFlow<Boolean> = app.secrets.hasKey
    val settings: StateFlow<Settings> = app.prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    private val _stations = MutableStateFlow<List<MapStation>>(emptyList())
    val stations: StateFlow<List<MapStation>> = _stations.asStateFlow()
    private val _ui = MutableStateFlow(PluieUi())
    val ui: StateFlow<PluieUi> = _ui.asStateFlow()

    private val grids = HashMap<String, Grid>()
    private val bitmaps = LruCache<String, ImageBitmap>(140)
    private var radar: MeteoRepository.RadarData? = null
    private var loaderJob: Job? = null
    private var playJob: Job? = null
    private var cumulJob: Job? = null

    init {
        viewModelScope.launch { app.prefs.markRainOpened() }
        viewModelScope.launch {
            settings.map { it.rainSource }.distinctUntilChanged().collect { s -> if (_ui.value.frames.isEmpty()) _ui.update { it.copy(source = s) } }
        }
        viewModelScope.launch { hasKey.collect { reload() } }
        viewModelScope.launch { loadStations() }
        viewModelScope.launch { settings.map { it.rainOpacity }.distinctUntilChanged().collect { bitmaps.evictAll(); refreshShown() } }
    }

    private suspend fun loadStations() {
        val repo = app.repository
        // toutes les stations en parallèle (coordonnées en cache après la première fois)
        val list = kotlinx.coroutines.coroutineScope {
            repo.stations().map { st ->
                async {
                    val info = runCatching { repo.stationInfo(st.codeStation) }.getOrNull() ?: return@async null
                    val lat = info.latitude ?: return@async null
                    val lon = info.longitude ?: return@async null
                    val snap = runCatching { repo.snapshot(st) }.getOrNull()
                    val label = snap?.q?.let { "${Format.discharge(it.v)} m³/s" } ?: snap?.h?.let { "${Format.height(it.v)} m" }
                    MapStation(st.codeStation, st.shortName, lat, lon, label)
                }
            }.awaitAll().filterNotNull()
        }
        _stations.value = list
    }

    // ---------------------------------------------------------------- chargement de la frise

    fun reload() {
        loaderJob?.cancel()
        loaderJob = viewModelScope.launch {
            _ui.update { it.copy(busy = true, message = null) }
            val now = Instant.now()
            radar = safe { meteo.radar() }.getOrNull()
            val past = radar?.let { r ->
                r.q15.ends.indices.filter { r.q15.counts[it] > 0 }.map { i ->
                    Frame(Instant.ofEpochSecond(r.q15.ends[i]), 15, "Radar", radarIndex = i)
                }
            }.orEmpty()
            var msg: String? = if (radar == null) "Radar indisponible pour l'instant (relais en cours de démarrage ?)" else null
            // le radar s'affiche tout de suite ; les prévisions (plus lentes) s'ajoutent ensuite à la frise
            if (past.isNotEmpty()) {
                val i0 = past.size - 1
                _ui.update { it.copy(frames = past, nowIndex = i0, index = i0, loaded = 0, message = msg, busy = hasKey.value) }
                refreshShown()
            }
            val future = if (hasKey.value) safe { meteo.futureFrames(_ui.value.source, now) }
                .onFailure { msg = errorText(it) }.getOrDefault(emptyList()) else emptyList()
            if (!hasKey.value) msg = null
            val frames = past + future
            val nowIdx = (past.size - 1).coerceAtLeast(0).let { if (past.isEmpty()) 0 else it }
            // on garde l'image que l'utilisateur regarde peut-être déjà
            _ui.update { it.copy(frames = frames, nowIndex = nowIdx, index = it.index.takeIf { i -> i in frames.indices && past.isNotEmpty() } ?: nowIdx, message = msg, busy = false, runs = runsText()) }
            if (hasKey.value) launch { safe { meteo.vigilance() }.onSuccess { v -> _ui.update { it.copy(vigilance = v) } } }
            refreshShown()
            // Chargement progressif : du plus proche de « maintenant » au plus lointain
            val order = frames.indices.sortedBy { abs(it - nowIdx) + if (it < nowIdx) 0.5 else 0.0 }
            var loaded = 0
            for (i in order) {
                if (!isActive) break
                if (gridFor(frames[i]) != null) loaded++
                _ui.update { it.copy(loaded = loaded) }
                if (i == _ui.value.index) refreshShown()
            }
            _ui.update { it.copy(runs = runsText()) }
        }
    }

    private fun runsText(): String {
        val parts = ArrayList<String>()
        radar?.let { r -> r.q15.ends.lastOrNull()?.let { parts += "Radar ${fr.perso.debitsdoubsloue.util.Time.paris(it).format(fr.perso.debitsdoubsloue.util.Time.hourFmt)}" } }
        _ui.value.frames.mapNotNull { f -> f.model?.let { it to f.run } }.distinct().forEach { (m, run) ->
            parts += "${m.label} run ${run?.let { fr.perso.debitsdoubsloue.util.Time.paris(it.epochSecond).format(fr.perso.debitsdoubsloue.util.Time.hourFmt) }}"
        }
        return parts.joinToString(" · ") + if (parts.isNotEmpty()) " (heure de Paris)" else ""
    }

    private fun errorText(t: Throwable): String = when (t) {
        is MfError -> t.message ?: "Erreur Météo-France"
        else -> "Prévisions indisponibles : ${t.message}"
    }

    /** Grille de l'image (mm sur le pas de temps), en cache mémoire. */
    private suspend fun gridFor(f: Frame): Grid? {
        grids[f.key]?.let { return it }
        val g = if (f.radarIndex != null) radar?.q15?.grids?.getOrNull(f.radarIndex)
        else safe { meteo.modelGrid(f.model!!, f.run!!, f.window!!, f.end) }
            .onFailure { e -> if (e is MfError.InvalidKey || e is MfError.Quota) _ui.update { it.copy(message = errorText(e)) } }
            .getOrNull()
        if (g != null) grids[f.key] = g
        return g
    }

    // ---------------------------------------------------------------- affichage

    private fun bitmap(g: Grid, cumul: Boolean, key: String): ImageBitmap = bitmaps.get(key) ?: run {
        val px = PrecipColors.colorize(g, cumul, settings.value.rainOpacity)
        Bitmap.createBitmap(px, g.width, g.height, Bitmap.Config.ARGB_8888).asImageBitmap().also { bitmaps.put(key, it) }
    }

    fun bitmapFor(s: Shown): ImageBitmap? = bitmaps.get(s.bitmapKey)

    private fun refreshShown() {
        val u = _ui.value
        if (u.mode == RainMode.CUMUL) { computeCumul(); return }
        val f = u.frames.getOrNull(u.index) ?: run { _ui.update { it.copy(shown = null) }; return }
        viewModelScope.launch {
            val g = gridFor(f) ?: return@launch
            val perHour = 60f / f.durationMin
            val key = "I|${f.key}|${settings.value.rainOpacity}"
            val shown = withContext(Dispatchers.Default) {
                val gh = g.map { if (it.isNaN()) it else it * perHour }
                bitmap(gh, false, key); Shown(gh, false, key)
            }
            if (_ui.value.frames.getOrNull(_ui.value.index)?.key == f.key) _ui.update { it.copy(shown = shown) }
        }
    }

    private fun computeCumul() {
        cumulJob?.cancel()
        cumulJob = viewModelScope.launch {
            val c = _ui.value.cumul
            _ui.update { it.copy(busy = true, message = null) }
            val res = safe {
                if (c.past) radar?.let { meteo.radarCumul(it, c.hours) }
                else if (c.hours <= 6 && _ui.value.source == "AUTO") sumFrames(c.hours)
                else meteo.forecastCumul(c.hours, _ui.value.source)
            }
            res.onSuccess { cu ->
                if (cu == null) {
                    _ui.update { it.copy(shown = null, busy = false, cumulLabel = null, message = if (c.past) "Pas encore assez de données radar." else "Cumul indisponible pour ce run.") }
                } else {
                    val key = "C|${c}|${cu.end}|${_ui.value.source}|${settings.value.rainOpacity}"
                    val shown = withContext(Dispatchers.Default) { bitmap(cu.grid, true, key); Shown(cu.grid, true, key) }
                    val fmt = fr.perso.debitsdoubsloue.util.Time
                    _ui.update {
                        it.copy(
                            shown = shown, busy = false,
                            cumulLabel = "${c.label} : du ${fmt.shortDateTime(cu.start.epochSecond)} au ${fmt.shortDateTime(cu.end.epochSecond)} · ${cu.label.substringBefore(" – run")}" +
                                if (cu.label.contains("incomplet")) "\nLe relais radar construit son historique depuis peu : le cumul ne couvre que la période indiquée." else "",
                        )
                    }
                }
            }.onFailure { e -> _ui.update { it.copy(busy = false, message = errorText(e)) } }
        }
    }

    /** Cumul prévu court (≤ 6 h) en sommant les images AROME-PI / AROME de la frise. */
    private suspend fun sumFrames(hours: Int): MeteoRepository.Cumul? {
        val now = Instant.now()
        val end = now.plusSeconds(hours * 3600L)
        val fr = _ui.value.frames.filter { !it.past && it.end > now && it.end <= end.plusSeconds(1800) }
        if (fr.isEmpty()) return null
        val gs = fr.mapNotNull { gridFor(it) }
        if (gs.size != fr.size) return null
        val sum = Grid.sum(gs.map { g -> g.map { if (it.isNaN()) 0f else it } }) ?: return null
        return MeteoRepository.Cumul(sum, fr.first().end.minusSeconds(fr.first().durationMin * 60L), fr.last().end, fr.first().source)
    }

    // ---------------------------------------------------------------- actions

    fun setMode(m: RainMode) { _ui.update { it.copy(mode = m, playing = false, point = null) }; playJob?.cancel(); refreshShown() }
    fun setCumul(c: CumulChoice) { _ui.update { it.copy(cumul = c, mode = RainMode.CUMUL, point = null) }; refreshShown() }
    fun setSource(s: String) { _ui.update { it.copy(source = s, point = null) }; grids.clear(); reload() }
    fun setIndex(i: Int) { _ui.update { it.copy(index = i.coerceIn(0, (it.frames.size - 1).coerceAtLeast(0))) }; refreshShown(); _ui.value.point?.let { tap(it.lon, it.lat) } }
    fun setSpeed(s: Float) = _ui.update { it.copy(speed = s) }

    fun togglePlay() {
        if (_ui.value.playing) { _ui.update { it.copy(playing = false) }; playJob?.cancel(); return }
        _ui.update { it.copy(playing = true, mode = RainMode.INTENSITY) }
        playJob = viewModelScope.launch {
            while (isActive && _ui.value.playing) {
                delay((700 / _ui.value.speed).toLong())
                val u = _ui.value
                if (u.frames.isEmpty()) continue
                // passe à l'image suivante déjà chargée (sans attendre le réseau)
                var next = (u.index + 1) % u.frames.size
                var guard = 0
                while (grids[u.frames[next].key] == null && guard++ < u.frames.size) next = (next + 1) % u.frames.size
                setIndex(next)
            }
        }
    }

    fun tap(lon: Double, lat: Double) {
        val u = _ui.value
        val bars = u.frames.map { f -> f to grids[f.key]?.valueAt(lon, lat) }
        val now = Instant.now()
        val observed = bars.filter { it.first.past }.mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.sum()
        val forecast = bars.filter { !it.first.past && it.first.end.isBefore(now.plusSeconds(48 * 3600)) }.mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.sum()
        _ui.update { it.copy(point = PointInfo(lon, lat, u.shown?.grid?.valueAt(lon, lat), bars, observed, forecast)) }
    }

    fun closePoint() = _ui.update { it.copy(point = null) }

    fun toggleLayer(l: String) = viewModelScope.launch {
        val cur = settings.value.layers
        app.prefs.setLayers(if (l in cur) cur - l else cur + l)
    }

    fun setBase(b: String) = viewModelScope.launch { app.prefs.setBaseLayer(b) }

    fun resolutionText(): String {
        val models = _ui.value.frames.mapNotNull { it.model }.distinct()
        return (listOf("radar ≈ 1 km") + models.map { "${it.label} ${it.resolution}" }).joinToString(" · ")
    }

}
