package fr.perso.debitsdoubsloue.data

import fr.perso.debitsdoubsloue.data.local.HydroDao
import fr.perso.debitsdoubsloue.data.local.PiezoDao
import fr.perso.debitsdoubsloue.data.local.PiezoDayEntity
import fr.perso.debitsdoubsloue.data.local.PiezoEntity
import fr.perso.debitsdoubsloue.data.local.PiezoSeuilsEntity
import fr.perso.debitsdoubsloue.data.local.PiezoTrEntity
import fr.perso.debitsdoubsloue.data.local.SyncEntity
import fr.perso.debitsdoubsloue.data.model.DefaultPiezos
import fr.perso.debitsdoubsloue.data.model.PiezoDef
import fr.perso.debitsdoubsloue.data.remote.ChroniqueDto
import fr.perso.debitsdoubsloue.data.remote.PiezoApi
import fr.perso.debitsdoubsloue.data.remote.PiezoStationDto
import fr.perso.debitsdoubsloue.stats.DailyValue
import fr.perso.debitsdoubsloue.stats.NappeClass
import fr.perso.debitsdoubsloue.stats.PiezoStats
import fr.perso.debitsdoubsloue.stats.PiezoStatsResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class PiezoDay(val date: LocalDate, val level: Double, val depth: Double?)

/** Dernière mesure connue (temps réel horaire ou journalière). */
data class PiezoLatest(val epochSec: Long, val level: Double, val depth: Double?, val realtime: Boolean)

data class PiezoSnapshot(
    val def: PiezoDef,
    val latest: PiezoLatest?,
    /** Variation sur 7 jours (m). */
    val change7d: Double?,
    val spark: List<Point>,
    val cls: NappeClass?,
    /** Part des années passées plus basses à la même date. */
    val quantile: Double?,
)

