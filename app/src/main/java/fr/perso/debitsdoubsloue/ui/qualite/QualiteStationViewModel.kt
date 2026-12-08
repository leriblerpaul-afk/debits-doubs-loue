package fr.perso.debitsdoubsloue.ui.qualite

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.qualite.FishOp
import fr.perso.debitsdoubsloue.qualite.QStation
import fr.perso.debitsdoubsloue.qualite.Synthese
import fr.perso.debitsdoubsloue.qualite.TaxaData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class QTab(val label: String) { PC("Physico-chimie"), BIO("Invertébrés"), FISH("Poissons") }

data class QStationUi(
    val station: QStation? = null,
    val tab: QTab = QTab.PC,
    val pc: Synthese.PcSummary? = null,
    val bio: List<Synthese.BioRow>? = null,
    val fish: List<FishOp>? = null,
    val loading: Set<QTab> = emptySet(),
    val error: String? = null,
    val updatedAt: Long? = null,
    val expanded: String? = null,
    val bioDate: String? = null,
    val taxa: TaxaData? = null,
    val taxaLoading: Boolean = false,
    val fishOp: FishOp? = null,
    val species: TaxaData? = null,
    val speciesLoading: Boolean = false,
)

/**
 * Fiche d'une station qualité. Rapidité : affiche d'abord ce qui est déjà sur le téléphone, puis complète
 * en parallèle (physico-chimie, invertébrés, poissons) ; chaque partie s'affiche dès qu'elle arrive.
 */
class QualiteStationViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    private val repo = application.app.qualite
    private val code: String = handle["code"] ?: ""
    private val _ui = MutableStateFlow(QStationUi())
    val ui: StateFlow<QStationUi> = _ui

    init {
        viewModelScope.launch {
            val s = withContext(Dispatchers.Default) { repo.station(code) } ?: return@launch
            val first = when { s.pc != null -> QTab.PC; s.bio != null -> QTab.BIO; else -> QTab.FISH }
            _ui.update { it.copy(station = s, tab = first) }
            showCached()
            refresh(force = false)
        }
    }

    private suspend fun showCached() {
        val (pc, bio, fish) = withContext(Dispatchers.Default) {
            Triple(repo.cachedPc(code)?.let { Synthese.pc(it.values) }, repo.cachedBio(code)?.let { Synthese.bio(it.values) }, repo.cachedFish(code)?.ops)
        }
        _ui.update { it.copy(pc = pc ?: it.pc, bio = bio ?: it.bio, fish = fish ?: it.fish) }
        selectDefaults()
    }

    fun refresh(force: Boolean = true) {
        val s = _ui.value.station ?: return
        viewModelScope.launch {
            val want = buildSet { if (s.pc != null) add(QTab.PC); if (s.bio != null) add(QTab.BIO); if (s.fish != null) add(QTab.FISH) }
            _ui.update { it.copy(loading = want, error = null) }
            val ok = repo.refreshAll(s, force) {
                // chaque jeu arrive : on l'affiche tout de suite
                val pc = repo.cachedPc(code); val bio = repo.cachedBio(code); val fish = repo.cachedFish(code)
                val done = buildSet { if (pc != null) add(QTab.PC); if (bio != null) add(QTab.BIO); if (fish != null) add(QTab.FISH) }
                val sum = withContext(Dispatchers.Default) { pc?.let { Synthese.pc(it.values) } }
                _ui.update {
                    it.copy(pc = sum ?: it.pc, bio = bio?.let { b -> Synthese.bio(b.values) } ?: it.bio, fish = fish?.ops ?: it.fish,
                        loading = it.loading - done, updatedAt = listOfNotNull(pc?.at, bio?.at, fish?.at).maxOrNull())
                }
                selectDefaults()
            }
            _ui.update { it.copy(loading = emptySet(), error = if (ok) null else "Hub'Eau ne répond pas : affichage des données déjà enregistrées sur le téléphone.") }
        }
    }

    private fun selectDefaults() {
        val u = _ui.value
        if (u.bioDate == null) u.bio?.firstOrNull { r -> r.values.keys.any { it == "7613" || it == "5910" } }?.let { selectBioDate(it.date) }
        if (u.fishOp == null) u.fish?.lastOrNull()?.let { selectFishOp(it) }
    }

    fun setTab(t: QTab) = _ui.update { it.copy(tab = t) }
    fun toggle(param: String) = _ui.update { it.copy(expanded = if (it.expanded == param) null else param) }

    fun selectBioDate(d: String) {
        _ui.update { it.copy(bioDate = d, taxa = null, taxaLoading = true) }
        viewModelScope.launch {
            val t = runCatching { repo.invertebrates(code, d) }.getOrNull()
            _ui.update { if (it.bioDate == d) it.copy(taxa = t, taxaLoading = false) else it }
        }
    }

    fun selectFishOp(op: FishOp) {
        _ui.update { it.copy(fishOp = op, species = null, speciesLoading = true) }
        viewModelScope.launch {
            val t = runCatching { repo.fishSpecies(code, op.op) }.getOrNull()
            _ui.update { if (it.fishOp == op) it.copy(species = t, speciesLoading = false) else it }
        }
    }
}
