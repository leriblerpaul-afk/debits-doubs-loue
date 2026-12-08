package fr.perso.debitsdoubsloue.ui.map

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/** Projection Web Mercator (pixels « monde » de 256 px au niveau 0). */
object WebMercator {
    fun worldX(lon: Double, zoom: Double) = (lon + 180.0) / 360.0 * 256.0 * 2.0.pow(zoom)
    fun worldY(lat: Double, zoom: Double): Double {
        val r = Math.toRadians(lat)
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * 256.0 * 2.0.pow(zoom)
    }
    fun lon(wx: Double, zoom: Double) = wx / (256.0 * 2.0.pow(zoom)) * 360.0 - 180.0
    fun lat(wy: Double, zoom: Double): Double {
        val n = PI - 2.0 * PI * wy / (256.0 * 2.0.pow(zoom))
        return Math.toDegrees(atan(0.5 * (exp(n) - exp(-n))))
    }
}

enum class BaseLayer(val label: String, val layer: String, val format: String, val maxZoom: Int) {
    GRIS("Plan gris", "GEOGRAPHICALGRIDSYSTEMS.PLANIGNV2", "image/png", 18),
    PLAN("Plan IGN", "GEOGRAPHICALGRIDSYSTEMS.PLANIGNV2", "image/png", 18),
    PHOTO("Photo", "ORTHOIMAGERY.ORTHOPHOTOS", "image/jpeg", 18),
}

/** État de la carte : centre et niveau de zoom (décimal). */
@Stable
class MapState(lon: Double, lat: Double, zoom: Double) {
    var lon by mutableDoubleStateOf(lon)
    var lat by mutableDoubleStateOf(lat)
    var zoom by mutableDoubleStateOf(zoom)
    var size by androidx.compose.runtime.mutableStateOf(IntSize.Zero)

    fun projector() = Projector(lon, lat, zoom, size)

    private var pendingFit: DoubleArray? = null
    /** Marges (px) réservées en haut et en bas (boutons, panneau) lors du cadrage. */
    var fitTop = 0f
    var fitBottom = 0f

    /** Cadre l'emprise dès que la taille de la carte est connue. */
    fun requestFit(w: Double, s: Double, e: Double, n: Double) {
        pendingFit = doubleArrayOf(w, s, e, n)
        if (size.width > 0) applyPendingFit()
    }

    fun applyPendingFit() {
        val f = pendingFit ?: return
        if (size.width == 0) return
        pendingFit = null
        fit(f[0], f[1], f[2], f[3])
    }

    /** Ajuste la vue pour contenir l'emprise (ouest, sud, est, nord). */
    fun fit(w: Double, s: Double, e: Double, n: Double, padPx: Float = 24f) {
        if (size.width == 0) return
        val spanX = WebMercator.worldX(e, 0.0) - WebMercator.worldX(w, 0.0)
        val spanY = WebMercator.worldY(s, 0.0) - WebMercator.worldY(n, 0.0)
        val availH = (size.height - fitTop - fitBottom - 2 * padPx).coerceAtLeast(100f)
        val z = min(log2((size.width - 2 * padPx) / spanX), log2(availH / spanY)).coerceIn(5.0, 16.0)
        // centre décalé pour tenir compte des marges haut/bas
        val cyWorld = (WebMercator.worldY(n, z) + WebMercator.worldY(s, z)) / 2 + (fitBottom - fitTop) / 2
        zoom = z
        lon = (w + e) / 2
        lat = WebMercator.lat(cyWorld, z)
    }
}

/** Conversion géographique ↔ écran pour un état de carte figé. */
class Projector(val lon: Double, val lat: Double, val zoom: Double, val size: IntSize) {
    private val cx = WebMercator.worldX(lon, zoom)
    private val cy = WebMercator.worldY(lat, zoom)
    fun toScreen(lon: Double, lat: Double) = Offset(
        (WebMercator.worldX(lon, zoom) - cx + size.width / 2.0).toFloat(),
        (WebMercator.worldY(lat, zoom) - cy + size.height / 2.0).toFloat(),
    )
    fun toLonLat(p: Offset) = WebMercator.lon(cx + p.x - size.width / 2.0, zoom) to WebMercator.lat(cy + p.y - size.height / 2.0, zoom)
}

