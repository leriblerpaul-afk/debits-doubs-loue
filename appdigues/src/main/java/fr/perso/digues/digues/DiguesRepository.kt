package fr.perso.digues.digues

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import fr.perso.digues.digues.bench.Generator
import fr.perso.digues.digues.data.TerrainDb
import fr.perso.digues.digues.geo.Geom
import fr.perso.digues.digues.io.GpkgReader
import fr.perso.digues.digues.io.ImportResult
import fr.perso.digues.digues.io.Importer
import fr.perso.digues.digues.io.Mapping
import fr.perso.digues.digues.io.Shapefile
import fr.perso.digues.digues.io.SourceLayer
import fr.perso.digues.digues.map.DLayer
import fr.perso.digues.digues.map.LayerEngine
import fr.perso.digues.digues.map.OfflineTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipInputStream

/** Base ouverte et son index de carte. */
class OpenBase(val db: TerrainDb, val engine: LayerEngine, val demo: Boolean, val openMillis: Long) {
    val editor = fr.perso.digues.digues.terrain.TerrainEditor(db)
    val documents = fr.perso.digues.digues.docs.Documents(db)
    val photos = fr.perso.digues.digues.terrain.PhotoStore(db.file.parentFile!!)
}

/**
 * Point d'entrée du module Digues & Terrain. Les données vivent dans `files/digues/` (exclu des
 * sauvegardes Android et du transfert d'appareil) : `terrain.gpkg` (base de travail) et
 * `demo/demo.gpkg` (jeu de test fictif, séparé pour ne jamais se mélanger aux vraies données).
 */
