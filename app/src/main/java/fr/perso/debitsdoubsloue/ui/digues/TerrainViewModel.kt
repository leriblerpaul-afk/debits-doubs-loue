package fr.perso.debitsdoubsloue.ui.digues

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.digues.data.Feature
import fr.perso.debitsdoubsloue.digues.data.RefItem
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Crs
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LinearRef
import fr.perso.debitsdoubsloue.digues.map.DLayer
import fr.perso.debitsdoubsloue.digues.terrain.Fix
import fr.perso.debitsdoubsloue.digues.terrain.PhotoInput
import fr.perso.debitsdoubsloue.digues.terrain.Repere
import fr.perso.debitsdoubsloue.digues.terrain.Saved
import fr.perso.debitsdoubsloue.digues.terrain.ToComplete
import fr.perso.debitsdoubsloue.digues.terrain.UrgenceScale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** Où se trouve l'interface de saisie. */
enum class Mode { NONE, FORM, CROSS, LINE, CAMERA, MOVE, OBSERVATION }

/** Photo prise pendant une saisie, pas encore enregistrée en base (le fichier est déjà dans le dossier). */
data class PendingPhoto(val chemin: String, val x: Double?, val y: Double?, val precision: Double?, val azimut: Double?)

/** Formulaire désordre (création, modification) ou nouvelle observation. */
data class Draft(
    /** Type d'objet saisi : DESORDRE, SINGULARITE ou BORNE. */
    val kind: String = "DESORDRE",
    val editing: String? = null,
    val geom: Geom? = null,
    val placement: String = "GPS",
    val precision: Double? = null,
    val repere: Repere? = null,
    val categorie: String? = null,
    val type: String? = null,
    val position: String? = null,
    val cote: String? = null,
    val urgence: Int? = null,
    val origine: String? = null,
    val evolution: String? = null,
    val description: String = "",
    val suite: String? = null,
    val longueur: String = "",
    val largeur: String = "",
    val profondeur: String = "",
    val source: String? = "4",
    val lieuDit: String = "",
    val dateDebut: String = LocalDate.now().toString(),
    val photos: List<PendingPhoto> = emptyList(),
    /** Champs de la dernière observation déjà remplis (non modifiables : on n'efface pas un constat). */
    val lockedObs: Set<String> = emptySet(),
    val lastObservation: String? = null,
    // singularité
    val classe: String? = null,
    val stype: String? = null,
    val libelle: String = "",
    val libelleAuto: Boolean = true,
    val diametre: String = "",
    // borne
    val prText: String = "",
    val fictive: Boolean = false,
)

/** Photo affichée dans une fiche (modifiable : légende, côté, orientation ; retirable). */
data class PhotoRef(val uuid: String, val chemin: String, val legende: String?, val cote: String?, val orientation: String?)

/** Fiche complète d'un désordre (frise des observations avec photos). */
data class DesordreSheet(
    val uuid: String,
    /** Table de l'objet : desordre, singularite ou borne. */
    val table: String = "desordre",
    val title: String,
    val categorie: String,
    val statut: String?,
    val statutLabel: String,
    val repere: String?,
    val missing: List<String>,
    val aVerifier: String?,
    val rows: List<FicheRow>,
    val observations: List<ObsCard>,
    val history: List<TerrainDb.HistoryLine>? = null,
    /** Photos rattachées directement (singularité). */
    val photos: List<PhotoRef> = emptyList(),
)
data class ObsCard(val uuid: String, val date: String, val level: Int?, val label: String, val photos: List<PhotoRef>)

data class Duplicate(val uuid: String, val label: String, val distance: Double, val photo: String?)

data class TerrainUi(
    val mode: Mode = Mode.NONE,
    val draft: Draft = Draft(),
    val linePoints: List<Double> = emptyList(),
    val duplicates: List<Duplicate>? = null,
    val sheet: DesordreSheet? = null,
    val toComplete: List<ToComplete>? = null,
    val saved: Saved? = null,
    val message: String? = null,
    val busy: Boolean = false,
    val cameraFor: Mode = Mode.FORM,
    val confirmDelete: Boolean = false,
    val statusEdit: Boolean = false,
    /** Photo ouverte en grand (pour la légende, le côté, l'orientation ou la retirer). */
    val photo: PhotoRef? = null,
    /** Ajout d'une photo à un objet existant depuis sa fiche : (table, uuid). */
    val photoTarget: Pair<String, String>? = null,
)

/** Listes SIRS utilisées par les formulaires (chargées une fois). */
data class Lists(
    val categories: List<RefItem> = emptyList(),
    val types: List<RefItem> = emptyList(),
    val positions: List<RefItem> = emptyList(),
    val cotes: List<RefItem> = emptyList(),
    val urgences: List<RefItem> = emptyList(),
    val origines: List<RefItem> = emptyList(),
    val evolutions: List<RefItem> = emptyList(),
    val suites: List<RefItem> = emptyList(),
    val sources: List<RefItem> = emptyList(),
    val statuts: List<RefItem> = emptyList(),
    val frequent: Map<String, Int> = emptyMap(),
    val classes: List<RefItem> = emptyList(),
    /** Types de singularité par liste SIRS (RefOuvrageHydrauliqueAssocie…). */
    val singTypes: Map<String, List<RefItem>> = emptyMap(),
    val orientations: List<RefItem> = emptyList(),
) {
    fun lib(list: List<RefItem>, code: String?) = list.firstOrNull { it.code == code }?.libelle
}