/** Chargeur de tuiles IGN (cache disque HTTP + cache mémoire). */
object IgnTiles {
    private val cache = LruCache<String, ImageBitmap>(96)
    @Volatile var loaded = 0; private set
    @Volatile var failed = 0; private set
    @Volatile var lastError: String? = null; private set
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val sem = Semaphore(6)
    @Volatile private var client: okhttp3.OkHttpClient? = null
    /** Fond de carte hors ligne (MBTiles) consulté avant le réseau : (couche WMTS, z, x, y) → octets de la tuile. */
    @Volatile var offline: ((String, Int, Int, Int) -> ByteArray?)? = null

    fun init(cacheDir: File) {
        if (client != null) return
        client = Network.client.newBuilder().cache(Cache(File(cacheDir, "tiles"), 80L * 1024 * 1024)).build()
    }

    fun url(layer: BaseLayer, z: Int, x: Int, y: Int) =
        "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=${layer.layer}&STYLE=normal" +
            "&TILEMATRIXSET=PM&TILEMATRIX=$z&TILEROW=$y&TILECOL=$x&FORMAT=${layer.format}"

    fun get(key: String): ImageBitmap? = cache.get(key)

    @Volatile var requested = 0; private set
    @Volatile var lastDraw: String? = null
    fun debugState() = "dessin[$lastDraw] demandées=$requested en cours=${pending.size} chargées=$loaded échecs=$failed erreur=$lastError"

    fun request(scope: CoroutineScope, layer: BaseLayer, z: Int, x: Int, y: Int, onLoaded: () -> Unit) {
        val key = "${layer.layer}/$z/$x/$y"
        if (cache.get(key) != null || !pending.add(key)) return
        requested++
        scope.launch {
            try {
                sem.withPermit {
                    val bmp = withContext(Dispatchers.IO) {
                        offline?.invoke(layer.layer, z, x, y)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) }?.let { return@withContext it }
                        val c = client ?: Network.client
                        c.newCall(Request.Builder().url(url(layer, z, x, y)).build()).execute().use { r ->
                            if (!r.isSuccessful) { lastError = "HTTP ${r.code}"; null }
                            else r.body?.bytes()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) ?: run { lastError = "décodage"; null } }
                        }
                    }
                    if (bmp != null) { cache.put(key, bmp.asImageBitmap()); loaded++; onLoaded() } else failed++
                }
            } catch (e: Exception) {
                failed++; lastError = e.javaClass.simpleName + ": " + e.message
            } finally { pending.remove(key) }
        }
    }
}

/** Tuiles (z, x, y) nécessaires pour couvrir l'écran. */
fun visibleTiles(lon: Double, lat: Double, zoom: Double, size: IntSize, maxZoom: Int): List<Triple<Int, Int, Int>> {
    if (size.width == 0 || size.height == 0) return emptyList()
    val z = floor(zoom).toInt().coerceIn(0, maxZoom)
    val scale = 2.0.pow(zoom - z)
    val tileSize = 256.0 * scale
    val left = WebMercator.worldX(lon, z.toDouble()) * scale - size.width / 2
    val top = WebMercator.worldY(lat, z.toDouble()) * scale - size.height / 2
    val n = 1 shl z
    val out = ArrayList<Triple<Int, Int, Int>>()
    for (ty in floor(top / tileSize).toInt()..floor((top + size.height) / tileSize).toInt()) {
        if (ty !in 0 until n) continue
        for (tx in floor(left / tileSize).toInt()..floor((left + size.width) / tileSize).toInt()) out += Triple(z, ((tx % n) + n) % n, ty)
    }
    return out
}

private val GREY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.1f) })

/**
 * Carte à tuiles IGN (Web Mercator) : déplacement et zoom à deux doigts, toucher → [onTap].
 * [overlay] dessine les couches par-dessus, avec le projecteur courant.
 */
