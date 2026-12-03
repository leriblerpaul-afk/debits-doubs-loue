package fr.perso.debitsdoubsloue.digues.map

import android.util.LruCache
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.BBox
import fr.perso.debitsdoubsloue.digues.geo.Crs
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.Merc
import fr.perso.debitsdoubsloue.digues.geo.RTree

/** Couche affichable : table, seuil de zoom, colonnes utiles à l'affichage. */
enum class DLayer(val table: String, val label: String, val one: String, val minZoom: Double, val cols: List<String>) {
    SYSTEME("systeme_endiguement", "Systèmes", "Système d'endiguement", 9.0, listOf("libelle")),
    PARCELLE("parcelle", "Parcelles", "Parcelle cadastrale", 15.0, listOf("section", "numero")),
    DIGUE("digue", "Digues", "Digue", 9.0, listOf("libelle")),
    TRONCON("troncon", "Tronçons", "Tronçon de gestion", 9.0, listOf("libelle")),
    BORNE("borne", "Bornes", "Borne", 14.0, listOf("libelle", "pr")),
    SINGULARITE("singularite", "Singularités", "Singularité", 13.0, listOf("classe", "type", "libelle", "a_verifier")),
    DESORDRE("desordre", "Désordres", "Désordre", 12.0, listOf("statut", "type", "a_verifier")),
    PHOTO("photo", "Photos", "Photo", 16.0, listOf("azimut")),
}

/** Objet prêt à dessiner : sommets en Mercator normalisé (0..1), calculés une seule fois. */
class MapFeature(
    val layer: DLayer,
    val fid: Long,
    val uuid: String,
    /** 0 point, 1 ligne, 2 polygone. */
    val kind: Int,
    val parts: List<FloatArray>,
    val attrs: Map<String, Any?>,
    val box: FloatArray, // minX, minY, maxX, maxY en Mercator normalisé
)

/** Contenu visible à un instant donné (calculé hors du thread principal). */
class Scene(val zoom: Double, val byLayer: Map<DLayer, List<MapFeature>>, val urgence: Map<String, String>, val millis: Long) {
    val total get() = byLayer.values.sumOf { it.size }
    companion object { val EMPTY = Scene(0.0, emptyMap(), emptyMap(), 0) }
}

/**
 * Index spatial des couches : un R-tree par table (construit à partir des seuls rectangles englobants),
 * puis lecture et conversion des géométries visibles seulement, mises en cache (LRU).
 */
class LayerEngine(private val db: TerrainDb) {
    private class Idx(val tree: RTree, val size: Int)
    private val indexes = HashMap<DLayer, Idx>()
    private val cache = HashMap<DLayer, LruCache<Long, MapFeature>>()
    /** Objets créés ou déplacés depuis la construction de l'index (cherchés en plus du R-tree). */
    private val extra = HashMap<DLayer, HashMap<Long, BBox>>()
    /** Objets supprimés depuis la construction de l'index. */
    private val hidden = HashMap<DLayer, HashSet<Long>>()
    @Volatile var urgence: Map<String, String> = emptyMap(); private set
    var buildMillis = 0L; private set

    /** (Re)construit les index. À appeler après chaque import ou modification en masse. */
    fun rebuild() {
        val t0 = System.nanoTime()
        synchronized(this) {
            indexes.clear(); cache.clear(); extra.clear(); hidden.clear()
            DLayer.entries.forEach { l ->
                val (ids, boxes) = db.bboxes(l.table)
                indexes[l] = Idx(RTree.build(ids, boxes), ids.size)
                cache[l] = LruCache(if (l == DLayer.PARCELLE) 6000 else 4000)
            }
        }
        refreshUrgence()
        buildMillis = (System.nanoTime() - t0) / 1_000_000
    }

    /** Urgence de la dernière observation de chaque désordre (pour la couleur). */
    fun refreshUrgence() {
        val m = HashMap<String, String>()
        db.db.rawQuery(
            "SELECT desordre_id, urgence FROM observation WHERE supprime=0 AND urgence IS NOT NULL ORDER BY date",
            null,
        ).use { c -> while (c.moveToNext()) m[c.getString(0) ?: continue] = c.getString(1) }
        urgence = m
    }

    fun count(l: DLayer) = synchronized(this) { (indexes[l]?.size ?: 0) + (extra[l]?.size ?: 0) - (hidden[l]?.size ?: 0) }