class TerrainViewModel(application: Application) : AndroidViewModel(application) {
    val repo = application.app.digues
    private val _ui = MutableStateFlow(TerrainUi())
    val ui: StateFlow<TerrainUi> = _ui
    private val _lists = MutableStateFlow(Lists())
    val lists: StateFlow<Lists> = _lists
    val fix get() = repo.position.fix
    /** Instant du geste qui ouvre un formulaire ou l'appareil photo (mesure de réactivité). */
    @Volatile var gestureAt = 0L
    private var undoJob: Job? = null
    /** Centre de la carte (lon, lat), tenu à jour par l'écran. */
    @Volatile var center = doubleArrayOf(0.0, 0.0)

    init { loadLists() }

    fun loadLists() = viewModelScope.launch {
        _lists.value = repo.read { b ->
            fun r(l: String) = b.db.refs(l)
            Lists(
                r("RefCategorieDesordre").filter { it.code != "99" }, r("RefTypeDesordre"), r("RefPosition"), r("RefCote"), r("RefUrgence"),
                r("LocalOrigine"), r("LocalEvolution"), r("RefSuiteApporter"), r("RefSource"), r("LocalStatutDesordre"), b.editor.typeFrequencies(),
                r("LocalClasseSingularite"),
                (fr.perso.debitsdoubsloue.digues.data.Schema.singulariteTypes.values + "RefOuvrageParticulier").distinct().associateWith { r(it) },
                r("RefOrientationPhoto"),
            )
        }
    }

    // ------------------------------------------------------------------ conversions
    private fun toL93(lon: Double, lat: Double) = Crs.lambert93.project(lon, lat)
    fun toLonLat(x: Double, y: Double): DoubleArray = Crs.lambert93.unproject(x, y)

    private fun fixL93(f: Fix?) = f?.let { toL93(it.lon, it.lat) }

    /** Types d'une catégorie : récents, puis les plus fréquents, puis l'ordre SIRS ; filtrés par mot. */
    fun typesFor(categorie: String?, query: String): List<RefItem> =
        fr.perso.debitsdoubsloue.digues.terrain.TypeFilter.filter(_lists.value.types, categorie, query, repo.recentTypes, _lists.value.frequent)

    // ------------------------------------------------------------------ création d'un point

    /** 📍 : formulaire immédiat, point à ma position GPS (sinon croix au centre). */
    fun startPoint(centerLon: Double, centerLat: Double) {
        gestureAt = System.nanoTime()
        dropUndo()
        val f = fix.value
        if (f != null) setPoint(toL93(f.lon, f.lat), "GPS", f.accuracy, Mode.FORM)
        else {
            _ui.update { it.copy(mode = Mode.CROSS, draft = Draft(), message = "GPS pas encore disponible : placez la croix puis « Placer ici ».", duplicates = null) }
        }
    }

    /** Appui long sur la carte : point à cet endroit. */
    fun longPress(lon: Double, lat: Double) {
        gestureAt = System.nanoTime()
        dropUndo()
        val keep = _ui.value.mode == Mode.FORM
        setPoint(toL93(lon, lat), "APPUI", null, Mode.FORM, keepDraft = keep)
    }

    fun useCross() = _ui.update { it.copy(mode = Mode.CROSS) }

    /** Désordre (par défaut), singularité ou borne : choisi d'un geste en haut du formulaire. */
    fun setKind(kind: String) {
        _ui.update { it.copy(draft = it.draft.copy(kind = kind), duplicates = null) }
        if (kind == "BORNE") viewModelScope.launch {
            val d = _ui.value.draft
            val p = d.geom as? Geom.Point ?: return@launch
            val (lib, pr) = repo.read { b -> b.editor.nextBorneLibelle(p.x, p.y) to b.editor.repere(p.x, p.y, maxOf(b.editor.snapDistance, 50.0))?.pr }
            _ui.update { it.copy(draft = it.draft.copy(libelle = if (it.draft.libelle.isBlank() || it.draft.libelleAuto) lib else it.draft.libelle, prText = pr?.let { v -> "%.0f".format(v) } ?: "", libelleAuto = true)) }
        } else if (kind == "SINGULARITE") proposeLibelle()
    }

    fun singTypes(classe: String?): List<RefItem> {
        val list = when (classe) { null -> null; "EchelleLimnimetrique" -> "RefOuvrageParticulier"; else -> fr.perso.debitsdoubsloue.digues.data.Schema.singulariteTypes[classe] }
        return list?.let { _lists.value.singTypes[it] } ?: emptyList()
    }

    fun chooseClasse(c: String?) {
        _ui.update { it.copy(draft = it.draft.copy(classe = c, stype = if (c == "EchelleLimnimetrique") "5" else null)) }
        proposeLibelle()
    }

    fun chooseSType(t: String?) { _ui.update { it.copy(draft = it.draft.copy(stype = t)) }; proposeLibelle() }

