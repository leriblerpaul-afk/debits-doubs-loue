package fr.perso.debitsdoubsloue.meteo

import android.content.Context
import fr.perso.debitsdoubsloue.BuildConfig
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/** Modèles de prévision Météo-France. */
enum class Model(
    val label: String,
    val api: String,
    val service: String,
    /** Fenêtre la plus fine disponible. */
    val baseWindow: String,
    val baseStepMin: Int,
    /** Cadence des runs (h) et nombre minimal d'échéances pour considérer un run comme utilisable. */
    val runEveryH: Int,
    val minSteps: Int,
    val resolution: String,
) {
    AROMEPI("AROME-PI", "aromepi/1.0", "MF-NWP-HIGHRES-AROMEPI-001-FRANCE-WCS", "PT15M", 15, 1, 20, "maille 0,01° (≈ 1 km)"),
    AROME("AROME", "arome/1.0", "MF-NWP-HIGHRES-AROME-001-FRANCE-WCS", "PT1H", 60, 3, 40, "maille 0,01° (≈ 1 km)"),
    ARPEGE("ARPEGE", "arpege/1.0", "MF-NWP-GLOBAL-ARPEGE-01-EUROPE-WCS", "PT1H", 60, 6, 90, "maille 0,1° (≈ 10 km)"),
}

/** Run disponible : date et échéances publiées (secondes après le run) pour la fenêtre de base. */
data class RunInfo(val model: Model, val run: Instant, val steps: List<Long>, val checkedAt: Long = System.currentTimeMillis()) {
    val lastValid: Instant get() = run.plusSeconds(steps.maxOrNull() ?: 0)
}

/** Une image de la frise : cumul sur [durationMin] minutes se terminant à [end]. */
data class Frame(
    val end: Instant,
    val durationMin: Int,
    val source: String,
    val model: Model? = null,
    val run: Instant? = null,
    val window: String? = null,
    /** Index dans le fichier radar (cumuls 15 min). */
    val radarIndex: Int? = null,
) {
    val key: String get() = if (model != null) "${model.name}|$run|$window|$end" else "radar|$end"
    val past: Boolean get() = model == null
}

/** Données du relais radar (cumuls 15 min sur 6 h et horaires sur 72 h). */
class RadarPack(val ends: LongArray, val counts: IntArray, val grids: List<Grid>)

@Serializable
data class RadarIndex(val updated: String, val last_validity: String, val q15: List<RadarEntry>, val h1: List<RadarEntry>, val source: String = "")
@Serializable
data class RadarEntry(val end: Long, val n: Int)

/** Vigilance départementale (couleur max 1 vert … 4 rouge). */
data class Vigilance(val dept: String, val color: Int, val phenomena: List<String>, val period: String)

class MeteoRepository(private val context: Context, private val client: MeteoFranceClient) {
    private val cacheDir = File(context.cacheDir, "meteo").apply { mkdirs() }
    private val runs = ConcurrentHashMap<Model, RunInfo>()
    private val runLock = Mutex()
    private val memGrids = object : android.util.LruCache<String, Grid>(160) {}
    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH.mm.ss'Z'").withZone(ZoneOffset.UTC)
    private val isoFmt = DateTimeFormatter.ISO_INSTANT

    // ------------------------------------------------------------------ runs

    private fun coverageId(run: Instant, window: String) = "TOTAL_PRECIPITATION__GROUND_OR_WATER_SURFACE___${timeFmt.format(run)}_$window"
    private fun base(m: Model) = "${MeteoFranceClient.BASE}/${m.api}/wcs/${m.service}"

    /** Dernier run « suffisamment complet » (vérifié par DescribeCoverage, quelques Ko, mis en cache 15 min). */
    suspend fun latestRun(m: Model, force: Boolean = false): RunInfo? = runLock.withLock {
        runs[m]?.takeIf { !force && System.currentTimeMillis() - it.checkedAt < 15 * 60_000L }?.let { return it }
        val now = Instant.now().epochSecond
        val step = m.runEveryH * 3600L
        var best: RunInfo? = null
        for (k in 0..4) {
            val run = Instant.ofEpochSecond((now / step - k) * step)
            val steps = describeSteps(m, run, m.baseWindow) ?: continue
            val info = RunInfo(m, run, steps)
            if (steps.size >= m.minSteps) { best = info; break }
            if (best == null || steps.size > best.steps.size) best = info
        }
        best?.also { runs[m] = it }
    }

