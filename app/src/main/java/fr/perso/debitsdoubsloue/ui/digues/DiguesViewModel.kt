package fr.perso.debitsdoubsloue.ui.digues

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.digues.DiguesRepository
import fr.perso.debitsdoubsloue.digues.OpenBase
import fr.perso.debitsdoubsloue.digues.data.Schema
import fr.perso.debitsdoubsloue.digues.map.DLayer
import fr.perso.debitsdoubsloue.digues.map.MapFeature
import fr.perso.debitsdoubsloue.digues.map.OfflineTiles
import fr.perso.debitsdoubsloue.digues.map.Scene
import fr.perso.debitsdoubsloue.ui.map.BaseLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ligne de la fiche d'un objet touché sur la carte. */
data class FicheRow(val label: String, val value: String)
data class Fiche(val layer: DLayer, val title: String, val rows: List<FicheRow>, val uuid: String)

/** Modification des attributs d'un système, d'une digue ou d'un tronçon. */
data class AttrEdit(
    val layer: DLayer, val uuid: String, val libelle: String, val commentaire: String,
    val typeTroncon: String? = null, val typologie: String? = null, val rive: String? = null,
    val lists: Map<String, List<fr.perso.debitsdoubsloue.digues.data.RefItem>> = emptyMap(),
)

data class SearchHit(val layer: DLayer, val label: String, val sub: String, val lon: Double, val lat: Double)

data class DiguesUi(
    val loading: Boolean = true,
    val demo: Boolean = false,
    val counts: Map<DLayer, Int> = emptyMap(),
    val visible: Set<DLayer> = DLayer.entries.toSet(),
    val base: BaseLayer = BaseLayer.PLAN,
    val scene: Scene = Scene.EMPTY,
    val fiche: Fiche? = null,
    val selected: MapFeature? = null,
    val extent: DoubleArray? = null,
    val message: String? = null,
    val download: String? = null,
    val hits: List<SearchHit> = emptyList(),
    val openMillis: Long = 0,
    /** Demande de cadrage de la carte : (numéro, ouest/sud/est/nord). Le numéro change à chaque demande. */
    val fit: Pair<Int, DoubleArray>? = null,
    /** Filtres des désordres : afficher les clos ; seulement ceux « À vérifier ». */
    val showClosed: Boolean = false,
    val onlyVerify: Boolean = false,
    val attrEdit: AttrEdit? = null,
) {
    val empty get() = !loading && counts.values.sum() == 0
}

class DiguesViewModel(application: Application) : AndroidViewModel(application) {
    val repo: DiguesRepository = application.app.digues
    private val _ui = MutableStateFlow(DiguesUi())
    val ui: StateFlow<DiguesUi> = _ui
    private var view: DoubleArray? = null // ouest, sud, est, nord, zoom
    private var sceneJob: Job? = null
    private var downloadJob: Job? = null

    init {
        val sp = application.getSharedPreferences("digues", 0)
        val vis = sp.getStringSet("visible", null)?.mapNotNull { runCatching { DLayer.valueOf(it) }.getOrNull() }?.toSet()
        val base = runCatching { BaseLayer.valueOf(sp.getString("base", "PLAN")!!) }.getOrDefault(BaseLayer.PLAN)
        _ui.update { it.copy(visible = vis ?: DLayer.entries.toSet(), base = base) }
        viewModelScope.launch { repo.open() }
        // base ouverte ou données modifiées (import, annulation…) → comptages, emprise et carte rechargés
        viewModelScope.launch {
            combine(repo.base.filterNotNull(), repo.changes) { b, c -> b to c }.collect { (b, c) -> applyBase(b, c) }
        }
    }

    fun reload() = viewModelScope.launch { repo.open() }

    private var shownBase: OpenBase? = null
    /** Changements antérieurs à l'ouverture de l'écran : ne pas recadrer dessus. */
    private var seenVersion = repo.changes.value.version
    private var fitSeq = 0