    /** Libellé proposé automatiquement (« Clapet Petit-Noir n°3 ») tant que l'agent ne l'a pas modifié. */
    private fun proposeLibelle() = viewModelScope.launch {
        val d = _ui.value.draft
        if (!d.libelleAuto || d.kind != "SINGULARITE" || d.editing != null) return@launch
        val lib = repo.read { b -> b.editor.nextLibelle(d.classe, d.stype, d.geom) }
        _ui.update { if (it.draft.libelleAuto) it.copy(draft = it.draft.copy(libelle = lib)) else it }
    }

    /** « Placer ici » avec la croix au centre de la carte. */
    fun placeAtCross(lon: Double, lat: Double) {
        if (_ui.value.mode == Mode.MOVE) return moveTo(toL93(lon, lat))
        setPoint(toL93(lon, lat), "CROIX", null, Mode.FORM, keepDraft = true)
    }

    fun placeAtGps() {
        val f = fix.value ?: return run { _ui.update { it.copy(message = "Pas de position GPS pour l'instant.") } }
        if (_ui.value.mode == Mode.MOVE) return moveTo(toL93(f.lon, f.lat))
        setPoint(toL93(f.lon, f.lat), "GPS", f.accuracy, Mode.FORM, keepDraft = true)
    }

    private fun setPoint(xy: DoubleArray, placement: String, precision: Double?, mode: Mode, keepDraft: Boolean = false) {
        viewModelScope.launch {
            val r = repo.read { it.editor.repere(xy[0], xy[1]) }
            // aimantation : le point est posé sur l'axe s'il est très proche (< 3 m) ; sinon il reste où il est
            val g = Geom.Point(xy[0], xy[1])
            _ui.update {
                val base = if (keepDraft) it.draft else Draft()
                it.copy(
                    mode = mode, duplicates = null, message = null,
                    draft = base.copy(geom = g, placement = placement, precision = precision, repere = r, cote = base.cote ?: r?.cote),
                )
            }
        }
    }

    // ------------------------------------------------------------------ objet linéaire

    fun startLine() {
        val f = fix.value
        val p = f?.let { toL93(it.lon, it.lat) } ?: toL93(center[0], center[1])
        _ui.update { it.copy(mode = Mode.LINE, linePoints = listOf(p[0], p[1]), message = if (f == null) "Sans GPS : déplacez la carte puis « Point suivant » / « Fin »." else null) }
    }

    /** Ajoute la position GPS courante au tracé (appelé à chaque nouvelle position pendant la marche). */
    fun onFix(f: Fix?) {
        if (_ui.value.mode != Mode.LINE || f == null) return
        val p = toL93(f.lon, f.lat)
        val pts = _ui.value.linePoints
        if (pts.size >= 2 && kotlin.math.hypot(pts[pts.size - 2] - p[0], pts[pts.size - 1] - p[1]) < 3.0) return
        _ui.update { it.copy(linePoints = pts + listOf(p[0], p[1])) }
    }

    fun addLinePoint(lon: Double, lat: Double) {
        val p = toL93(lon, lat)
        _ui.update { it.copy(linePoints = it.linePoints + listOf(p[0], p[1])) }
    }

    fun lineLength() = _ui.value.linePoints.let { if (it.size < 4) 0.0 else LinearRef.length(it.toDoubleArray()) }

    fun endLine(centerLon: Double, centerLat: Double) {
        var pts = _ui.value.linePoints
        val f = fix.value
        val last = f?.let { toL93(it.lon, it.lat) } ?: toL93(centerLon, centerLat)
        if (pts.size < 2 || kotlin.math.hypot(pts[pts.size - 2] - last[0], pts[pts.size - 1] - last[1]) > 0.5) pts = pts + listOf(last[0], last[1])
        if (pts.size < 4) { _ui.update { it.copy(message = "Le linéaire doit avoir au moins deux points.") }; return }
        val line = Geom.Line(pts.toDoubleArray())
        viewModelScope.launch {
            val r = repo.read { it.editor.reperage().columns(line, it.editor.snapDistance).second }
            _ui.update { it.copy(mode = Mode.FORM, linePoints = emptyList(), draft = it.draft.copy(geom = line, placement = "LIGNE", repere = r, cote = it.draft.cote ?: r?.cote)) }
        }
    }

    // ------------------------------------------------------------------ photos

    fun openCamera(forMode: Mode) {
        gestureAt = System.nanoTime()
        dropUndo()
        _ui.update { it.copy(mode = Mode.CAMERA, cameraFor = forMode) }
    }

    fun cameraOpened() {
        if (gestureAt > 0) repo.perf["Bouton Photo → appareil photo"] = (System.nanoTime() - gestureAt) / 1e6
        gestureAt = 0
    }

    fun closeCamera() = _ui.update { it.copy(mode = if (it.cameraFor == Mode.NONE) Mode.NONE else it.cameraFor, photoTarget = null) }