class DiguesRepository(private val context: Context) {
    val root = File(context.filesDir, "digues")
    private val workFile = File(root, "terrain.gpkg")
    private val demoFile = File(root, "demo/demo.gpkg")
    val backupDir = File(root, "sauvegardes")
    val offline = OfflineTiles(File(root, "fonds"))
    private val sp = context.getSharedPreferences("digues", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _base = MutableStateFlow<OpenBase?>(null)
    val base: StateFlow<OpenBase?> = _base

    /**
     * Changement des données de la base ouverte (import, annulation, modification en masse).
     * [version] augmente à chaque fois ; [fit] = emprise à cadrer (ouest, sud, est, nord) ou null.
     */
    data class DataChange(val version: Long, val fit: DoubleArray? = null)
    private val _changes = MutableStateFlow(DataChange(0))
    val changes: StateFlow<DataChange> = _changes

    /** Signale une modification des données : la carte recharge comptages, emprise et objets visibles. */
    fun notifyChanged(fitL93: DoubleArray? = null) {
        val fit = fitL93?.let { l93ToLonLat(it[0], it[1], it[2], it[3]) }
        _changes.value = DataChange(_changes.value.version + 1, fit)
    }

    /** Identifiant anonyme de l'appareil (aléatoire, créé une fois). */
    val deviceId: String get() = sp.getString("device_id", null) ?: UUID.randomUUID().toString().also { sp.edit().putString("device_id", it).apply() }
    var agent: String
        get() = sp.getString("agent", "") ?: ""
        set(v) { sp.edit().putString("agent", v).apply(); _base.value?.db?.user = v }
    var demoMode: Boolean
        get() = sp.getBoolean("demo", false)
        private set(v) { sp.edit().putBoolean("demo", v).apply() }

    init { offline.install() }

    /** GPS et boussole (démarrés par l'écran Digues). */
    val position by lazy { fr.perso.digues.digues.terrain.PositionSource(context) }

    /** Aimantation sur le tronçon le plus proche (m) ; 0 = désactivée. */
    var snapDistance: Double
        get() = sp.getFloat("snap", 30f).toDouble()
        set(v) { sp.edit().putFloat("snap", v.toFloat()).apply(); _base.value?.editor?.snapDistance = v }
    /** Distance maximale de rattachement à l'import (m). */
    var importDistance: Double
        get() = sp.getFloat("import_dist", 50f).toDouble()
        set(v) { sp.edit().putFloat("import_dist", v.toFloat()).apply() }
    /** Types de désordres utilisés récemment sur cet appareil (les plus récents d'abord). */
    var recentTypes: List<String>
        get() = sp.getString("recent_types", "")!!.split(',').filter { it.isNotBlank() }
        set(v) { sp.edit().putString("recent_types", v.take(8).joinToString(",")).apply() }

    /** Dernières mesures de réactivité (ms) : bouton → formulaire, bouton → appareil photo, enregistrement. */
    val perf = java.util.concurrent.ConcurrentHashMap<String, Double>()

    private fun refsJson() = context.assets.open("sirs_refs.json").bufferedReader().use { it.readText() }

    /** Ouvre la base courante (travail ou démo) et construit l'index spatial. */
    suspend fun open(): OpenBase = mutex.withLock { openLocked() }

    private suspend fun openLocked(): OpenBase = withContext(Dispatchers.IO) {
        _base.value?.let { if (it.demo == demoMode) return@withContext it else it.db.close() }
        val t0 = System.nanoTime()
        val db = TerrainDb.open(if (demoMode) demoFile else workFile, deviceId, ::refsJson)
        db.user = agent
        val engine = LayerEngine(db).also { it.rebuild() }
        OpenBase(db, engine, demoMode, (System.nanoTime() - t0) / 1_000_000).also {
            it.editor.snapDistance = snapDistance
            _base.value = it
        }
    }

    suspend fun setDemo(on: Boolean): OpenBase = mutex.withLock {
        demoMode = on
        openLocked()
    }

    fun demoExists() = demoFile.exists()

    /** (Re)génère le jeu de test fictif. Renvoie les durées d'écriture par table (ms). */
    suspend fun generateDemo(progress: (String) -> Unit): Map<String, Long> = mutex.withLock {
        withContext(Dispatchers.IO) {
            _base.value?.takeIf { it.demo }?.db?.close(); _base.value = null
            demoFile.parentFile?.listFiles()?.forEach { it.delete() }
            demoMode = true
            val db = TerrainDb.open(demoFile, deviceId, ::refsJson)
            db.user = "Agent fictif"
            val timings = Generator.generate(db, progress = progress)
            db.checkpoint(); db.close()
            timings
        }.also { openLocked() }
    }

    // ------------------------------------------------------------------ import

    data class Picked(val name: String, val bytes: ByteArray)

    /** Lit les fichiers choisis : un GeoPackage, un shapefile (.shp + .dbf + .prj + .cpg) ou un .zip les contenant. */
    suspend fun readSources(uris: List<Uri>): List<SourceLayer> = withContext(Dispatchers.IO) {
        val picked = ArrayList<Picked>()
        uris.forEach { u ->
            val name = displayName(u)
            val bytes = context.contentResolver.openInputStream(u)!!.use { it.readBytes() }
            if (name.endsWith(".zip", true)) {
                ZipInputStream(bytes.inputStream()).use { z ->
                    while (true) { val e = z.nextEntry ?: break; if (!e.isDirectory) picked += Picked(e.name.substringAfterLast('/'), z.readBytes()) }
                }
            } else picked += Picked(name, bytes)
        }
        val out = ArrayList<SourceLayer>()
        picked.filter { it.name.endsWith(".gpkg", true) }.forEach { p ->
            val tmp = File(context.cacheDir, "import_${System.nanoTime()}.gpkg")
            try { tmp.writeBytes(p.bytes); out += GpkgReader.layers(tmp) } finally { tmp.delete(); File(tmp.path + "-journal").delete() }
        }
        picked.filter { it.name.endsWith(".shp", true) }.forEach { shp ->
            val stem = shp.name.dropLast(4)
            fun sib(ext: String) = picked.firstOrNull { it.name.equals("$stem.$ext", true) }
            out += Shapefile.read(stem, shp.bytes, sib("dbf")?.bytes, sib("prj")?.bytes?.decodeToString(), sib("cpg")?.bytes?.decodeToString())
        }
        out
    }

    private fun displayName(u: Uri): String =
        context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: u.lastPathSegment?.substringAfterLast('/') ?: "fichier"

    suspend fun import(layer: SourceLayer, mapping: Mapping): ImportResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val b = openLocked()
            Importer.run(b.db, layer, mapping, importDistance).also { r ->
                b.engine.rebuild(); b.editor.invalidate()
                // tronçons ou bornes modifiés : PR et bornes de référence des objets recalculés
                if (mapping.target == fr.perso.digues.digues.io.Target.TRONCON || mapping.target == fr.perso.digues.digues.io.Target.BORNE) {
                    if (r.updated > 0 || mapping.target == fr.perso.digues.digues.io.Target.BORNE) b.editor.refreshAllReperage()
                }
            }
        }
    }.also { r -> notifyChanged(r.extent) }

    /** Aperçu d'un import (rien n'est écrit) : modifiés / nouveaux / inchangés. */
    suspend fun preview(layer: SourceLayer, mapping: Mapping): ImportResult = mutex.withLock {
        withContext(Dispatchers.IO) { Importer.preview(openLocked().db, layer, mapping, importDistance) }
    }

    /** Imports annulables de la base de travail (aucun pour le jeu de test). */
    suspend fun imports(): List<TerrainDb.ImportRecord> = withContext(Dispatchers.IO) { open().takeIf { !it.demo }?.db?.imports() ?: emptyList() }

    /** Annule un import (suppression logique de ses objets) et rafraîchit la carte. */
    suspend fun undoImport(journalId: Long): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val b = openLocked()
            b.db.undoImport(journalId).also { if (it > 0) { b.engine.rebuild(); b.editor.invalidate() } }
        }
    }.also { if (it > 0) notifyChanged() }

    // ------------------------------------------------------------------ saisie et modification sur le terrain

    /**
     * Écriture de terrain : exécutée hors du thread principal, puis la carte est mise à jour
     * objet par objet (sans reconstruire l'index) et l'écran est prévenu.
     */
    suspend fun <T> edit(touch: List<Pair<DLayer, String>> = emptyList(), block: (OpenBase) -> T): T {
        val (r, b) = mutex.withLock {
            withContext(Dispatchers.IO) {
                val b = openLocked()
                val r = block(b)
                touch.forEach { (l, u) -> b.engine.touch(l, u) }
                if (b.engine.pending() > 500) b.engine.rebuild()
                r to b
            }
        }
        notifyChanged()
        return r
    }

    /** Lecture hors du thread principal. */
    suspend fun <T> read(block: (OpenBase) -> T): T = withContext(Dispatchers.IO) { block(open()) }

    /** Copie une photo brute dans le dossier de la base (redimensionnée) ; renvoie son chemin relatif. */
    suspend fun storePhoto(raw: File): String = withContext(Dispatchers.IO) { open().photos.importJpeg(raw).also { raw.delete() } }

    // ------------------------------------------------------------------ documents

    /** Limite du cache local des documents (octets), 1 Go par défaut. */
    var docCacheLimit: Long
        get() = sp.getLong("doc_cache", 1_000_000_000L)
        set(v) { sp.edit().putLong("doc_cache", v).apply() }
    /** Documents épinglés (gardés sur le téléphone quoi qu'il arrive). */
    var pinnedDocs: Set<String>
        get() = sp.getStringSet("doc_pinned", emptySet()) ?: emptySet()
        set(v) { sp.edit().putStringSet("doc_pinned", v).apply() }

    /** Fichiers reçus par « Partager → Débits Doubs-Loue », en attente d'être classés. */
    val incoming = MutableStateFlow<List<Uri>>(emptyList())

    data class PickedFile(val name: String, val mime: String?, val size: Long?)

    fun describe(uri: Uri): PickedFile {
        var name: String? = null; var size: Long? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0); if (!c.isNull(1)) size = c.getLong(1) }
            }
        }
        val n = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document"
        return PickedFile(n, context.contentResolver.getType(uri), size)
    }

    /** Ajoute un document : copie du fichier dans le dossier de la base, fiche et rattachements. */
    suspend fun addDocument(uri: Uri, meta: Map<String, Any?>, links: List<fr.perso.digues.digues.docs.DocLink>): String {
        val f = describe(uri)
        return edit { b ->
            val st = context.contentResolver.openInputStream(uri)!!.use { b.documents.store(it, fr.perso.digues.digues.docs.FileNames.extension(f.name)) }
            val m = HashMap(meta)
            m["chemin"] = st.chemin; m["taille"] = st.taille; m["empreinte"] = st.empreinte; m["nom_fichier"] = f.name
            m["mime"] = f.mime?.takeIf { it != "application/octet-stream" } ?: fr.perso.digues.digues.docs.FileNames.mimeOf(f.name)
            if (m["auteur"] == null) m["auteur"] = agent.ifBlank { null }
            b.documents.add(m, links).also { b.documents.trimCache(docCacheLimit, pinnedDocs) }
        }
    }

    /** Ouverture d'un document : fichier local (marqué « récemment ouvert » pour le cache), ou null s'il n'est pas sur le téléphone. */
    suspend fun openDocument(uuid: String): File? = read { b ->
        b.documents.get(uuid)?.chemin?.let { c -> b.documents.file(c).takeIf { it.exists() }?.also { b.documents.touch(c) } }
    }

    suspend fun docCacheUsage(): Pair<Long, Int> = read { b -> b.documents.cacheEntries(pinnedDocs).let { l -> l.sumOf { it.bytes } to l.size } }

    // ------------------------------------------------------------------ sauvegardes et export

    /** Copie datée de la base de travail ; ne garde que les [keep] plus récentes. */
    suspend fun backup(keep: Int = 7): File? = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!workFile.exists()) return@withContext null
            _base.value?.takeIf { !it.demo }?.db?.checkpoint()
            backupDir.mkdirs()
            val dst = File(backupDir, "terrain_${LocalDate.now()}.gpkg")
            workFile.copyTo(dst, overwrite = true)
            backupDir.listFiles { f -> f.name.startsWith("terrain_") && f.name.endsWith(".gpkg") }!!
                .sortedByDescending { it.name }.drop(keep).forEach { it.delete() }
            dst
        }
    }

    /** Vrai si la base de travail contient déjà des objets (avant un transfert qui la remplacerait). */
    suspend fun hasWorkData(): Boolean = withContext(Dispatchers.IO) {
        if (!workFile.exists()) return@withContext false
        runCatching {
            val b = mutex.withLock { if (demoMode) null else openLocked() } ?: return@runCatching true
            DLayer.entries.sumOf { b.engine.count(it) } > 0
        }.getOrDefault(true)
    }

    /**
     * Reprise des données Digues de l'ancienne appli « Débits Doubs-Loue » (v2.x) : ZIP du dossier
     * `files/digues` (base, photos, documents, sauvegardes). La base actuelle éventuelle est d'abord
     * copiée dans les sauvegardes ; l'identifiant d'appareil est repris pour garder la traçabilité.
     */
    suspend fun restoreTransfer(input: java.io.InputStream, previousDeviceId: String?, previousAgent: String?): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            _base.value?.db?.close(); _base.value = null
            root.mkdirs()
            if (workFile.exists()) {
                backupDir.mkdirs()
                workFile.copyTo(File(backupDir, "terrain_avant_transfert_${LocalDate.now()}.gpkg"), overwrite = true)
            }
            listOf("", "-wal", "-shm", "-journal").forEach { File(workFile.path + it).delete() }
            listOf("photos", "documents").forEach { File(root, it).deleteRecursively() }
            val rootPath = root.canonicalPath + File.separator
            var n = 0
            java.util.zip.ZipInputStream(input).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val f = File(root, e.name).canonicalFile
                    if (!f.path.startsWith(rootPath)) continue // jamais hors du dossier
                    if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) }; n++ }
                }
            }
            previousDeviceId?.takeIf { it.isNotBlank() }?.let { sp.edit().putString("device_id", it).apply() }
            previousAgent?.takeIf { it.isNotBlank() && agent.isBlank() }?.let { sp.edit().putString("agent", it).apply() }
            demoMode = false
            openLocked()
            notifyChanged()
            n
        }
    }

    fun backups(): List<File> = backupDir.listFiles()?.filter { it.name.endsWith(".gpkg") }?.sortedByDescending { it.name } ?: emptyList()

    /**
     * Export pour QGIS : ZIP contenant le GeoPackage enrichi (codes SIRS + colonnes `*_libelle`, uuid,
     * vue `desordre_derniere_observation`) et les photos (chemins relatifs `photos/…`).
     */
    suspend fun exportCopy(): File = mutex.withLock {
        withContext(Dispatchers.IO) {
            val b = openLocked()
            b.db.checkpoint()
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.filter { it.name.endsWith(".zip") || it.name.endsWith(".gpkg") }?.forEach { it.delete() }
            val stem = (if (b.demo) "demo_fictive_" else "terrain_") + LocalDate.now()
            val copy = File(dir, "$stem.gpkg")
            b.db.file.copyTo(copy, overwrite = true)
            fr.perso.digues.digues.io.GpkgExport.enrich(copy)
            val zip = File(dir, "$stem.zip")
            fr.perso.digues.digues.io.GpkgExport.zip(copy, b.photos.dir, zip)
            copy.delete()
            zip
        }
    }

    suspend fun exportRefs(): File = withContext(Dispatchers.IO) {
        val b = open()
        File(File(context.cacheDir, "exports").apply { mkdirs() }, "listes_reference.csv").also { it.writeText("﻿" + b.db.exportRefsCsv()) }
    }

    suspend fun importRefs(uri: Uri): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString().removePrefix("﻿") }
            openLocked().db.importRefsCsv(text)
        }
    }.also { notifyChanged() }

    // ------------------------------------------------------------------ mesures

    data class Measure(val label: String, val millis: Double, val target: Double?)

    /**
     * Mesures sur la base ouverte (à lancer sur le téléphone avec le jeu de test) :
     * ouverture + index, affichage de l'emprise entière et d'une vue rapprochée, enregistrement d'un objet.
     */
    suspend fun benchmark(): List<Measure> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val out = ArrayList<Measure>()
            val b = openLocked()
            val t0 = System.nanoTime()
            b.engine.rebuild()
            out += Measure("Construction des index (${DLayer.entries.sumOf { b.engine.count(it) }} objets)", ms(t0), null)
            val ext = extent(b) ?: return@withContext out
            val all = DLayer.entries.toSet()
            var t = System.nanoTime()
            val s1 = b.engine.scene(ext[0], ext[1], ext[2], ext[3], 12.0, all)
            out += Measure("Vue d'ensemble z12, à froid (${s1.total} objets)", ms(t), 1000.0)
            t = System.nanoTime(); b.engine.scene(ext[0], ext[1], ext[2], ext[3], 12.0, all)
            out += Measure("Vue d'ensemble z12, en cache", ms(t), 16.0)
            // vue rapprochée centrée sur le milieu d'un tronçon (là où sont digues, bornes, désordres et parcelles)
            val mid = b.db.query("troncon", emptyList(), limit = 1).firstOrNull()?.geom?.bbox
            val ll = mid?.let { fr.perso.digues.digues.geo.Crs.lambert93.unproject((it.minX + it.maxX) / 2, (it.minY + it.maxY) / 2) }
            val cx = ll?.get(0) ?: (ext[0] + ext[2]) / 2; val cy = ll?.get(1) ?: (ext[1] + ext[3]) / 2
            val dLon = 0.012; val dLat = 0.008 // ≈ un écran de téléphone au zoom 15
            t = System.nanoTime()
            val s2 = b.engine.scene(cx - dLon, cy - dLat, cx + dLon, cy + dLat, 15.5, all)
            out += Measure("Vue rapprochée z15,5 avec parcelles, à froid (${s2.total} objets)", ms(t), 1000.0)
            t = System.nanoTime(); b.engine.scene(cx - dLon, cy - dLat, cx + dLon, cy + dLat, 15.5, all)
            out += Measure("Vue rapprochée z15,5, en cache", ms(t), 16.0)
            val tr = b.db.query("troncon", listOf("libelle"), limit = 1).firstOrNull()
            if (b.demo && tr != null) {
                t = System.nanoTime()
                val u = b.db.insert("desordre", mapOf("troncon_id" to tr.uuid, "description" to "Mesure (fictif)", "statut" to "OUVERT"), Geom.Point(Generator.X0, Generator.Y0))
                out += Measure("Enregistrement d'un désordre", ms(t), 200.0)
                b.db.softDelete("desordre", u)
            }
            out
        }
    }

    private fun ms(t0: Long) = (System.nanoTime() - t0) / 1e6

    /** Emprise (ouest, sud, est, nord) des tronçons, ou de toutes les couches à défaut. */
    fun extent(b: OpenBase): DoubleArray? {
        val boxes = listOf("troncon", "digue", "systeme_endiguement", "borne", "desordre").firstNotNullOfOrNull { t -> b.db.bboxes(t).second.takeIf { it.isNotEmpty() } } ?: return null
        return l93ToLonLat(boxes.minOf { it.minX }, boxes.minOf { it.minY }, boxes.maxOf { it.maxX }, boxes.maxOf { it.maxY })
    }

    /** Emprise Lambert-93 → (ouest, sud, est, nord) en degrés. */
    private fun l93ToLonLat(minX: Double, minY: Double, maxX: Double, maxY: Double): DoubleArray {
        val sw = fr.perso.digues.digues.geo.Crs.lambert93.unproject(minX, minY)
        val ne = fr.perso.digues.digues.geo.Crs.lambert93.unproject(maxX, maxY)
        val nw = fr.perso.digues.digues.geo.Crs.lambert93.unproject(minX, maxY)
        val se = fr.perso.digues.digues.geo.Crs.lambert93.unproject(maxX, minY)
        return doubleArrayOf(minOf(sw[0], nw[0]), minOf(sw[1], se[1]), maxOf(ne[0], se[0]), maxOf(ne[1], nw[1]))
    }
}