    private suspend fun applyBase(b: OpenBase, change: DiguesRepository.DataChange) {
        val (counts, ext) = withContext(Dispatchers.IO) { DLayer.entries.associateWith { b.engine.count(it) } to repo.extent(b) }
        val newData = change.version > seenVersion
        val fitTo = when {
            newData && change.fit != null -> change.fit // emprise des objets importés
            b !== shownBase -> ext // première ouverture ou bascule travail / jeu de test
            else -> null
        }
        seenVersion = change.version; shownBase = b
        _ui.update {
            it.copy(
                loading = false, demo = b.demo, counts = counts, extent = ext, openMillis = b.openMillis, fiche = null, selected = null,
                fit = fitTo?.let { f -> ++fitSeq to f } ?: it.fit,
            )
        }
        refreshScene(0)
    }

    /** Vue de la carte modifiée : recalcul des objets visibles après un court délai (fin du geste). */
    fun onCamera(w: Double, s: Double, e: Double, n: Double, zoom: Double) {
        view = doubleArrayOf(w, s, e, n, zoom)
        refreshScene(120)
    }

    private fun refreshScene(debounce: Long) {
        val v = view ?: return
        sceneJob?.cancel()
        // délai et calcul hors du thread principal (et indépendants de l'horloge de l'interface)
        sceneJob = viewModelScope.launch(Dispatchers.Default) {
            if (debounce > 0) delay(debounce)
            val b = repo.base.value ?: return@launch
            // marge d'un demi-écran : petits déplacements sans recalcul visible
            val mx = (v[2] - v[0]) / 2; val my = (v[3] - v[1]) / 2
            val u = _ui.value
            val filter: (MapFeature) -> Boolean = { f ->
                f.layer != DLayer.DESORDRE || ((u.showClosed || f.attrs["statut"] != "CLOS") && (!u.onlyVerify || f.attrs["a_verifier"] != null))
            }
            val sc = withContext(Dispatchers.IO) { b.engine.scene(v[0] - mx, v[1] - my, v[2] + mx, v[3] + my, v[4], u.visible, filter = filter) }
            _ui.update { it.copy(scene = sc) }
        }
    }

    fun toggle(l: DLayer) {
        _ui.update { val v = if (l in it.visible) it.visible - l else it.visible + l; it.copy(visible = v) }
        getApplication<Application>().getSharedPreferences("digues", 0).edit().putStringSet("visible", _ui.value.visible.map { it.name }.toSet()).apply()
        refreshScene(0)
    }

    fun startAttrEdit() {
        val f = _ui.value.fiche ?: return
        viewModelScope.launch {
            val ae = withContext(Dispatchers.IO) {
                val b = repo.base.value ?: return@withContext null
                val cols = listOf("libelle", "commentaire") + if (f.layer == DLayer.TRONCON) listOf("type_troncon", "typologie", "rive") else emptyList()
                val x = b.db.query(f.layer.table, cols, "uuid=?", arrayOf(f.uuid)).firstOrNull() ?: return@withContext null
                AttrEdit(
                    f.layer, f.uuid, x.str("libelle") ?: "", x.str("commentaire") ?: "", x.str("type_troncon"), x.str("typologie"), x.str("rive"),
                    if (f.layer == DLayer.TRONCON) listOf("RefTypeTroncon", "RefTypologieTroncon", "RefRive").associateWith { b.db.refs(it) } else emptyMap(),
                )
            }
            _ui.update { it.copy(attrEdit = ae) }
        }
    }

    fun editAttr(f: (AttrEdit) -> AttrEdit) = _ui.update { it.copy(attrEdit = it.attrEdit?.let(f)) }
    fun cancelAttrEdit() = _ui.update { it.copy(attrEdit = null) }