    /**
     * Mise à jour immédiate d'un objet créé, modifié ou déplacé (sans reconstruire l'index : < 1 ms).
     * Supprimé (supprime=1) → masqué.
     */
    fun touch(l: DLayer, uuid: String) {
        val row = db.db.rawQuery("SELECT fid, supprime, substr(geom, 1, 40) FROM ${l.table} WHERE uuid=?", arrayOf(uuid)).use { c ->
            if (c.moveToFirst()) Triple(c.getLong(0), c.getInt(1) == 1, if (c.isNull(2)) null else c.getBlob(2)) else null
        } ?: return
        val (fid, deleted, head) = row
        val box = head?.let { fr.perso.debitsdoubsloue.digues.geo.GpkgGeom.bbox(it) }
        synchronized(this) {
            cache[l]?.remove(fid)
            if (deleted || box == null) { extra[l]?.remove(fid); hidden.getOrPut(l) { HashSet() } += fid }
            else { hidden[l]?.remove(fid); extra.getOrPut(l) { HashMap() }[fid] = box }
        }
        if (l == DLayer.DESORDRE) refreshUrgence()
    }

    /** Nombre d'objets ajoutés depuis la dernière construction (au-delà d'un seuil, reconstruire). */
    fun pending() = synchronized(this) { extra.values.sumOf { it.size } }

    /** Emprise Lambert-93 couvrant une emprise géographique (ouest, sud, est, nord). */
    fun l93Box(w: Double, s: Double, e: Double, n: Double): BBox {
        val pts = listOf(w to s, w to n, e to s, e to n, (w + e) / 2 to s, (w + e) / 2 to n)
            .map { (lo, la) -> Crs.lambert93.project(lo, la) }
        return BBox(pts.minOf { it[0] }, pts.minOf { it[1] }, pts.maxOf { it[0] }, pts.maxOf { it[1] })
    }

    /** Objets visibles des couches demandées, en respectant les seuils de zoom. */
    fun scene(
        w: Double, s: Double, e: Double, n: Double, zoom: Double, visible: Set<DLayer>, maxPerLayer: Int = 8000,
        filter: (MapFeature) -> Boolean = { true },
    ): Scene {
        val t0 = System.nanoTime()
        val box = l93Box(w, s, e, n)
        val out = LinkedHashMap<DLayer, List<MapFeature>>()
        for (l in DLayer.entries) {
            if (l !in visible || zoom < l.minZoom) continue
            val (idx, lru) = synchronized(this) { (indexes[l] ?: continue) to cache.getValue(l) }
            val ids = idx.tree.search(box)
            synchronized(this) {
                extra[l]?.forEach { (fid, b) -> if (b.intersects(box) && fid !in ids) ids += fid }
                hidden[l]?.let { h -> if (h.isNotEmpty()) ids.removeAll(h) }
            }
            if (ids.size > maxPerLayer) ids.subList(maxPerLayer, ids.size).clear()
            val list = ArrayList<MapFeature>(ids.size)
            val missing = ArrayList<Long>()
            for (id in ids) { val f = lru.get(id); if (f != null) list += f else missing += id }
            if (missing.isNotEmpty()) {
                db.features(l.table, missing, l.cols).forEach { f ->
                    val g = f.geom ?: return@forEach
                    val mf = toMap(l, f.fid, f.uuid, g, f.attrs)
                    lru.put(f.fid, mf); list += mf
                }
            }
            out[l] = list.filter(filter)
        }
        return Scene(zoom, out, urgence, (System.nanoTime() - t0) / 1_000_000)
    }

    fun feature(l: DLayer, fid: Long): MapFeature? = cache[l]?.get(fid)

    companion object {
        fun toMap(l: DLayer, fid: Long, uuid: String, g: Geom, attrs: Map<String, Any?>): MapFeature {
            val kind = when (g) {
                is Geom.Point -> 0
                is Geom.Line -> 1
                is Geom.Polygon -> 2
                is Geom.Multi -> when (g.kind) { 4 -> 0; 5 -> 1; else -> 2 }
            }
            val parts = when (g) {
                is Geom.Point -> listOf(doubleArrayOf(g.x, g.y))
                is Geom.Line -> listOf(g.xy)
                is Geom.Polygon -> g.rings
                is Geom.Multi -> g.parts.flatMap { p ->
                    when (p) { is Geom.Point -> listOf(doubleArrayOf(p.x, p.y)); is Geom.Line -> listOf(p.xy); is Geom.Polygon -> p.rings; else -> emptyList() }
                }
            }.map { Merc.fromL93(it) }
            var a = Float.MAX_VALUE; var b = Float.MAX_VALUE; var c = -Float.MAX_VALUE; var d = -Float.MAX_VALUE
            parts.forEach { p -> var i = 0; while (i < p.size) { a = minOf(a, p[i]); c = maxOf(c, p[i]); b = minOf(b, p[i + 1]); d = maxOf(d, p[i + 1]); i += 2 } }
            return MapFeature(l, fid, uuid, kind, parts, attrs, floatArrayOf(a, b, c, d))
        }
    }
}