    private suspend fun describeSteps(m: Model, run: Instant, window: String): List<Long>? {
        val url = "${base(m)}/DescribeCoverage?service=WCS&version=2.0.1&coverageID=${coverageId(run, window)}"
        val (code, body) = client.raw(url)
        if (code == 401) throw MfError.InvalidKey()
        if (code == 403) throw MfError.NotSubscribed(m.label)
        if (code !in 200..299 || body == null) return null
        val xml = body.decodeToString()
        val coeff = Regex("coefficients>([^<]+)<").find(xml)?.groupValues?.get(1) ?: return null
        return coeff.trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
    }

    // ------------------------------------------------------------------ grilles

    private fun diskFile(key: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$h.grb")
    }

    /** Champ de précipitation (mm) d'un modèle, découpé sur l'emprise — cache mémoire puis disque, sinon téléchargement GRIB2. */
    suspend fun modelGrid(m: Model, run: Instant, window: String, time: Instant): Grid {
        val key = "${m.name}|$run|$window|$time"
        memGrids.get(key)?.let { return it }
        val f = diskFile(key)
        val bytes = withContext(Dispatchers.IO) { if (f.exists()) f.readBytes() else null } ?: run {
            val url = "${base(m)}/GetCoverage?service=WCS&version=2.0.1&coverageid=${coverageId(run, window)}" +
                "&subset=long(${MeteoArea.WEST},${MeteoArea.EAST})&subset=lat(${MeteoArea.SOUTH},${MeteoArea.NORTH})" +
                "&subset=time(${isoFmt.format(time)})&format=application/wmo-grib"
            client.get(url, m.label).also { b -> withContext(Dispatchers.IO) { f.writeBytes(b) } }
        }
        val g = withContext(Dispatchers.Default) {
            runCatching { Grib2.decode(bytes) }.getOrElse { f.delete(); throw it }
        }
        memGrids.put(key, g)
        return g
    }

    fun cachedGrid(key: String): Grid? = memGrids.get(key)

    /** Supprime les fichiers plus vieux que [days] jours. */
    suspend fun purge(days: Int) = withContext(Dispatchers.IO) {
        val limit = System.currentTimeMillis() - days * 86_400_000L
        cacheDir.listFiles()?.forEach { if (it.lastModified() < limit) it.delete() }
    }

    // ------------------------------------------------------------------ frise

    /**
     * Images futures selon la source : AUTO = AROME-PI (15 min, 0–6 h) puis AROME (1 h, jusqu'à 48 h)
     * puis ARPEGE (3 h, jusqu'à 96 h) ; AROME ou ARPEGE seuls sinon.
     */
    suspend fun futureFrames(source: String, now: Instant = Instant.now()): List<Frame> {
        val out = ArrayList<Frame>()
        var cursor = now
        fun add(info: RunInfo, window: String, stepS: Long, minEnd: Instant, maxEnd: Instant) {
            info.steps.filter { it % stepS == 0L }.forEach { s ->
                val end = info.run.plusSeconds(s)
                if (end > minEnd && end <= maxEnd) out += Frame(end, (stepS / 60).toInt(), info.model.label, info.model, info.run, window)
            }
        }
        val horizon48 = now.plusSeconds(48 * 3600)
        val horizon96 = now.plusSeconds(96 * 3600)
        if (source == "AUTO") {
            runCatching { latestRun(Model.AROMEPI) }.getOrNull()?.let { pi ->
                add(pi, "PT15M", 900, cursor, now.plusSeconds(6 * 3600))
                out.lastOrNull()?.let { cursor = it.end }
            }
            runCatching { latestRun(Model.AROME) }.getOrNull()?.let { a ->
                add(a, "PT1H", 3600, cursor, horizon48)
                out.lastOrNull()?.let { cursor = it.end }
            }
            runCatching { arpegeSteps() }.getOrNull()?.let { ar -> add(ar, "PT3H", 3 * 3600, cursor, horizon96) }
        } else if (source == "AROME") {
            latestRun(Model.AROME)?.let { add(it, "PT1H", 3600, now, horizon48) }
        } else {
            arpegeSteps()?.let { ar ->
                add(ar, "PT1H", 3600, now, horizon48)
                add(ar, "PT3H", 3 * 3600, out.lastOrNull()?.end ?: now, horizon96)
            }
        }
        return out.sortedBy { it.end }
    }