    fun saveAttrEdit() {
        val ae = _ui.value.attrEdit ?: return
        val sel = _ui.value.selected
        viewModelScope.launch {
            repo.edit { b ->
                val v = mutableMapOf<String, Any?>("libelle" to ae.libelle.trim().ifEmpty { null }, "commentaire" to ae.commentaire.trim().ifEmpty { null })
                if (ae.layer == DLayer.TRONCON) { v["type_troncon"] = ae.typeTroncon; v["typologie"] = ae.typologie; v["rive"] = ae.rive }
                b.editor.updateAttributes(ae.layer.table, ae.uuid, v)
                if (ae.layer == DLayer.TRONCON) b.editor.invalidate()
                b.engine.touch(ae.layer, ae.uuid)
            }
            _ui.update { it.copy(attrEdit = null) }
            sel?.let { select(it) }
        }
    }

    fun setShowClosed(on: Boolean) { _ui.update { it.copy(showClosed = on) }; refreshScene(0) }
    fun setOnlyVerify(on: Boolean) { _ui.update { it.copy(onlyVerify = on) }; refreshScene(0) }

    /** Mise en évidence seule (la fiche détaillée des désordres est gérée par TerrainViewModel). */
    fun highlight(f: MapFeature?) = _ui.update { it.copy(selected = f, fiche = null) }

    fun setBase(b: BaseLayer) {
        _ui.update { it.copy(base = b) }
        getApplication<Application>().getSharedPreferences("digues", 0).edit().putString("base", b.name).apply()
    }

    fun select(f: MapFeature?) {
        _ui.update { it.copy(attrEdit = null) }
        if (f == null) { _ui.update { it.copy(fiche = null, selected = null) }; return }
        _ui.update { it.copy(selected = f) }
        viewModelScope.launch {
            val fiche = withContext(Dispatchers.IO) { buildFiche(f) }
            _ui.update { it.copy(fiche = fiche) }
        }
    }

