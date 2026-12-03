package fr.perso.debitsdoubsloue.ui.digues

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.digues.DiguesRepository
import fr.perso.debitsdoubsloue.digues.io.ImportResult
import fr.perso.debitsdoubsloue.digues.io.Importer
import fr.perso.debitsdoubsloue.digues.io.Mapping
import fr.perso.debitsdoubsloue.digues.io.SourceLayer
import fr.perso.debitsdoubsloue.digues.io.Target
import fr.perso.debitsdoubsloue.digues.map.OfflineTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ToolsUi(
    val agent: String = "",
    val demo: Boolean = false,
    val demoExists: Boolean = false,
    val busy: String? = null,
    val message: String? = null,
    val refLists: Int = 0,
    val refValues: Int = 0,
    val backups: List<File> = emptyList(),
    val offline: List<OfflineTiles.Info> = emptyList(),
    val measures: List<DiguesRepository.Measure> = emptyList(),
    val writeTimings: Map<String, Long> = emptyMap(),
    // import
    val layers: List<SourceLayer> = emptyList(),
    val layer: SourceLayer? = null,
    val mapping: Mapping? = null,
    val result: ImportResult? = null,
    // annulation d'un import
    val imports: List<fr.perso.debitsdoubsloue.digues.data.TerrainDb.ImportRecord> = emptyList(),
    val confirmUndo: fr.perso.debitsdoubsloue.digues.data.TerrainDb.ImportRecord? = null,
    val snapDistance: Double = 30.0,
    val importDistance: Double = 50.0,
    val perf: Map<String, Double> = emptyMap(),
)

class DiguesToolsViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = application.app.digues
    private val _ui = MutableStateFlow(ToolsUi(agent = repo.agent, demo = repo.demoMode, demoExists = repo.demoExists()))
    val ui: StateFlow<ToolsUi> = _ui

    // rafraîchi à l'ouverture puis après chaque import / annulation (même faits depuis un autre écran)
    init { viewModelScope.launch { repo.changes.collect { refresh() } } }

    fun refresh() = viewModelScope.launch {
        val b = repo.open()
        val (lists, offline) = withContext(Dispatchers.IO) { b.db.refLists() to repo.offline.info() }
        val imports = repo.imports()
        _ui.update {
            it.copy(
                demo = b.demo, demoExists = repo.demoExists(), refLists = lists.size, refValues = lists.sumOf { l -> l.second },
                backups = repo.backups(), offline = offline, imports = imports,
                snapDistance = repo.snapDistance, importDistance = repo.importDistance, perf = repo.perf.toMap(),
            )
        }
    }

    fun setSnap(v: Double) { repo.snapDistance = v; _ui.update { it.copy(snapDistance = v) } }
    fun setImportDistance(v: Double) { repo.importDistance = v; _ui.update { it.copy(importDistance = v) } }

    fun setAgent(v: String) { repo.agent = v; _ui.update { it.copy(agent = v) } }

    private fun work(label: String, block: suspend () -> String?) = viewModelScope.launch {
        _ui.update { it.copy(busy = label, message = null) }
        val msg = runCatching { block() }.getOrElse { e -> "Erreur : ${e.message ?: e.javaClass.simpleName}" }
        _ui.update { it.copy(busy = null, message = msg) }
        refresh()
    }

    fun setDemo(on: Boolean) = work(if (on) "Ouverture du jeu de test…" else "Ouverture des données de travail…") {
        if (on && !repo.demoExists()) { val t = repo.generateDemo { p -> _ui.update { it.copy(busy = "Génération : $p…") } }; _ui.update { it.copy(writeTimings = t) } }
        else repo.setDemo(on)
        null
    }

    fun generateDemo() = work("Génération du jeu de test…") {
        val t = repo.generateDemo { p -> _ui.update { it.copy(busy = "Génération : $p…") } }
        _ui.update { it.copy(writeTimings = t) }
        "Jeu de test fictif généré en ${t.values.sum() / 1000.0} s."
    }

    fun benchmark() = work("Mesures en cours…") {
        val m = repo.benchmark()
        _ui.update { it.copy(measures = m) }
        null
    }

    fun backupNow() = work("Sauvegarde…") { repo.backup()?.let { "Sauvegarde enregistrée : ${it.name}" } ?: "Rien à sauvegarder (base de travail vide)." }

    fun exportDb(context: Context) = work("Préparation de l'export…") {
        share(context, repo.exportCopy(), "application/geopackage+sqlite3", "Base Digues (GeoPackage)"); null
    }

    fun exportRefs(context: Context) = work("Export des listes…") { share(context, repo.exportRefs(), "text/csv", "Listes de référence"); null }

    fun importRefs(uri: Uri) = work("Import des listes…") { "${repo.importRefs(uri)} valeurs importées ou mises à jour." }

    fun deleteOffline(layer: String) = work("Suppression…") { withContext(Dispatchers.IO) { repo.offline.delete(layer) }; "Fond hors ligne supprimé." }

    private fun share(context: Context, file: File, mime: String, title: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ------------------------------------------------------------------ import

    fun pick(uris: List<Uri>) = work("Lecture des fichiers…") {
        val layers = repo.readSources(uris)
        _ui.update { it.copy(layers = layers, layer = null, mapping = null, result = null) }
        if (layers.isEmpty()) "Aucune couche lisible : choisissez un .gpkg, ou les fichiers .shp + .dbf + .prj (ou un .zip)." else null
    }

    fun chooseLayer(l: SourceLayer) {
        _ui.update { it.copy(layer = l, mapping = Importer.guess(l, Importer.suggestTarget(l)), result = null) }
    }

    fun setMapping(m: Mapping) = _ui.update { it.copy(mapping = m) }
    fun setTarget(t: Target) { val l = _ui.value.layer ?: return; _ui.update { it.copy(mapping = Importer.guess(l, t)) } }

    fun runImport() {
        val l = _ui.value.layer ?: return; val m = _ui.value.mapping ?: return
        work("Import de ${l.features.size} objets…") {
            val r = repo.import(l, m)
            _ui.update { it.copy(result = r) }
            null
        }
    }

    /** Annulation d'un import : d'abord une demande de confirmation, puis l'annulation. */
    fun askUndo(r: fr.perso.debitsdoubsloue.digues.data.TerrainDb.ImportRecord?) = _ui.update { it.copy(confirmUndo = r) }

    fun confirmUndo() {
        val r = _ui.value.confirmUndo ?: return
        _ui.update { it.copy(confirmUndo = null) }
        work("Annulation de l'import…") { "${repo.undoImport(r.journalId)} objets retirés de la carte (conservés dans la base, marqués supprimés)." }
    }

    fun consume() = _ui.update { it.copy(message = null) }
}