    private suspend fun arpegeSteps(): RunInfo? = latestRun(Model.ARPEGE)

    // ------------------------------------------------------------------ cumuls prévus

    /** Fenêtres glissantes disponibles (heures → code WCS). */
    private val rollingWindows = mapOf(1 to "PT1H", 3 to "PT3H", 6 to "PT6H", 12 to "PT12H", 24 to "P1D", 48 to "P2D", 72 to "P3D")

    data class Cumul(val grid: Grid, val start: Instant, val end: Instant, val label: String)

    /** Cumul prévu sur les [hours] prochaines heures (une seule requête grâce aux champs glissants). */
    suspend fun forecastCumul(hours: Int, source: String, now: Instant = Instant.now()): Cumul? {
        val window = rollingWindows[hours] ?: return null
        val startHour = Instant.ofEpochSecond((now.epochSecond / 3600 + 1) * 3600)
        val model = when {
            source == "ARPEGE" -> Model.ARPEGE
            hours > 48 -> Model.ARPEGE
            else -> Model.AROME
        }
        val info = latestRun(model) ?: return null
        var end = startHour.plusSeconds(hours * 3600L)
        if (end > info.lastValid) end = info.lastValid
        if (end.epochSecond - info.run.epochSecond < hours * 3600L) return null
        val g = modelGrid(model, info.run, window, end)
        return Cumul(g, end.minusSeconds(hours * 3600L), end, "${model.label} – run ${info.run}")
    }

    // ------------------------------------------------------------------ radar (relais GitHub)

    private val relayBase = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/radar-data"
    @Volatile private var radarIndex: RadarIndex? = null
    @Volatile private var q15: RadarPack? = null
    @Volatile private var h1: RadarPack? = null
    @Volatile private var radarCheckedAt = 0L

    data class RadarData(val index: RadarIndex, val q15: RadarPack, val h1: RadarPack)

    /** Données radar du relais (téléchargées au plus toutes les 4 minutes, quelques dizaines de Ko). */
    suspend fun radar(force: Boolean = false): RadarData? = withContext(Dispatchers.IO) {
        val cur = radarIndex
        if (!force && cur != null && q15 != null && h1 != null && System.currentTimeMillis() - radarCheckedAt < 4 * 60_000L) {
            return@withContext RadarData(cur, q15!!, h1!!)
        }
        val idx = runCatching { fetch("$relayBase/radar_index.json")?.let { Network.json.decodeFromString<RadarIndex>(it.decodeToString()) } }.getOrNull()
            ?: return@withContext cur?.let { RadarData(it, q15 ?: return@withContext null, h1 ?: return@withContext null) }
        radarCheckedAt = System.currentTimeMillis()
        if (cur?.updated != idx.updated || q15 == null || h1 == null) {
            q15 = fetch("$relayBase/radar_q15.bin.gz")?.let { parseRadar(it) } ?: q15
            h1 = fetch("$relayBase/radar_h1.bin.gz")?.let { parseRadar(it) } ?: h1
            radarIndex = idx
        }
        val a = q15; val b = h1
        if (a == null || b == null) null else RadarData(idx, a, b)
    }

