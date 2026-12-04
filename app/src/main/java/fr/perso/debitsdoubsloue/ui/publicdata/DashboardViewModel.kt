package fr.perso.debitsdoubsloue.ui.publicdata

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.HydroRepository
import fr.perso.debitsdoubsloue.data.StationStats
import fr.perso.debitsdoubsloue.data.snapshot
import fr.perso.debitsdoubsloue.meteo.HydroLayers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Contenu d'une tuile : null = en cours de chargement. */
data class Tile(val headline: String, val detail: String, val level: Int = 0)

data class DashboardState(
    val rivers: Tile? = null, val nappes: Tile? = null, val crues: Tile? = null, val pluie: Tile? = null,
    val update: fr.perso.debitsdoubsloue.data.UpdateInfo? = null,
)

/**
 * Tableau de bord : lit les caches existants (base locale des mesures, nappes, état de vigilance retenu par
 * les alertes) ; seule la pluie interroge le relais radar (quelques dizaines de Ko, cache 4 min) et,
 * si une clé Météo-France est saisie, le cumul prévu (une grille, mise en cache).
 */
class DashboardViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state

    init {
        refresh()
        viewModelScope.launch { app.prefs.update.collect { u -> _state.update { it.copy(update = u) } } }
        viewModelScope.launch { runCatching { app.updates.checkIfDue() } }
    }

    fun refresh() {
        viewModelScope.launch { _state.update { it.copy(rivers = runCatching { rivers() }.getOrElse { Tile("—", "Données indisponibles") }) } }
        viewModelScope.launch { _state.update { it.copy(nappes = runCatching { nappes() }.getOrElse { Tile("—", "Données indisponibles") }) } }
        viewModelScope.launch { _state.update { it.copy(crues = runCatching { crues() }.getOrElse { Tile("—", "Vigilance indisponible") }) } }
        viewModelScope.launch { _state.update { it.copy(pluie = runCatching { pluie() }.getOrElse { Tile("—", "Pluie indisponible") }) } }
    }

    private suspend fun rivers(): Tile {
        val repo = app.repository
        val list = repo.stations().map { st ->
            val s = repo.snapshot(st)
            val stats = (repo.cachedStats(st.codeStation) as? StationStats.Discharge)?.stats
            Summaries.River(st.label, s.trend, s.q?.v, HydroRepository.refValues(stats, repo.official(st.codeStation)).module)
        }
        if (list.isEmpty()) return Tile("—", "Aucune station suivie")
        val r = Summaries.rivers(list)
        val top = r.topName?.let { n -> "Plus haute : $n, ${"%.1f".format(r.topRatio).replace('.', ',')} × le module" } ?: "Rapport au module : statistiques en cours de calcul"
        return Tile("${r.up} en hausse · ${r.down} en baisse", top, if (r.topRatio != null && r.topRatio > 3) 2 else 0)
    }

    private suspend fun nappes(): Tile {
        val repo = app.piezoRepository
        val snaps = repo.piezos().map { repo.snapshot(it) }
        if (snaps.isEmpty()) return Tile("—", "Aucun piézomètre suivi")
        val n = Summaries.nappes(snaps.map { it.change7d }, snaps.map { it.cls?.label })
        return Tile(n.general.replaceFirstChar { it.uppercase() }, "${n.up} en hausse · ${n.down} en baisse sur 7 jours" + (n.dominant?.let { "\nSituation la plus fréquente : $it" } ?: ""))
    }

    private suspend fun crues(): Tile {
        val vc = app.vigicrues
        val levels = vc.vigiStates().values.ifEmpty {
            // pas encore d'état retenu : vigilance VigiCrues (en cache 5 min) pour nos tronçons
            val ours = vc.stations().map { it.tronconCode }.toSet()
            vc.vigilance()?.second?.filterKeys { it in ours }?.values?.map { it.second } ?: emptyList()
        }
        val max = Summaries.vigiMax(levels)
        val name = when (max) { 2 -> "Jaune"; 3 -> "Orange"; 4 -> "Rouge"; else -> "Vert" }
        return Tile("Vigilance $name", if (levels.isEmpty()) "État pas encore connu" else "Couleur la plus élevée sur nos ${levels.size} tronçons", max)
    }

    private suspend fun pluie(): Tile {
        val meteo = app.meteo
        val rings = withContext(Dispatchers.Default) { HydroLayers.load(app).basins.filter { it.level == 0 }.flatMap { it.rings } }
        val past = runCatching { meteo.radar()?.let { meteo.radarCumul(it, 24) }?.let { Summaries.rainOver(it.grid, rings) } }.getOrNull()
        val future = if (app.secrets.hasKey.value) runCatching { meteo.forecastCumul(24, "AUTO")?.let { Summaries.rainOver(it.grid, rings) } }.getOrNull() else null
        fun mm(r: Summaries.Rain?) = r?.let { "%.1f mm".format(it.mean).replace('.', ',') } ?: "—"
        return Tile(
            "Tombé 24 h : ${mm(past)}",
            "Prévu 24 h : " + if (app.secrets.hasKey.value) mm(future) else "clé Météo-France à saisir dans Pluie" +
                (past?.let { "\nMaximum local tombé : ${"%.0f".format(it.max)} mm" } ?: ""),
            if ((future?.mean ?: 0.0) >= 30 || (past?.mean ?: 0.0) >= 30) 2 else 0,
        )
    }
}
