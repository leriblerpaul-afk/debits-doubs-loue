package fr.perso.debitsdoubsloue.vigicrues

import fr.perso.debitsdoubsloue.data.HydroRepository
import fr.perso.debitsdoubsloue.data.Point
import fr.perso.debitsdoubsloue.data.local.AlertRuleEntity
import fr.perso.debitsdoubsloue.data.local.HydroDao
import fr.perso.debitsdoubsloue.data.local.SyncEntity
import fr.perso.debitsdoubsloue.data.local.VcStationEntity
import fr.perso.debitsdoubsloue.data.local.VigicruesDao
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class VcStation(
    val code: String,
    val name: String,
    val river: String,
    val tronconCode: String,
    val tronconName: String,
    val prevision: Boolean,
    val floods: List<HistoricFlood>,
)

class VigicruesRepository(
    private val dao: VigicruesDao,
    private val syncDao: HydroDao,
    private val hydro: HydroRepository,
) {
    private val seedLock = Mutex()
    private val forecastCache = ConcurrentHashMap<String, Pair<Long, VcForecast>>()
    @Volatile private var vigiCache: Pair<Long, Pair<Instant?, Map<String, Pair<String, Int>>>>? = null
    @Volatile private var tronconsCache: List<Troncon>? = null
    private val floodSer = ListSerializer(HistoricFlood.serializer())

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        seedLock.withLock {
            if (syncDao.sync("vc-seeded") != null) return@withLock
            if (dao.count() == 0) {
                dao.putStations(DefaultVcStations.list.mapIndexed { i, d ->
                    VcStationEntity(d.code, d.name, d.river, d.troncon, d.tronconName, true, i)
                })
            }
            syncDao.putSync(SyncEntity("vc-seeded", System.currentTimeMillis(), null))
        }
    }

    private fun VcStationEntity.toModel() = VcStation(
        code, name, river, tronconCode, tronconName, prevision,
        floodsJson?.let { runCatching { Network.json.decodeFromString(floodSer, it) }.getOrNull() }.orEmpty(),
    )

    fun observeStations(): Flow<List<VcStation>> = dao.observeStations().onStart { ensureSeeded() }.map { l -> l.map { it.toModel() } }
    suspend fun stations(): List<VcStation> { ensureSeeded(); return withContext(Dispatchers.IO) { dao.stations().map { it.toModel() } } }
    suspend fun station(code: String): VcStation? = withContext(Dispatchers.IO) { dao.station(code)?.toModel() }

    /** Complète les crues historiques (une fois) depuis VigiCrues. */
    suspend fun ensureInfo(s: VcStation): VcStation {
        if (s.floods.isNotEmpty()) return s
        infoChecked += s.code
        val info = VigicruesApi.station(s.code) ?: return s
        val e = withContext(Dispatchers.IO) { dao.station(s.code) } ?: return s
        val upd = e.copy(
            river = info.river.ifBlank { e.river }, prevision = info.prevision,
            floodsJson = Network.json.encodeToString(floodSer, info.floods),
        )
        withContext(Dispatchers.IO) { dao.putStations(listOf(upd)) }
        return upd.toModel()
    }

    suspend fun add(code: String, name: String, troncon: Troncon) = withContext(Dispatchers.IO) {
        ensureSeeded()
        val info = runCatching { VigicruesApi.station(code) }.getOrNull()
        val list = dao.stations().filter { it.code != code }.toMutableList()
        val last = list.indexOfLast { it.tronconCode == troncon.code }
        val e = VcStationEntity(
            code, info?.name ?: name, info?.river ?: "", troncon.code, troncon.name, info?.prevision ?: false, 0,
            info?.floods?.let { Network.json.encodeToString(floodSer, it) },
        )
        list.add(if (last >= 0) last + 1 else list.size, e)
        dao.putStations(list.mapIndexed { i, s -> s.copy(position = i) })
    }

    suspend fun reorder(l: List<VcStation>) = withContext(Dispatchers.IO) {
        val byCode = dao.stations().associateBy { it.code }
        dao.putStations(l.mapIndexedNotNull { i, s -> byCode[s.code]?.copy(position = i) })
    }

    suspend fun rename(code: String, name: String) = withContext(Dispatchers.IO) {
        dao.station(code)?.let { dao.putStations(listOf(it.copy(name = name))) }
    }

    suspend fun remove(code: String) = withContext(Dispatchers.IO) {
        dao.deleteStation(code)
        dao.rules().filter { it.station == code }.forEach { dao.deleteRule(it.id) }
    }

    suspend fun followed(): Set<String> = withContext(Dispatchers.IO) { dao.stations().map { it.code }.toSet() }
    suspend fun tronconStations(code: String) = VigicruesApi.tronconStations(code)

    // ---------------------------------------------------------------- données

    /** Observations (Hub'Eau, mêmes données que VigiCrues, téléchargées par morceaux légers). */
    suspend fun observations(code: String, grandeur: String, hours: Long): List<Point> {
        val from = Instant.now().epochSecond - hours * 3600
        runCatching { hydro.refreshRealtime(code, grandeur, from) }
        return hydro.series(code, grandeur, from)
    }

    suspend fun forecast(code: String, grandeur: String, maxAgeMs: Long = 15 * 60_000L): VcForecast? {
        val key = "$code|$grandeur"
        forecastCache[key]?.takeIf { System.currentTimeMillis() - it.first < maxAgeMs }?.let { return it.second }
        val f = runCatching { VigicruesApi.forecast(code, grandeur) }.getOrNull() ?: return forecastCache[key]?.second
        forecastCache[key] = System.currentTimeMillis() to f
        return f
    }

    /** Dernière vigilance connue (sans appel réseau). */
    fun cachedVigilance(): Pair<Instant?, Map<String, Pair<String, Int>>>? = vigiCache?.second

    /** Stations dont on a déjà demandé la fiche VigiCrues pendant cette session (évite de redemander à chaque ouverture). */
    private val infoChecked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun needsInfo(s: VcStation) = s.floods.isEmpty() && s.code !in infoChecked

    suspend fun vigilance(maxAgeMs: Long = 5 * 60_000L): Pair<Instant?, Map<String, Pair<String, Int>>>? {
        vigiCache?.takeIf { System.currentTimeMillis() - it.first < maxAgeMs }?.let { return it.second }
        val v = runCatching { VigicruesApi.vigilance() }.getOrNull() ?: return vigiCache?.second
        vigiCache = System.currentTimeMillis() to v
        return v
    }

    suspend fun troncons(): List<Troncon> = tronconsCache ?: VigicruesApi.troncons().also { if (it.isNotEmpty()) tronconsCache = it }

    // ---------------------------------------------------------------- alertes

    fun observeRules() = dao.observeRules()
    fun observeRulesFor(code: String) = dao.observeRulesFor(code)
    suspend fun rules() = withContext(Dispatchers.IO) { dao.rules() }
    suspend fun saveRule(r: AlertRuleEntity) = withContext(Dispatchers.IO) { dao.putRule(r) }
    suspend fun deleteRule(id: Long) = withContext(Dispatchers.IO) { dao.deleteRule(id) }
    suspend fun vigiStates() = withContext(Dispatchers.IO) { dao.vigiStates().associate { it.troncon to it.level } }
    suspend fun saveVigiStates(m: Map<String, Int>) = withContext(Dispatchers.IO) {
        dao.putVigiStates(m.map { (k, v) -> fr.perso.debitsdoubsloue.data.local.VigiStateEntity(k, v) })
    }
}