    private fun buildFiche(f: MapFeature): Fiche? {
        val b = repo.base.value ?: return null
        val def = Schema.table(f.layer.table)
        val cols = def.cols.map { it.name }
        val feat = b.db.query(f.layer.table, cols, "uuid=?", arrayOf(f.uuid)).firstOrNull() ?: return null
        val rows = ArrayList<FicheRow>()
        def.cols.forEach { c ->
            val v = feat.attrs[c.name] ?: return@forEach
            var text = when (v) { is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v).replace('.', ','); else -> v.toString() }
            if (text.isBlank()) return@forEach
            if (c.ref != null) b.db.refs(c.ref, activeOnly = false).firstOrNull { it.code == text }?.let { text = it.libelle }
            if (c.name.endsWith("_id") && text.length == 36) {
                val parentTable = when (c.name) { "systeme_id" -> "systeme_endiguement"; "digue_id" -> "digue"; "troncon_id" -> "troncon"; "desordre_id" -> "desordre"; else -> null }
                text = parentTable?.let { t -> b.db.query(t, listOf("libelle"), "uuid=?", arrayOf(text)).firstOrNull()?.attrs?.get("libelle")?.toString() } ?: text.take(8) + "…"
            }
            if (c.name == "longueur" || c.name.startsWith("pr") || c.name.startsWith("distance")) text += " m"
            rows += FicheRow(c.label, text)
        }
        if (f.layer == DLayer.DESORDRE) {
            val obs = b.db.query("observation", listOf("date", "urgence", "evolution", "observateur"), "supprime=0 AND desordre_id=?", arrayOf(f.uuid), orderBy = "date DESC")
            obs.forEachIndexed { i, o ->
                val u = o.attrs["urgence"]?.toString()?.let { code -> b.db.refs("RefUrgence", false).firstOrNull { it.code == code }?.libelle } ?: "—"
                val ev = o.attrs["evolution"]?.toString()?.let { code -> b.db.refs("LocalEvolution", false).firstOrNull { it.code == code }?.libelle } ?: ""
                rows += FicheRow(if (i == 0) "Observations (${obs.size})" else "", "${o.attrs["date"]} · $u" + (if (ev.isNotEmpty()) " · $ev" else ""))
            }
        }
        val title = feat.attrs["libelle"]?.toString()?.takeIf { it.isNotBlank() }
            ?: feat.attrs["type"]?.toString()?.let { code -> b.db.refs("RefTypeDesordre", false).firstOrNull { it.code == code }?.libelle }
            ?: feat.attrs["idu"]?.toString()
            ?: def.label
        return Fiche(f.layer, title, rows, f.uuid)
    }

    fun search(q: String) {
        if (q.length < 2) { _ui.update { it.copy(hits = emptyList()) }; return }
        viewModelScope.launch {
            val b = repo.base.value ?: return@launch
            val hits = withContext(Dispatchers.IO) {
                val like = "%${q.replace("%", "")}%"
                val out = ArrayList<SearchHit>()
                fun add(l: DLayer, where: String, labelCol: String, subOf: (fr.perso.debitsdoubsloue.digues.data.Feature) -> String) {
                    b.db.query(l.table, listOf(labelCol), "supprime=0 AND $where", arrayOf(like), limit = 15).forEach { f ->
                        val g = f.geom ?: return@forEach
                        val c = g.bbox.let { bb -> fr.perso.debitsdoubsloue.digues.geo.Crs.lambert93.unproject((bb.minX + bb.maxX) / 2, (bb.minY + bb.maxY) / 2) }
                        out += SearchHit(l, f.attrs[labelCol]?.toString() ?: "", subOf(f), c[0], c[1])
                    }
                }
                add(DLayer.DIGUE, "libelle LIKE ?", "libelle") { "Digue" }
                add(DLayer.TRONCON, "libelle LIKE ?", "libelle") { "Tronçon" }
                add(DLayer.BORNE, "libelle LIKE ?", "libelle") { "Borne" }
                add(DLayer.DESORDRE, "(lieu_dit LIKE ?1 OR description LIKE ?1)", "description") { "Désordre" }
                add(DLayer.PARCELLE, "idu LIKE ?", "idu") { "Parcelle" }
                out
            }
            _ui.update { it.copy(hits = hits) }
        }
    }

    fun clearHits() = _ui.update { it.copy(hits = emptyList()) }

    // ------------------------------------------------------------------ fond hors ligne

    fun estimate(w: Double, s: Double, e: Double, n: Double, zMax: Int): Pair<Int, Long> {
        val list = OfflineTiles.tiles(w, s, e, n, 10, zMax)
        return list.size to list.size * OfflineTiles.avgTileBytes(_ui.value.base)
    }

    fun download(w: Double, s: Double, e: Double, n: Double, zMax: Int) {
        val base = _ui.value.base
        val list = OfflineTiles.tiles(w, s, e, n, 10, zMax)
        if (list.size > OfflineTiles.MAX_TILES) { _ui.update { it.copy(message = "Zone trop grande (${list.size} tuiles) : zoomez davantage.") }; return }
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _ui.update { it.copy(download = "Préparation…") }
            val failed = runCatching {
                repo.offline.download(base, list) { done, total -> _ui.update { it.copy(download = "Fond hors ligne : $done / $total tuiles") } }
            }.getOrElse { -1 }
            _ui.update {
                it.copy(download = null, message = when {
                    failed < 0 -> "Téléchargement interrompu."
                    failed == 0 -> "Fond « ${base.label} » enregistré pour cette zone (${list.size} tuiles)."
                    else -> "Fond enregistré, $failed tuiles en échec (relancer pour compléter)."
                })
            }
        }
    }

    fun cancelDownload() { downloadJob?.cancel(); _ui.update { it.copy(download = null) } }
    fun consumeMessage() = _ui.update { it.copy(message = null) }
}
