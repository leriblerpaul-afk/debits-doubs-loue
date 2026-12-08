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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Contenu d'une tuile : null = en cours de chargement. */
data class Tile(val headline: String, val detail: String, val level: Int = 0)

data class DashboardState(
    val rivers: Tile? = null, val nappes: Tile? = null, val crues: Tile? = null, val pluie: Tile? = null,
    val update: fr.perso.debitsdoubsloue.data.UpdateInfo? = null,
    val qualite: Tile? = null,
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
        // tuiles calculées tout de suite depuis le cache, puis préchargement de toutes les rubriques en arrière-plan
        refresh()
        app.live.prefetchAll()
        val live = app.live.updated
        fun on(d: fr.perso.debitsdoubsloue.data.LiveRefresh.Domain, block: suspend () -> Unit) = viewModelScope.launch {
            live.map { it[d] }.distinctUntilChanged().drop(1).collect { block() }
        }
        on(fr.perso.debitsdoubsloue.data.LiveRefresh.Domain.RIVERS) { _state.update { it.copy(rivers = runCatching { rivers() }.getOrElse { t -> it.rivers }) } }
        on(fr.perso.debitsdoubsloue.data.LiveRefresh.Domain.NAPPES) { _state.update { it.copy(nappes = runCatching { nappes() }.getOrElse { t -> it.nappes }) } }
        on(fr.perso.debitsdoubsloue.data.LiveRefresh.Domain.CRUES) { _state.update { it.copy(crues = runCatching { crues() }.getOrElse { t -> it.crues }) } }
        viewModelScope.launch { app.prefs.update.collect { u -> _state.update { it.copy(update = u) } } }
        viewModelScope.launch { runCatching { app.updates.checkIfDue() } }
    }

    fun refresh() {
        viewModelScope.launch { _state.update { it.copy(rivers = runCatching { rivers() }.getOrElse { Tile("—", "Données indisponibles") }) } }
        viewModelScope.launch { _state.update { it.copy(nappes = runCatching { nappes() }.getOrElse { Tile("—", "Données indisponibles") }) } }
        viewModelScope.launch { _state.update { it.copy(crues = runCatching { crues() }.getOrElse { Tile("—", "Vigilance indisponible") }) } }
        viewModelScope.launch { _state.update { it.copy(pluie = runCatching { pluie() }.getOrElse { Tile("—", "Pluie indisponible") }) } }
        viewModelScope.launch { _state.update { it.copy(qualite = runCatching { qualite() }.getOrElse { Tile("—", "Liste des stations indisponible") }) } }
    }

    private suspend fun rivers(): Tile {
        val repo = app.repository
        var newest = 0L
        val list = repo.stations().map { st ->
            val s = repo.snapshot(st)
            listOfNotNull(s.q?.t, s.h?.t).maxOrNull()?.let { newest = maxOf(newest, it) }
            val stats = (repo.cachedStats(st.codeStation) as? StationStats.Discharge)?.stats
            Summaries.River(st.shortName, s.trend, s.q?.v, HydroRepository.refValues(stats, repo.official(st.codeStation)).module)
        }
        if (list.isEmpty()) return Tile("—", "Aucune station suivie")
        if (newest == 0L) return Tile("Pas encore de mesures", "Ouvrez la rubrique pour les télécharger")
        val r = Summaries.rivers(list)
        val top = r.topName?.let { n -> "Plus haute : $n, ${"%.1f".format(r.topRatio).replace('.', ',')} × le module" } ?: "Rapport au module : statistiques en cours de calcul"
        return Tile("${r.up} en hausse · ${r.down} en baisse", "$top\nDernière mesure ${age(newest)}", if (r.topRatio != null && r.topRatio > 3) 2 else 0)
    }

    /** « il y a 25 min », « il y a 3 h »… */
    private fun age(epochSec: Long): String {
        val m = (System.currentTimeMillis() / 1000 - epochSec) / 60
        return when { m < 1 -> "à l'instant"; m < 60 -> "il y a $m min"; m < 48 * 60 -> "il y a ${m / 60} h"; else -> "il y a ${m / 1440} j" }
    }

    private suspend fun nappes(): Tile {
        val repo = app.piezoRepository
        val snaps = repo.piezos().map { repo.snapshot(it) }
        if (snaps.isEmpty()) return Tile("—", "Aucun piézomètre suivi")
        if (snaps.all { it.latest == null }) return Tile("Pas encore de mesures", "Ouvrez la rubrique pour les télécharger")
        val n = Summaries.nappes(snaps.map { it.change7d }, snaps.map { it.cls?.label })
        return Tile(n.general.replaceFirstChar { it.uppercase() }, "${n.up} en hausse · ${n.down} en baisse sur 7 jours" + (n.dominant?.let { "\nSituation la plus fréquente : $it" } ?: ""))
    }

    private suspend fun crues(): Tile {
        val vc = app.vigicrues
        // vigilance la plus récente connue (préchargée), sinon dernier état retenu par les alertes
        val ours = vc.stations().map { it.tronconCode }.toSet()
        val levels = vc.cachedVigilance()?.second?.filterKeys { it in ours }?.values?.map { it.second }?.takeIf { it.isNotEmpty() }
            ?: vc.vigiStates().values.toList()
        val max = Summaries.vigiMax(levels)
        val name = when (max) { 2 -> "Jaune"; 3 -> "Orange"; 4 -> "Rouge"; else -> "Vert" }
        return Tile("Vigilance $name", if (levels.isEmpty()) "État pas encore connu" else "Couleur la plus élevée sur nos ${levels.size} tronçons", max)
    }

    /** Liste embarquée : aucun appel réseau. */
    private suspend fun qualite(): Tile = withContext(Dispatchers.Default) {
        val l = app.qualite.stations
        Tile(
            "${l.size} stations dans le bassin",
            "${l.count { it.pc != null }} physico-chimie · ${l.count { it.bio != null }} invertébrés · ${l.count { it.fish != null }} poissons\nNotes colorées par classe de qualité, espèces inventoriées",
        )
    }

    private suspend fun pluie(): Tile {
        val meteo = app.meteo
        val rings = withContext(Dispatchers.Default) { HydroLayers.load(app).basins.filter { it.level == 0 }.flatMap { it.rings } }
        val past = runCatching { meteo.radar()?.let { meteo.radarCumul(it, 24) }?.let { Summaries.rainOver(it.grid, rings) } }.getOrNull()
        val future = if (app.secrets.hasKey.value) runCatching { meteo.forecastCumul(24, "AUTO")?.let { Summaries.rainOver(it.grid, rings) } }.getOrNull() else null
        fun mm(r: Summaries.Rain?) = r?.let { "%.1f mm".format(it.mean).replace('.', ',') } ?: "—"
        return Tile(
            "Tombé 24 h : ${mm(past)}",
            "Prévu 24 h : " + (if (app.secrets.hasKey.value) mm(future) else "clé Météo-France à saisir dans Pluie") +
                (past?.let { "\nMaximum local tombé : ${"%.0f".format(it.max)} mm" } ?: ""),
            if ((future?.mean ?: 0.0) >= 30 || (past?.mean ?: 0.0) >= 30) 2 else 0,
        )
    }
}
