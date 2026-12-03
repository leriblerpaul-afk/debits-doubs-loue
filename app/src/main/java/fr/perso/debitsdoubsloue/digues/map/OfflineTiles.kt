package fr.perso.debitsdoubsloue.digues.map

import android.database.sqlite.SQLiteDatabase
import fr.perso.debitsdoubsloue.data.remote.Network
import fr.perso.debitsdoubsloue.ui.map.BaseLayer
import fr.perso.debitsdoubsloue.ui.map.IgnTiles
import fr.perso.debitsdoubsloue.ui.map.WebMercator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import kotlin.math.floor

/**
 * Fonds de carte IGN hors ligne, un fichier MBTiles par couche (format standard : lisible par QGIS / QField).
 * Les tuiles sont téléchargées pour une emprise et une plage de zooms choisies, puis servies avant le réseau.
 */
class OfflineTiles(private val dir: File) {
    private val dbs = HashMap<String, SQLiteDatabase>()

    private fun fileFor(layer: String) = File(dir, layer.substringAfterLast('.').lowercase() + ".mbtiles")

    @Synchronized
    private fun open(layer: String, create: Boolean): SQLiteDatabase? {
        dbs[layer]?.let { return it }
        val f = fileFor(layer)
        if (!f.exists() && !create) return null
        dir.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(f, null)
        db.execSQL("CREATE TABLE IF NOT EXISTS metadata (name TEXT PRIMARY KEY, value TEXT)")
        db.execSQL("CREATE TABLE IF NOT EXISTS tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB, PRIMARY KEY (zoom_level, tile_column, tile_row))")
        db.execSQL("INSERT OR IGNORE INTO metadata VALUES ('name', ?), ('format', ?), ('attribution', '© IGN')", arrayOf<Any?>(layer, if (layer.contains("ORTHO")) "jpg" else "png"))
        dbs[layer] = db
        return db
    }

    /** Branche le fond hors ligne sur le chargeur de tuiles. */
    fun install() {
        IgnTiles.offline = { layer, z, x, y -> get(layer, z, x, y) }
    }

    fun get(layer: String, z: Int, x: Int, y: Int): ByteArray? {
        val db = open(layer, false) ?: return null
        val row = (1 shl z) - 1 - y // MBTiles : rangées comptées depuis le sud (TMS)
        return db.rawQuery("SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?", arrayOf("$z", "$x", "$row"))
            .use { if (it.moveToFirst()) it.getBlob(0) else null }
    }

    data class Info(val layer: String, val tiles: Int, val bytes: Long)

    fun info(): List<Info> = BaseLayer.entries.map { it.layer }.distinct().mapNotNull { l ->
        val f = fileFor(l)
        if (!f.exists()) return@mapNotNull null
        val n = open(l, false)?.rawQuery("SELECT COUNT(*) FROM tiles", null)?.use { it.moveToFirst(); it.getInt(0) } ?: 0
        Info(l, n, f.length())
    }

    @Synchronized
    fun delete(layer: String) {
        dbs.remove(layer)?.close()
        fileFor(layer).delete()
    }

    companion object {
        /** Taille moyenne constatée d'une tuile (octets), pour l'estimation avant téléchargement. */
        fun avgTileBytes(layer: BaseLayer) = if (layer == BaseLayer.PHOTO) 28_000L else 14_000L

        fun tiles(w: Double, s: Double, e: Double, n: Double, zMin: Int, zMax: Int): List<Triple<Int, Int, Int>> {
            val out = ArrayList<Triple<Int, Int, Int>>()
            for (z in zMin..zMax) {
                val x0 = floor(WebMercator.worldX(w, z.toDouble()) / 256).toInt(); val x1 = floor(WebMercator.worldX(e, z.toDouble()) / 256).toInt()
                val y0 = floor(WebMercator.worldY(n, z.toDouble()) / 256).toInt(); val y1 = floor(WebMercator.worldY(s, z.toDouble()) / 256).toInt()
                for (x in x0..x1) for (y in y0..y1) out += Triple(z, x, y)
            }
            return out
        }
        const val MAX_TILES = 40_000
    }

    /** Télécharge les tuiles manquantes. [progress] (faites, total). Renvoie le nombre de tuiles en échec. */
    suspend fun download(layer: BaseLayer, list: List<Triple<Int, Int, Int>>, progress: (Int, Int) -> Unit): Int = withContext(Dispatchers.IO) {
        val db = open(layer.layer, true)!!
        val sem = Semaphore(4)
        var done = 0; var failed = 0
        val lock = Any()
        coroutineScope {
            list.chunked(200).forEach { chunk ->
                ensureActive()
                chunk.map { (z, x, y) ->
                    async {
                        sem.withPermit {
                            if (get(layer.layer, z, x, y) == null) {
                                val bytes = runCatching {
                                    Network.client.newCall(Request.Builder().url(IgnTiles.url(layer, z, x, y)).build()).execute()
                                        .use { r -> if (r.isSuccessful) r.body?.bytes() else null }
                                }.getOrNull()
                                synchronized(lock) {
                                    if (bytes != null) db.execSQL(
                                        "INSERT OR REPLACE INTO tiles VALUES (?,?,?,?)",
                                        arrayOf<Any?>(z, x, (1 shl z) - 1 - y, bytes),
                                    ) else failed++
                                }
                            }
                            synchronized(lock) { done++ }
                        }
                    }
                }.awaitAll()
                progress(done, list.size)
            }
        }
        failed
    }
}
