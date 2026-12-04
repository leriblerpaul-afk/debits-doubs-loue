package fr.perso.debitsdoubsloue.ui.digues

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.digues.data.RefItem
import fr.perso.debitsdoubsloue.digues.docs.DocInfo
import fr.perso.debitsdoubsloue.digues.docs.DocLink
import fr.perso.debitsdoubsloue.digues.docs.FileNames
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Formulaire court d'ajout d'un document. */
data class DocForm(
    val uri: Uri,
    val fileName: String,
    val size: Long?,
    val titre: String,
    val type: String?,
    val date: String = LocalDate.now().toString(),
    val motsCles: String = "",
    val links: List<Pair<DocLink, String>> = emptyList(),
    val objQuery: String = "",
    val objHits: List<Triple<DocLink, String, String>> = emptyList(),
)

data class DocsUi(
    val title: String = "Documents",
    val target: DocLink? = null,
    val docs: List<DocInfo> = emptyList(),
    val loading: Boolean = true,
    val query: String = "",
    val typeFilter: String? = null,
    val types: List<RefItem> = emptyList(),
    val pinned: Set<String> = emptySet(),
    val form: DocForm? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

/** Documents d'un objet (route avec table + uuid) ou de toute la base (recherche globale). */
class DocumentsViewModel(application: Application, handle: SavedStateHandle) : AndroidViewModel(application) {
    val repo = application.app.digues
    private val target: DocLink? = handle.get<String>("table")?.let { t -> handle.get<String>("uuid")?.let { DocLink(t, it) } }
    private val _ui = MutableStateFlow(DocsUi(target = target))
    val ui: StateFlow<DocsUi> = _ui
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val (types, title) = repo.read { b ->
                b.db.refs("LocalTypeDocument") to (target?.let { "Documents · " + b.documents.label(it) } ?: "Tous les documents")
            }
            _ui.update { it.copy(types = types, title = title, pinned = repo.pinnedDocs) }
            reload()
        }
        // fichiers partagés depuis une autre appli : formulaire d'ajout aussitôt
        viewModelScope.launch {
            repo.incoming.collect { uris -> uris.firstOrNull()?.let { u -> repo.incoming.value = uris.drop(1); startAdd(u) } }
        }
    }

    fun reload() = viewModelScope.launch {
        val u = _ui.value
        val docs = repo.read { b ->
            if (target != null) b.documents.forObject(target.table, target.uuid)
                .filter { d -> (u.typeFilter == null || d.type == u.typeFilter) && (u.query.isBlank() || d.titre.contains(u.query, true) || d.motsCles?.contains(u.query, true) == true) }
            else b.documents.search(u.query, u.typeFilter)
        }
        _ui.update { it.copy(docs = docs, loading = false) }
    }

    fun setQuery(q: String) {
        _ui.update { it.copy(query = q) }
        searchJob?.cancel(); searchJob = viewModelScope.launch { delay(250); reload() }
    }

    fun setType(t: String?) { _ui.update { it.copy(typeFilter = t) }; reload() }

    fun typeLabel(code: String?) = _ui.value.types.firstOrNull { it.code == code }?.libelle ?: "À classer"

    fun togglePin(uuid: String) {
        val p = repo.pinnedDocs.toMutableSet().apply { if (!add(uuid)) remove(uuid) }
        repo.pinnedDocs = p
        _ui.update { it.copy(pinned = p) }
    }

    // ------------------------------------------------------------------ ajout

    fun startAdd(uri: Uri, suggestedName: String? = null) = viewModelScope.launch {
        val f = runCatching { repo.describe(uri) }.getOrNull()
        val name = suggestedName ?: f?.name ?: "document"
        val links = target?.let { t -> listOf(t to repo.read { b -> b.documents.label(t) }) } ?: emptyList()
        _ui.update {
            it.copy(form = DocForm(uri, name, f?.size, FileNames.title(name), FileNames.guessType(name), links = links), message = null)
        }
    }

    fun editForm(f: (DocForm) -> DocForm) = _ui.update { it.copy(form = it.form?.let(f)) }
    fun cancelForm() = _ui.update { it.copy(form = null) }

    fun searchObjects(q: String) {
        editForm { it.copy(objQuery = q) }
        if (q.length < 2) { editForm { it.copy(objHits = emptyList()) }; return }
        viewModelScope.launch {
            val hits = repo.read { b -> b.documents.findObjects(q) }
            editForm { it.copy(objHits = hits) }
        }
    }

    fun addLink(l: DocLink, label: String) = editForm { f -> if (f.links.any { it.first == l }) f else f.copy(links = f.links + (l to label), objQuery = "", objHits = emptyList()) }
    fun removeLink(l: DocLink) = editForm { f -> f.copy(links = f.links.filter { it.first != l }) }

    fun saveForm() {
        val f = _ui.value.form ?: return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            val r = runCatching {
                repo.addDocument(
                    f.uri,
                    mapOf("titre" to f.titre.trim().ifEmpty { FileNames.stem(f.fileName) }, "type" to (f.type ?: "A_CLASSER"), "date" to f.date.ifBlank { null },
                        "mots_cles" to f.motsCles.trim().ifEmpty { null }),
                    f.links.map { it.first },
                )
            }
            _ui.update {
                it.copy(busy = false, form = if (r.isSuccess) null else it.form,
                    message = r.exceptionOrNull()?.let { e -> "Document non ajouté : ${e.message}" } ?: "Document ajouté" + if (f.links.isEmpty()) " (rattaché à aucun objet : retrouvez-le dans la recherche)." else ".")
            }
            reload()
        }
    }

    fun consume() = _ui.update { it.copy(message = null) }
}
