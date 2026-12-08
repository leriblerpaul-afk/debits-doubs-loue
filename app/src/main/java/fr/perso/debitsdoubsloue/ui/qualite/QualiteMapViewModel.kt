package fr.perso.debitsdoubsloue.ui.qualite

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.qualite.QStation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

/** Réseau affiché sur la carte. */
enum class Reseau(val label: String) { TOUS("Toutes"), PC("Physico-chimie"), BIO("Invertébrés"), FISH("Poissons") }

data class QualiteMapUi(
    val all: List<QStation> = emptyList(),
    val reseau: Reseau = Reseau.TOUS,
    val query: String = "",
    val hits: List<QStation> = emptyList(),
    val selected: QStation? = null,
) {
    val shown: List<QStation> get() = all.filter { s ->
        when (reseau) { Reseau.TOUS -> true; Reseau.PC -> s.pc != null; Reseau.BIO -> s.bio != null; Reseau.FISH -> s.fish != null }
    }
}

class QualiteMapViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = application.app.qualite
    private val _ui = MutableStateFlow(QualiteMapUi())
    val ui: StateFlow<QualiteMapUi> = _ui

    init {
        // liste embarquée : lue une fois, hors du thread principal (aucun appel réseau)
        viewModelScope.launch { _ui.update { it.copy(all = withContext(Dispatchers.IO) { repo.stations }) } }
    }

    fun setReseau(r: Reseau) = _ui.update { it.copy(reseau = r, selected = it.selected?.takeIf { s -> s in it.copy(reseau = r).shown }) }
    fun select(s: QStation?) = _ui.update { it.copy(selected = s) }

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    fun search(q: String) {
        val n = norm(q.trim())
        _ui.update {
            it.copy(query = q, hits = if (n.length < 2) emptyList() else it.shown.filter { s ->
                norm(s.n).contains(n) || s.r?.let { r -> norm(r).contains(n) } == true || s.cm?.let { c -> norm(c).contains(n) } == true || s.c.startsWith(n)
            }.take(30))
        }
    }
}