    private fun fetch(url: String): ByteArray? = Network.client.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build())
        .execute().use { if (it.isSuccessful) it.body?.bytes() else null }

    /** Somme des cumuls radar horaires sur les [hours] dernières heures (heure en cours partielle incluse). */
    fun radarCumul(r: RadarData, hours: Int): Cumul? {
        val n = r.h1.grids.size
        if (n == 0) return null
        val from = (n - hours).coerceAtLeast(0)
        val take = r.h1.grids.subList(from, n)
        val sum = Grid.sum(take.map { g -> g.map { if (it.isNaN()) 0f else it } }) ?: return null
        val end = Instant.ofEpochSecond(r.h1.ends.last())
        // début réel : première heure de la fenêtre où le relais a des images
        val firstWithData = (from until n).firstOrNull { r.h1.counts[it] > 0 } ?: return null
        val start = Instant.ofEpochSecond(r.h1.ends[firstWithData] - 3600)
        val partial = start > end.minusSeconds(hours * 3600L)
        return Cumul(sum, start, end, if (partial) "Radar Météo-France (historique incomplet)" else "Radar Météo-France")
    }

    // ------------------------------------------------------------------ vigilance

    @Volatile private var vigi: Pair<Long, List<Vigilance>>? = null

    /** Vigilance du Doubs (25) et du Jura (39), mise en cache 30 minutes. */
    suspend fun vigilance(): List<Vigilance> {
        vigi?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000L }?.let { return it.second }
        val bytes = client.get("${MeteoFranceClient.BASE}/DPVigilance/v1/cartevigilance/encours", "Vigilance")
        val out = withContext(Dispatchers.Default) { parseVigilance(bytes.decodeToString()) }
        vigi = System.currentTimeMillis() to out
        return out
    }

    companion object {
        val PHENOMENA = mapOf(
            "1" to "vent", "2" to "pluie-inondation", "3" to "orages", "4" to "crues", "5" to "neige-verglas",
            "6" to "canicule", "7" to "grand froid", "8" to "avalanches", "9" to "vagues-submersion",
        )

        fun parseVigilance(json: String): List<Vigilance> {
            val root = Network.json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
            val product = root["product"] as kotlinx.serialization.json.JsonObject
            val periods = product["periods"] as kotlinx.serialization.json.JsonArray
            val out = ArrayList<Vigilance>()
            periods.forEach { pe ->
                val p = pe as kotlinx.serialization.json.JsonObject
                val label = if (p["echeance"].toString().contains("J1")) "demain" else "aujourd'hui"
                val domains = ((p["timelaps"] as kotlinx.serialization.json.JsonObject)["domain_ids"] as kotlinx.serialization.json.JsonArray)
                domains.forEach { de ->
                    val d = de as kotlinx.serialization.json.JsonObject
                    val id = d["domain_id"].toString().trim('"')
                    if (id != "25" && id != "39") return@forEach
                    val color = d["max_color_id"].toString().trim('"').toIntOrNull() ?: 1
                    val ph = (d["phenomenon_items"] as kotlinx.serialization.json.JsonArray).mapNotNull { it2 ->
                        val o = it2 as kotlinx.serialization.json.JsonObject
                        val c = o["phenomenon_max_color_id"].toString().trim('"').toIntOrNull() ?: 1
                        if (c >= 2) PHENOMENA[o["phenomenon_id"].toString().trim('"')] else null
                    }
                    out += Vigilance(id, color, ph, label)
                }
            }
            return out
        }

        /** Lecture du format binaire « RDR1 » produit par tools/radar_relay.py. */
        fun parseRadar(gz: ByteArray): RadarPack {
            val raw = GZIPInputStream(ByteArrayInputStream(gz)).readBytes()
            val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            require(String(raw, 0, 4, Charsets.US_ASCII) == "RDR1") { "format radar inconnu" }
            b.position(4)
            val w = b.int; val h = b.int; val n = b.int
            val west = b.double; val north = b.double; val d = b.double; b.int
            val ends = LongArray(n); val counts = IntArray(n)
            for (i in 0 until n) { ends[i] = b.long; counts[i] = b.short.toInt() }
            val grids = (0 until n).map {
                val v = FloatArray(w * h)
                for (k in 0 until w * h) {
                    val x = b.short.toInt() and 0xFFFF
                    v[k] = if (x == 65535) Float.NaN else x / 100f
                }
                Grid(w, h, west, north, d, d, v)
            }
            return RadarPack(ends, counts, grids)
        }
    }

}