    /** Photo prise : position GPS et azimut au moment du déclenchement, puis retour au formulaire. */
    fun photoTaken(raw: File, at: Fix?, azimuth: Double?) {
        val target = _ui.value.cameraFor
        val p = at?.let { toL93(it.lon, it.lat) }
        val sheetTarget = _ui.value.photoTarget
        viewModelScope.launch {
            val chemin = runCatching { repo.storePhoto(raw) }.getOrElse { e -> _ui.update { it.copy(message = "Photo non enregistrée : ${e.message}", mode = target, photoTarget = null) }; return@launch }
            val ph = PendingPhoto(chemin, p?.get(0), p?.get(1), at?.accuracy, azimuth)
            if (sheetTarget != null) {
                // photo ajoutée à un objet existant (désordre : rattachée à sa dernière observation)
                val (table, uuid) = sheetTarget
                repo.edit { b ->
                    val obs = if (table == "desordre") b.editor.observations(uuid).firstOrNull()?.uuid ?: b.editor.addObservation(uuid, emptyMap()) else null
                    b.engine.touch(DLayer.PHOTO, b.editor.addPhoto(PhotoInput(ph.chemin, ph.x, ph.y, precision = ph.precision, azimut = ph.azimut), obs, table, uuid))
                }
                _ui.update { it.copy(mode = Mode.NONE, photoTarget = null, message = "Photo ajoutée.") }
                if (table == "desordre") openSheet(uuid) else openObjectSheet(table, uuid)
                return@launch
            }
            when (target) {
                Mode.NONE -> { // 📷 : nouveau désordre à la position de la photo
                    if (p != null) {
                        setPoint(p, "PHOTO", at.accuracy, Mode.FORM)
                        delay(50)
                        _ui.update { it.copy(draft = it.draft.copy(photos = listOf(ph))) }
                    } else _ui.update { it.copy(mode = Mode.CROSS, draft = Draft(photos = listOf(ph)), message = "Pas de GPS : placez la croix sur l'emplacement de la photo.") }
                }
                else -> _ui.update { it.copy(mode = target, draft = it.draft.copy(photos = it.draft.photos + ph)) }
            }
        }
    }

    fun removePendingPhoto(p: PendingPhoto) = _ui.update { it.copy(draft = it.draft.copy(photos = it.draft.photos - p)) }

    // ------------------------------------------------------------------ formulaire

    fun formShown() {
        if (gestureAt > 0) repo.perf["Bouton Point → formulaire"] = (System.nanoTime() - gestureAt) / 1e6
        gestureAt = 0
    }

    fun edit(f: (Draft) -> Draft) = _ui.update { it.copy(draft = f(it.draft)) }

    fun cancel() = _ui.update { it.copy(mode = Mode.NONE, draft = Draft(), duplicates = null, linePoints = emptyList(), message = null) }

    private fun obsValues(d: Draft): Map<String, Any?> {
        val l = _lists.value
        fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
        return mapOf(
            "urgence" to d.urgence?.let { UrgenceScale.codeFor(it, l.urgences) }, "origine" to d.origine, "evolution" to d.evolution,
            "suite" to d.suite, "longueur" to num(d.longueur), "largeur" to num(d.largeur), "profondeur" to num(d.profondeur),
            "description" to null,
        )
    }

    private fun desordreValues(d: Draft): Map<String, Any?> = mapOf(
        "categorie" to d.categorie, "type" to d.type, "position" to d.position, "cote" to d.cote,
        "description" to d.description.trim().ifEmpty { null }, "source" to d.source, "lieu_dit" to d.lieuDit.trim().ifEmpty { null },
        "date_debut" to d.dateDebut.ifBlank { null },
    )

    private fun photoInputs(d: Draft) = d.photos.map { PhotoInput(it.chemin, it.x, it.y, precision = it.precision, azimut = it.azimut, cote = d.cote) }