class PiezoRepository(
    private val dao: PiezoDao,
    private val syncDao: HydroDao,
    private val api: PiezoApi = PiezoApi.instance,
) {
    private val locks = ConcurrentHashMap<String, Mutex>()
    private fun lock(k: String) = locks.getOrPut(k) { Mutex() }
    private val deptCache = ConcurrentHashMap<String, List<PiezoStationDto>>()
    private val infoCache = ConcurrentHashMap<String, PiezoStationDto>()
    private val statsCache = ConcurrentHashMap<String, Pair<Long, PiezoStatsResult>>()
    private val seedLock = Mutex()

    // ------------------------------------------------------------------ piézomètres suivis

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        seedLock.withLock {
            if (syncDao.sync("piezo-seeded") != null) return@withLock
            if (dao.count() == 0) dao.putPiezos(DefaultPiezos.piezos.mapIndexed { i, p -> p.toEntity(i) })
            syncDao.putSync(SyncEntity("piezo-seeded", System.currentTimeMillis(), null))
        }
    }

    fun observePiezos(): Flow<List<PiezoDef>> = dao.observePiezos().onStart { ensureSeeded() }.map { l -> l.map { it.toDef() } }

    suspend fun piezos(): List<PiezoDef> { ensureSeeded(); return withContext(Dispatchers.IO) { dao.piezos().map { it.toDef() } } }

    suspend fun piezo(id: String): PiezoDef? {
        ensureSeeded()
        return withContext(Dispatchers.IO) { dao.piezo(id)?.toDef() } ?: DefaultPiezos.piezos.firstOrNull { it.bssId == id }
    }

    suspend fun add(def: PiezoDef) = withContext(Dispatchers.IO) {
        ensureSeeded()
        val list = dao.piezos().map { it.toDef() }.filter { it.bssId != def.bssId }.toMutableList()
        val last = list.indexOfLast { it.group.equals(def.group, ignoreCase = true) }
        list.add(if (last >= 0) last + 1 else list.size, def)
        dao.putPiezos(list.mapIndexed { i, p -> p.toEntity(i) })
    }

    suspend fun update(def: PiezoDef) = withContext(Dispatchers.IO) {
        val e = dao.piezo(def.bssId) ?: return@withContext
        dao.putPiezos(listOf(def.toEntity(e.position)))
    }

    suspend fun reorder(list: List<PiezoDef>) = withContext(Dispatchers.IO) {
        dao.putPiezos(list.mapIndexed { i, p -> p.toEntity(i) })
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        dao.deletePiezo(id); dao.deleteDays(id); dao.deleteTr(id); dao.deleteSeuils(id)
        syncDao.deleteSync("pz:%:$id")
        statsCache.remove(id)
    }

    /** Tous les piézomètres d'un département (référentiel ADES via Hub'Eau), mis en cache le temps de la session. */
    suspend fun department(dep: String): List<PiezoStationDto> = withContext(Dispatchers.IO) {
        deptCache[dep] ?: api.stations(departement = dep).data.also { deptCache[dep] = it }
    }

    suspend fun stationInfo(id: String): PiezoStationDto? = withContext(Dispatchers.IO) {
        infoCache[id] ?: api.stations(bssId = id, size = 1).data.firstOrNull()?.also { infoCache[id] = it }
    }

    // ------------------------------------------------------------------ mesures

    suspend fun hasFullChronicle(id: String): Boolean = withContext(Dispatchers.IO) { syncDao.sync("pz:full:$id") != null }

    /**
     * Met à jour un piézomètre. Chronique complète si [allowFull] et pas encore en mémoire
     * (≈ 50 à 100 Ko compressés), sinon seulement les jours manquants. Temps réel : derniers jours.
     */
    suspend fun refresh(def: PiezoDef, allowFull: Boolean) = withContext(Dispatchers.IO) {
        val id = def.bssId
        lock(id).withLock {
            val full = syncDao.sync("pz:full:$id") != null
            val last = dao.lastDay(id)?.day
            val today = LocalDate.now(ZoneOffset.UTC)
            val from: LocalDate? = when {
                !full && allowFull -> null
                last == null -> today.minusDays(400)
                else -> LocalDate.ofEpochDay(last - 30)
            }
            val days = fetchChroniques(id, from?.toString())
            if (days.isNotEmpty()) days.chunked(5000).forEach { dao.putDays(it) }
            if (from == null) syncDao.putSync(SyncEntity("pz:full:$id", System.currentTimeMillis(), null))
            statsCache.remove(id)

            // Temps réel horaire (si le piézomètre est télétransmis)
            runCatching {
                val lastTr = dao.lastTr(id)?.t
                val trFrom = maxOf(lastTr?.minus(6 * 3600) ?: 0, Instant.now().epochSecond - 4 * 86400)
                val trDate = Instant.ofEpochSecond(trFrom).atZone(ZoneOffset.UTC).toLocalDate().toString()
                val tr = api.chroniquesTr(id, trDate).data.mapNotNull { d ->
                    val v = d.niveau ?: return@mapNotNull null
                    val t = runCatching { Instant.parse(d.date).epochSecond }.getOrNull() ?: return@mapNotNull null
                    PiezoTrEntity(id, t, v, d.profondeur)
                }
                if (tr.isNotEmpty()) dao.putTr(tr)
            }
        }
    }

    /**
     * Mise à jour rapide de plusieurs piézomètres : 2 requêtes groupées (journalier + temps réel) au lieu de 2 par
     * piézomètre. Ceux dont l'historique complet n'est pas encore téléchargé passent par [refresh] (une fois).
     */
    suspend fun refreshMany(defs: List<PiezoDef>, allowFull: Boolean) = withContext(Dispatchers.IO) {
        val (ready, first) = defs.partition { syncDao.sync("pz:full:${it.bssId}") != null || !allowFull }
        first.forEach { runCatching { refresh(it, allowFull) } }
        if (ready.isEmpty()) return@withContext
        val ids = ready.map { it.bssId }
        val today = LocalDate.now(ZoneOffset.UTC)
        val from = ids.minOf { id -> dao.lastDay(id)?.day?.let { LocalDate.ofEpochDay(it - 30) } ?: today.minusDays(400) }
        val out = ArrayList<PiezoDayEntity>()
        var page = api.chroniques(ids.joinToString(","), from.toString(), fields = "bss_id,date_mesure,niveau_nappe_eau,profondeur_nappe")
        var guard = 0
        while (true) {
            page.data.forEach { d ->
                val id = d.bssId ?: return@forEach
                val v = d.niveau ?: return@forEach
                val day = runCatching { LocalDate.parse(d.date.take(10)).toEpochDay() }.getOrNull() ?: return@forEach
                out += PiezoDayEntity(id, day, v, d.profondeur)
            }
            val next = page.next ?: break
            if (page.data.isEmpty() || ++guard > 50) break
            page = api.chroniquesNext(next)
        }
        if (out.isNotEmpty()) out.distinctBy { it.bssId to it.day }.chunked(5000).forEach { dao.putDays(it) }
        ids.forEach { statsCache.remove(it) }
        runCatching {
            val trFrom = ids.minOf { id -> maxOf(dao.lastTr(id)?.t?.minus(6 * 3600) ?: 0, Instant.now().epochSecond - 4 * 86400) }
            val trDate = Instant.ofEpochSecond(trFrom).atZone(ZoneOffset.UTC).toLocalDate().toString()
            val tr = api.chroniquesTr(ids.joinToString(","), trDate, size = 20000, fields = "bss_id,date_mesure,niveau_eau_ngf,profondeur_nappe").data.mapNotNull { d ->
                val id = d.bssId ?: return@mapNotNull null
                val v = d.niveau ?: return@mapNotNull null
                val t = runCatching { Instant.parse(d.date).epochSecond }.getOrNull() ?: return@mapNotNull null
                PiezoTrEntity(id, t, v, d.profondeur)
            }
            if (tr.isNotEmpty()) dao.putTr(tr)
        }
    }

    private suspend fun fetchChroniques(id: String, from: String?): List<PiezoDayEntity> {
        val out = ArrayList<ChroniqueDto>()
        var page = api.chroniques(id, from)
        var guard = 0
        while (true) {
            out += page.data
            val next = page.next ?: break
            if (page.data.isEmpty() || ++guard > 50) break
            page = api.chroniquesNext(next)
        }
        return out.mapNotNull { d ->
            val v = d.niveau ?: return@mapNotNull null
            val day = runCatching { LocalDate.parse(d.date.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
            PiezoDayEntity(id, day, v, d.profondeur)
        }.associateBy { it.day }.values.toList()
    }

    suspend fun days(id: String, from: LocalDate? = null, to: LocalDate? = null): List<PiezoDay> = withContext(Dispatchers.IO) {
        dao.days(id, from?.toEpochDay() ?: Long.MIN_VALUE, to?.toEpochDay() ?: Long.MAX_VALUE)
            .map { PiezoDay(LocalDate.ofEpochDay(it.day), it.level, it.depth) }
    }

    suspend fun realtime(id: String, fromEpoch: Long): List<PiezoTrEntity> = withContext(Dispatchers.IO) { dao.tr(id, fromEpoch) }

    suspend fun latest(id: String): PiezoLatest? = withContext(Dispatchers.IO) {
        val tr = dao.lastTr(id)
        val d = dao.lastDay(id)
        val dayEpoch = d?.let { LocalDate.ofEpochDay(it.day).atTime(12, 0).toEpochSecond(ZoneOffset.UTC) }
        when {
            tr != null && (dayEpoch == null || tr.t >= dayEpoch) -> PiezoLatest(tr.t, tr.level, tr.depth, true)
            d != null -> PiezoLatest(dayEpoch!!, d.level, d.depth, false)
            else -> null
        }
    }

    /** Statistiques calculées sur toute la chronique (null tant qu'elle n'est pas téléchargée). */
    suspend fun stats(id: String): PiezoStatsResult? {
        if (!hasFullChronicle(id)) return null
        val lastDay = withContext(Dispatchers.IO) { dao.lastDay(id)?.day } ?: return null
        statsCache[id]?.takeIf { it.first == lastDay }?.let { return it.second }
        val daily = days(id).map { DailyValue(it.date, it.level) }
        val s = withContext(Dispatchers.Default) { PiezoStats.compute(daily) }
        statsCache[id] = lastDay to s
        return s
    }

    suspend fun snapshot(def: PiezoDef): PiezoSnapshot {
        val latest = latest(def.bssId)
        val recent = days(def.bssId, LocalDate.now().minusDays(120))
        val lastDaily = recent.lastOrNull()
        val weekAgo = lastDaily?.let { l -> recent.minByOrNull { abs(it.date.toEpochDay() - (l.date.toEpochDay() - 7)) } }
            ?.takeIf { lastDaily != null && abs(it.date.toEpochDay() - (lastDaily.date.toEpochDay() - 7)) <= 2 }
        val stats = stats(def.bssId)
        val situation = if (stats != null && latest != null) {
            PiezoStats.classify(latest.level, Instant.ofEpochSecond(latest.epochSec).atZone(ZoneOffset.UTC).toLocalDate(), stats)
        } else null
        return PiezoSnapshot(
            def = def,
            latest = latest,
            change7d = if (lastDaily != null && weekAgo != null) (latest?.level ?: lastDaily.level) - weekAgo.level else null,
            spark = recent.map { Point(it.date.toEpochDay() * 86400, it.level) },
            cls = situation?.first,
            quantile = situation?.second,
        )
    }

    // ------------------------------------------------------------------ seuils

    fun observeSeuils(id: String) = dao.observeSeuils(id)
    suspend fun saveSeuils(s: PiezoSeuilsEntity) = withContext(Dispatchers.IO) { dao.putSeuils(s) }

    private fun PiezoEntity.toDef() = PiezoDef(bssId, codeBss, commune, departement, nappe, shortName, groupName, altitude, latitude, longitude)
    private fun PiezoDef.toEntity(pos: Int) = PiezoEntity(bssId, codeBss, commune, departement, nappe, shortName, group, pos, altitude, latitude, longitude)
}