@Composable
fun TileMap(
    state: MapState,
    base: BaseLayer,
    modifier: Modifier = Modifier,
    onTap: (Double, Double) -> Unit = { _, _ -> },
    onLongPress: ((Double, Double) -> Unit)? = null,
    overlay: DrawScope.(Projector) -> Unit = {},
    attribution: String = "© IGN",
    content: @Composable BoxScope.() -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { IgnTiles.init(ctx.cacheDir) }
    // Demande des tuiles visibles dès que la vue change (indépendamment du dessin).
    val needed by remember(base) {
        androidx.compose.runtime.derivedStateOf { visibleTiles(state.lon, state.lat, state.zoom, state.size, base.maxZoom) }
    }
    LaunchedEffect(needed, base) {
        needed.forEach { (z, x, y) -> IgnTiles.request(scope, base, z, x, y) { tick++ } }
    }
    Box(
        modifier
            .clipToBounds() // les tuiles débordent de l'écran : ne jamais dessiner par-dessus les onglets
            .background(Color(0xFFE9E7E2))
            .semantics { contentDescription = "Carte : $tick tuiles affichées" + (IgnTiles.lastError?.let { " ($it)" } ?: "") },
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .onSizeChanged { state.size = it; state.applyPendingFit() }
                .pointerInput(state) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val p = state.projector()
                        val (aLon, aLat) = p.toLonLat(centroid)
                        val newZoom = (state.zoom + log2(zoom.toDouble())).coerceIn(5.0, base.maxZoom.toDouble())
                        // garder le point sous les doigts immobile pendant le zoom, puis appliquer le déplacement
                        val ax = WebMercator.worldX(aLon, newZoom); val ay = WebMercator.worldY(aLat, newZoom)
                        val cx = ax - (centroid.x - state.size.width / 2.0) - pan.x
                        val cy = ay - (centroid.y - state.size.height / 2.0) - pan.y
                        state.zoom = newZoom
                        state.lon = WebMercator.lon(cx, newZoom)
                        state.lat = WebMercator.lat(cy, newZoom).coerceIn(-85.0, 85.0)
                    }
                }
                .pointerInput(state) {
                    detectTapGestures(
                        onLongPress = onLongPress?.let { lp -> { off: Offset -> val (lo, la) = state.projector().toLonLat(off); lp(lo, la) } },
                    ) { off -> val (lo, la) = state.projector().toLonLat(off); onTap(lo, la) }
                },
        ) {
            @Suppress("UNUSED_EXPRESSION") tick
            val z = floor(state.zoom).toInt().coerceIn(0, base.maxZoom)
            val scale = 2.0.pow(state.zoom - z)
            val tileSize = 256.0 * scale
            val cx = WebMercator.worldX(state.lon, z.toDouble()) * scale
            val cy = WebMercator.worldY(state.lat, z.toDouble()) * scale
            val left = cx - size.width / 2; val top = cy - size.height / 2
            val x0 = floor(left / tileSize).toInt(); val y0 = floor(top / tileSize).toInt()
            val x1 = floor((left + size.width) / tileSize).toInt(); val y1 = floor((top + size.height) / tileSize).toInt()
            val n = 1 shl z
            IgnTiles.lastDraw = "z=$z zoom=${state.zoom} lon=${state.lon} lat=${state.lat} x=$x0..$x1 y=$y0..$y1 taille=${size.width}x${size.height}"
            for (ty in y0..y1) for (tx in x0..x1) {
                if (ty !in 0 until n) continue
                val wx = ((tx % n) + n) % n
                val key = "${base.layer}/$z/$wx/$ty"
                val img = IgnTiles.get(key)
                val dx = (tx * tileSize - left).toFloat(); val dy = (ty * tileSize - top).toFloat()
                val sz = (tileSize + 0.75).toInt()
                if (img != null) {
                    drawImage(
                        img, dstOffset = IntOffset(dx.toInt(), dy.toInt()), dstSize = IntSize(sz, sz),
                        colorFilter = if (base == BaseLayer.GRIS) GREY else null,
                        alpha = if (base == BaseLayer.GRIS) 0.85f else 1f,
                    )
                } else {
                    IgnTiles.request(scope, base, z, wx, ty) { tick++ }
                }
            }
            overlay(state.projector())
        }
        Text(
            attribution,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF333333),
            modifier = Modifier.align(Alignment.BottomEnd).background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 4.dp, vertical = 1.dp),
        )
        content()
    }
}