    /** Enregistrer : d'abord la recherche de doublon probable, puis l'écriture (< 200 ms). */
    fun save(force: Boolean = false) {
        val d = _ui.value.draft
        if (d.kind != "DESORDRE") { saveOther(d); return }
        if (d.editing != null) { saveEdit(d); return }
        val g = d.geom ?: return
        if (d.categorie == null) { _ui.update { it.copy(message = "Choisissez au moins la catégorie.") }; return }
        viewModelScope.launch {
            if (!force && d.type != null) {
                val c = g.bbox
                val dups = repo.read { b ->
                    b.editor.duplicates(d.type, (c.minX + c.maxX) / 2, (c.minY + c.maxY) / 2).take(3).map { f ->
                        Duplicate(f.uuid, f.str("description")?.take(60) ?: "Désordre ouvert du même type", (f.geom?.bbox?.let { bb -> kotlin.math.hypot((bb.minX + bb.maxX) / 2 - (c.minX + c.maxX) / 2, (bb.minY + bb.maxY) / 2 - (c.minY + c.maxY) / 2) }) ?: 0.0, b.editor.lastPhoto(f.uuid)?.str("chemin"))
                    }
                }
                if (dups.isNotEmpty()) { _ui.update { it.copy(duplicates = dups) }; return@launch }
            }
            val t0 = System.nanoTime()
            val saved = repo.edit { b ->
                b.editor.createDesordre(desordreValues(d), obsValues(d), g, photoInputs(d)).also { s ->
                    b.engine.touch(DLayer.DESORDRE, s.desordreUuid)
                    s.photoUuids.forEach { u -> b.engine.touch(DLayer.PHOTO, u) }
                }
            }
            repo.perf["Enregistrement d'un désordre"] = (System.nanoTime() - t0) / 1e6
            d.type?.let { t -> repo.recentTypes = listOf(t) + repo.recentTypes.filter { it != t } }
            _ui.update { it.copy(mode = Mode.NONE, draft = Draft(), duplicates = null, saved = saved, message = null) }
            undoJob?.cancel()
            undoJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) { delay(5000); _ui.update { it.copy(saved = null) } }
            loadLists()
        }
    }

    private fun num(s: String) = s.replace(',', '.').trim().toDoubleOrNull()

    /** Singularité ou borne : création ou modification. */
    private fun saveOther(d: Draft) {
        val g = d.geom
        viewModelScope.launch {
            val t0 = System.nanoTime()
            val err = runCatching {
                repo.edit { b ->
                    when (d.kind) {
                        "SINGULARITE" -> {
                            val v = mapOf(
                                "classe" to d.classe, "type" to d.stype, "libelle" to d.libelle.trim().ifEmpty { null }, "cote" to d.cote, "position" to d.position,
                                "description" to d.description.trim().ifEmpty { null }, "largeur" to num(d.largeur), "diametre" to num(d.diametre),
                            )
                            val u = if (d.editing != null) { b.editor.updateAttributes("singularite", d.editing, v); d.editing }
                            else b.editor.createSingularite(v, g ?: error("position manquante"), photoInputs(d))
                            b.engine.touch(DLayer.SINGULARITE, u)
                            b.editor.photos("objet_id=?", arrayOf(u)).forEach { p -> b.engine.touch(DLayer.PHOTO, p.uuid) }
                            if (d.editing != null) d.photos.forEach { p -> b.engine.touch(DLayer.PHOTO, b.editor.addPhoto(PhotoInput(p.chemin, p.x, p.y, precision = p.precision, azimut = p.azimut), null, "singularite", u)) }
                        }
                        "BORNE" -> {
                            val pr = num(d.prText)
                            if (d.editing != null) {
                                b.editor.updateAttributes("borne", d.editing, mapOf("libelle" to d.libelle.trim().ifEmpty { null }, "pr" to pr, "fictive" to d.fictive))
                                b.db.query("borne", listOf("troncon_id"), "uuid=?", arrayOf(d.editing)).firstOrNull()?.str("troncon_id")?.let { t ->
                                    b.editor.invalidate(); b.editor.recomputeTroncon(t)
                                }
                                b.engine.touch(DLayer.BORNE, d.editing)
                            } else {
                                val p = g as? Geom.Point ?: error("une borne est un point")
                                b.engine.touch(DLayer.BORNE, b.editor.createBorne(d.libelle.trim().ifEmpty { null }, p, pr, d.fictive))
                            }
                        }
                    }
                }
            }.exceptionOrNull()
            repo.perf["Enregistrement d'une ${if (d.kind == "BORNE") "borne" else "singularité"}"] = (System.nanoTime() - t0) / 1e6
            _ui.update {
                it.copy(
                    mode = Mode.NONE, draft = Draft(), message = err?.message ?: when {
                        d.kind == "BORNE" -> "Borne enregistrée : PR et bornes de référence du tronçon recalculés."
                        d.editing != null -> "Singularité modifiée."
                        else -> "Singularité enregistrée."
                    },
                )
            }
            d.editing?.let { openObjectSheet(d.kind.lowercase(), it) }
        }
    }

    /** Doublon probable → ajouter plutôt une observation au désordre existant. */
    fun saveAsObservation(dup: Duplicate) {
        val d = _ui.value.draft
        viewModelScope.launch {
            repo.edit { b ->
                b.editor.addObservation(dup.uuid, obsValues(d) + ("description" to d.description.trim().ifEmpty { null }), photoInputs(d)).also {
                    b.engine.touch(DLayer.DESORDRE, dup.uuid)
                }
            }
            _ui.update { it.copy(mode = Mode.NONE, draft = Draft(), duplicates = null, message = "Observation ajoutée au désordre existant.") }
            openSheet(dup.uuid)
        }
    }

    fun dismissDuplicates() = _ui.update { it.copy(duplicates = null) }

    fun undoSaved() {
        val s = _ui.value.saved ?: return
        viewModelScope.launch {
            repo.edit { b -> b.editor.undo(s); b.engine.touch(DLayer.DESORDRE, s.desordreUuid); s.photoUuids.forEach { b.engine.touch(DLayer.PHOTO, it) } }
            _ui.update { it.copy(saved = null, message = "Saisie annulée.") }
        }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    // ------------------------------------------------------------------ fiche, modification

    /** « Annuler » n'est proposé que juste après la saisie, tant qu'on ne fait rien d'autre. */
    private fun dropUndo() { undoJob?.cancel(); _ui.update { it.copy(saved = null) } }

    fun openSheet(uuid: String) = viewModelScope.launch {
        dropUndo()
        val sheet = repo.read { b -> buildSheet(b.editor, b.db, uuid) } ?: return@launch
        _ui.update { it.copy(sheet = sheet, confirmDelete = false, statusEdit = false) }
    }

    /** Fiche d'une singularité ou d'une borne. */
    fun openObjectSheet(table: String, uuid: String) = viewModelScope.launch {
        dropUndo()
        val sheet = repo.read { b ->
            val l = _lists.value
            val def = fr.perso.debitsdoubsloue.digues.data.Schema.table(table)
            val f = b.db.query(table, def.cols.map { it.name } + listOf("date_debut", "date_fin"), "uuid=?", arrayOf(uuid)).firstOrNull() ?: return@read null
            val rep = f.str("troncon_id")?.let { t ->
                val tl = b.db.query("troncon", listOf("libelle"), "uuid=?", arrayOf(t)).firstOrNull()?.str("libelle") ?: "tronçon"
                val pr = ((f.attrs["pr"] ?: f.attrs["pr_debut"]) as? Number)?.toLong()
                "$tl · PR $pr" + (f.str("borne_ref_id")?.let { br ->
                    b.db.query("borne", listOf("libelle"), "uuid=?", arrayOf(br)).firstOrNull()?.str("libelle")?.let { " · ${(f.attrs["distance_borne"] as? Number)?.toLong()} m ${f.str("sens")} de $it" }
                } ?: "")
            }
            val rows = buildList {
                if (table == "singularite") {
                    l.lib(singTypes(f.str("classe")), f.str("type"))?.let { add(FicheRow("Type", it)) }
                    l.lib(l.cotes, f.str("cote"))?.let { add(FicheRow("Côté", it)) }
                    l.lib(l.positions, f.str("position"))?.let { add(FicheRow("Position", it)) }
                    (f.attrs["largeur"] as? Number)?.let { add(FicheRow("Largeur", "$it m")) }
                    (f.attrs["diametre"] as? Number)?.let { add(FicheRow("Diamètre", "$it m")) }
                    f.str("date_debut")?.let { add(FicheRow("Date de début", it)) }
                    f.str("description")?.let { add(FicheRow("Description", it)) }
                } else {
                    (f.attrs["pr"] as? Number)?.let { add(FicheRow("PR", "${it.toLong()} m")) }
                    add(FicheRow("Borne fictive", if ((f.attrs["fictive"] as? Number)?.toInt() == 1) "oui" else "non"))
                    f.str("commentaire")?.let { add(FicheRow("Commentaire", it)) }
                }
            }
            val photos = b.editor.photos("objet_id=?", arrayOf(uuid)).map { p -> PhotoRef(p.uuid, p.str("chemin") ?: "", p.str("legende"), p.str("cote"), p.str("orientation")) }
            DesordreSheet(
                uuid, table, f.str("libelle") ?: if (table == "borne") "Borne" else "Singularité",
                if (table == "borne") "Borne" else l.lib(l.classes, f.str("classe")) ?: "Singularité", null, "", rep, emptyList(), f.str("a_verifier"), rows, emptyList(),
                photos = photos,
            )
        } ?: return@launch
        _ui.update { it.copy(sheet = sheet, confirmDelete = false, statusEdit = false) }
    }

    private fun reopen(s: DesordreSheet) { if (s.table == "desordre") openSheet(s.uuid) else openObjectSheet(s.table, s.uuid) }

    // ------------------------------------------------------------------ photos d'une fiche

    fun openCameraForSheet() {
        val s = _ui.value.sheet ?: return
        gestureAt = System.nanoTime()
        _ui.update { it.copy(mode = Mode.CAMERA, cameraFor = Mode.NONE, photoTarget = s.table to s.uuid) }
    }

    fun showPhoto(p: PhotoRef?) = _ui.update { it.copy(photo = p) }

    fun updatePhoto(p: PhotoRef, legende: String?, cote: String?, orientation: String?) {
        val s = _ui.value.sheet
        viewModelScope.launch {
            repo.edit { b -> b.editor.updatePhoto(p.uuid, mapOf("legende" to legende?.trim()?.ifEmpty { null }, "cote" to cote, "orientation" to orientation)) }
            _ui.update { it.copy(photo = null, message = "Photo mise à jour.") }
            s?.let { reopen(it) }
        }
    }

    fun removePhoto(p: PhotoRef) {
        val s = _ui.value.sheet
        viewModelScope.launch {
            repo.edit { b -> b.db.softDelete("photo", p.uuid, "retrait photo"); b.engine.touch(DLayer.PHOTO, p.uuid) }
            _ui.update { it.copy(photo = null, message = "Photo retirée (conservée dans la base, marquée supprimée).") }
            s?.let { reopen(it) }
        }
    }

    fun closeSheet() = _ui.update { it.copy(sheet = null, confirmDelete = false, statusEdit = false) }

    private fun buildSheet(ed: fr.perso.debitsdoubsloue.digues.terrain.TerrainEditor, db: TerrainDb, uuid: String): DesordreSheet? {
        val d = ed.desordre(uuid) ?: return null
        val l = _lists.value
        val obs = ed.observations(uuid)
        val photos = ed.photosOfObservations(obs.map { it.uuid })
        val rep = d.str("troncon_id")?.let { t ->
            val tl = db.query("troncon", listOf("libelle"), "uuid=?", arrayOf(t)).firstOrNull()?.str("libelle") ?: "tronçon"
            val pr = (d.attrs["pr_debut"] as? Number)?.toLong()
            val prf = (d.attrs["pr_fin"] as? Number)?.toLong()
            val borne = d.str("borne_ref_id")?.let { b -> db.query("borne", listOf("libelle"), "uuid=?", arrayOf(b)).firstOrNull()?.str("libelle") }
            "$tl · PR $pr" + (if (prf != null && prf != pr) "–$prf" else "") +
                (borne?.let { " · ${(d.attrs["distance_borne"] as? Number)?.toLong()} m ${d.str("sens")} de $it" } ?: "")
        }
        val rows = buildList {
            l.lib(l.positions, d.str("position"))?.let { add(FicheRow("Position", it)) }
            l.lib(l.cotes, d.str("cote"))?.let { add(FicheRow("Côté", it)) }
            l.lib(l.sources, d.str("source"))?.let { add(FicheRow("Source", it)) }
            d.str("lieu_dit")?.let { add(FicheRow("Lieu-dit", it)) }
            d.str("date_debut")?.let { add(FicheRow("Date de début", it)) }
            d.str("date_fin")?.let { add(FicheRow("Date de fin", it)) }
            d.str("description")?.let { add(FicheRow("Description", it)) }
        }
        val cards = obs.map { o ->
            val lvl = UrgenceScale.levelOf(o.str("urgence"), l.urgences)
            val parts = listOfNotNull(
                l.lib(l.evolutions, o.str("evolution")), l.lib(l.origines, o.str("origine")),
                l.lib(l.suites, o.str("suite"))?.let { "suite : $it" }, o.str("observateur"), o.str("description"),
            )
            ObsCard(
                o.uuid, o.str("date")?.replace('T', ' ') ?: "", lvl, parts.joinToString(" · "),
                photos[o.uuid]?.map { p -> PhotoRef(p.uuid, p.str("chemin") ?: "", p.str("legende"), p.str("cote"), p.str("orientation")) } ?: emptyList(),
            )
        }
        return DesordreSheet(
            uuid, "desordre", l.lib(l.types, d.str("type")) ?: "Désordre (type à préciser)", l.lib(l.categories, d.str("categorie")) ?: "Catégorie à préciser",
            d.str("statut"), l.lib(l.statuts, d.str("statut")) ?: "Ouvert", rep, ed.missing(d.attrs, obs.firstOrNull()?.attrs), d.str("a_verifier"), rows, cards,
        )
    }

    /** « Modifier » : même formulaire, pré-rempli. La dernière observation peut être complétée (pas réécrite). */
    fun startEdit() {
        val sh = _ui.value.sheet ?: return
        if (sh.table != "desordre") { startEditOther(sh); return }
        val uuid = sh.uuid
        viewModelScope.launch {
            val draft = repo.read { b ->
                val d = b.editor.desordre(uuid) ?: return@read null
                val o = b.editor.observations(uuid).firstOrNull()
                val locked = buildSet { listOf("urgence", "origine", "suite", "evolution").forEach { k -> if (o?.str(k) != null) add(k) } }
                Draft(
                    editing = uuid, geom = d.geom, placement = "EXISTANT", categorie = d.str("categorie"), type = d.str("type"),
                    position = d.str("position"), cote = d.str("cote"), description = d.str("description") ?: "", source = d.str("source"),
                    lieuDit = d.str("lieu_dit") ?: "", dateDebut = d.str("date_debut") ?: "",
                    urgence = UrgenceScale.levelOf(o?.str("urgence"), _lists.value.urgences), origine = o?.str("origine"), suite = o?.str("suite"),
                    evolution = o?.str("evolution"), lockedObs = locked, lastObservation = o?.uuid,
                )
            } ?: return@launch
            _ui.update { it.copy(mode = Mode.FORM, draft = draft, sheet = null) }
        }
    }

    private fun startEditOther(sh: DesordreSheet) = viewModelScope.launch {
        val draft = repo.read { b ->
            val f = b.db.query(sh.table, fr.perso.debitsdoubsloue.digues.data.Schema.table(sh.table).cols.map { it.name }, "uuid=?", arrayOf(sh.uuid)).firstOrNull() ?: return@read null
            fun n(k: String) = (f.attrs[k] as? Number)?.let { v -> if (v.toDouble() % 1.0 == 0.0) v.toLong().toString() else v.toString() } ?: ""
            if (sh.table == "borne") Draft(kind = "BORNE", editing = sh.uuid, geom = f.geom, placement = "EXISTANT", libelle = f.str("libelle") ?: "", libelleAuto = false,
                prText = n("pr"), fictive = (f.attrs["fictive"] as? Number)?.toInt() == 1)
            else Draft(
                kind = "SINGULARITE", editing = sh.uuid, geom = f.geom, placement = "EXISTANT", classe = f.str("classe"), stype = f.str("type"),
                libelle = f.str("libelle") ?: "", libelleAuto = false, cote = f.str("cote"), position = f.str("position"), description = f.str("description") ?: "",
                largeur = n("largeur"), diametre = n("diametre"),
            )
        } ?: return@launch
        _ui.update { it.copy(mode = Mode.FORM, draft = draft, sheet = null) }
    }

    private fun saveEdit(d: Draft) = viewModelScope.launch {
        val uuid = d.editing ?: return@launch
        repo.edit { b ->
            b.db.tx {
                b.editor.updateAttributes("desordre", uuid, desordreValues(d))
                // compléter la dernière observation (champs vides seulement)
                val add = obsValues(d).filterKeys { it in listOf("urgence", "origine", "suite", "evolution") && it !in d.lockedObs }.filterValues { it != null }
                if (add.isNotEmpty() && d.lastObservation != null) b.editor.updateAttributes("observation", d.lastObservation, add)
                if (d.photos.isNotEmpty()) {
                    val obs = d.lastObservation ?: b.editor.addObservation(uuid, emptyMap())
                    photoInputs(d).forEach { p -> b.engine.touch(DLayer.PHOTO, b.editor.addPhoto(p, obs, "desordre", uuid)) }
                }
            }
            b.engine.touch(DLayer.DESORDRE, uuid)
        }
        _ui.update { it.copy(mode = Mode.NONE, draft = Draft(), message = "Désordre modifié.") }
        openSheet(uuid)
    }

    /** Nouvelle observation (date du jour) : urgence, évolution, suite, photos. */
    fun startObservation() {
        val s = _ui.value.sheet ?: return
        _ui.update { it.copy(mode = Mode.OBSERVATION, draft = Draft(editing = s.uuid), sheet = null) }
    }

    fun saveObservation() {
        val d = _ui.value.draft
        val uuid = d.editing ?: return
        viewModelScope.launch {
            repo.edit { b ->
                b.editor.addObservation(uuid, obsValues(d) + ("description" to d.description.trim().ifEmpty { null }), photoInputs(d)).also {
                    b.engine.touch(DLayer.DESORDRE, uuid)
                }
            }
            _ui.update { it.copy(mode = Mode.NONE, draft = Draft(), message = "Observation enregistrée.") }
            openSheet(uuid)
        }
    }

    fun startMove() { val s = _ui.value.sheet ?: return; _ui.update { it.copy(mode = Mode.MOVE, draft = Draft(kind = s.table.uppercase(), editing = s.uuid)) } }

    private fun moveTo(xy: DoubleArray) {
        val uuid = _ui.value.draft.editing ?: return
        val table = _ui.value.draft.kind.lowercase()
        val layer = when (table) { "singularite" -> DLayer.SINGULARITE; "borne" -> DLayer.BORNE; else -> DLayer.DESORDRE }
        viewModelScope.launch {
            repo.edit { b ->
                val old = b.db.query(table, emptyList(), "uuid=?", arrayOf(uuid)).firstOrNull()?.geom
                // une ligne se déplace en bloc (translation) ; un point est posé au nouvel endroit
                val g = when (old) {
                    is Geom.Line -> {
                        val c = old.bbox; val dx = xy[0] - (c.minX + c.maxX) / 2; val dy = xy[1] - (c.minY + c.maxY) / 2
                        Geom.Line(DoubleArray(old.xy.size) { i -> old.xy[i] + if (i % 2 == 0) dx else dy })
                    }
                    else -> Geom.Point(xy[0], xy[1])
                }
                b.editor.move(table, uuid, g)
                b.engine.touch(layer, uuid)
            }
            _ui.update { it.copy(mode = Mode.NONE, draft = Draft(), message = if (table == "borne") "Borne déplacée : PR et repères du tronçon recalculés." else "Objet déplacé : tronçon et PR recalculés.") }
            if (table == "desordre") openSheet(uuid) else openObjectSheet(table, uuid)
        }
    }

    fun toggleStatusEdit() = _ui.update { it.copy(statusEdit = !it.statusEdit) }

    fun setStatus(statut: String, dateFin: String?) {
        val uuid = _ui.value.sheet?.uuid ?: return
        viewModelScope.launch {
            val err = runCatching { repo.edit { b -> b.editor.setStatus(uuid, statut, dateFin); b.engine.touch(DLayer.DESORDRE, uuid) } }.exceptionOrNull()
            if (err != null) _ui.update { it.copy(message = err.message) } else openSheet(uuid)
        }
    }

    fun askDelete(on: Boolean) = _ui.update { it.copy(confirmDelete = on) }
    fun canDelete() = repo.base.value?.editor?.canDelete() ?: true

    fun delete() {
        val s = _ui.value.sheet ?: return
        val layer = when (s.table) { "singularite" -> DLayer.SINGULARITE; "borne" -> DLayer.BORNE; else -> DLayer.DESORDRE }
        viewModelScope.launch {
            val err = runCatching { repo.edit { b -> b.editor.delete(s.table, s.uuid); b.engine.touch(layer, s.uuid) } }.exceptionOrNull()
            _ui.update { it.copy(sheet = null, confirmDelete = false, message = err?.message ?: "Objet supprimé (conservé dans la base, marqué supprimé).") }
        }
    }

    fun showHistory() {
        val s = _ui.value.sheet ?: return
        viewModelScope.launch {
            val h = repo.read { b ->
                val obs = if (s.table == "desordre") b.editor.observations(s.uuid).map { it.uuid } else emptyList()
                (b.db.history(s.table, s.uuid) + obs.flatMap { b.db.history("observation", it) }).sortedByDescending { it.at }
            }
            _ui.update { it.copy(sheet = it.sheet?.copy(history = if (it.sheet.history == null) h else null)) }
        }
    }

    // ------------------------------------------------------------------ à compléter

    fun showToComplete(on: Boolean) = viewModelScope.launch {
        _ui.update { it.copy(toComplete = if (on) repo.read { b -> b.editor.toComplete() } else null) }
    }
}
