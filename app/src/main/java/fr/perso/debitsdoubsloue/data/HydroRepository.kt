package fr.perso.debitsdoubsloue.data

import fr.perso.debitsdoubsloue.data.local.ElabEntity
import fr.perso.debitsdoubsloue.data.local.HydroDao
import fr.perso.debitsdoubsloue.data.local.ObsEntity
import fr.perso.debitsdoubsloue.data.local.OfficialEntity
import fr.perso.debitsdoubsloue.data.local.StationEntity
import fr.perso.debitsdoubsloue.data.local.StatsEntity
import fr.perso.debitsdoubsloue.data.local.SyncEntity
import fr.perso.debitsdoubsloue.data.model.DefaultStations
import fr.perso.debitsdoubsloue.data.model.StationDef
import fr.perso.debitsdoubsloue.data.remote.ElabDto
import fr.perso.debitsdoubsloue.data.remote.HubEauApi
import fr.perso.debitsdoubsloue.data.remote.Network
import fr.perso.debitsdoubsloue.data.remote.StationDto
import fr.perso.debitsdoubsloue.data.remote.TrDto
import fr.perso.debitsdoubsloue.stats.DailyValue
import fr.perso.debitsdoubsloue.stats.DischargeStats
import fr.perso.debitsdoubsloue.stats.HeightStats
import fr.perso.debitsdoubsloue.stats.HydroStats
import fr.perso.debitsdoubsloue.stats.RefValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

/** Point de série : t en secondes epoch UTC (temps réel) ou jour epoch (élaboré), v en m³/s ou m. */
data class Point(val t: Long, val v: Double)

data class ElabPoint(val day: LocalDate, val v: Double, val statut: Int?, val qualification: Int?)

sealed interface StationStats {
    val computedAt: Long
    data class Discharge(val stats: DischargeStats, override val computedAt: Long) : StationStats
    data class Height(val stats: HeightStats, override val computedAt: Long) : StationStats
}

class HydroRepository(
    private val dao: HydroDao,
    private val api: HubEauApi = Network.hubEau,
) {
    private val locks = ConcurrentHashMap<String, Mutex>()
    private fun lock(key: String) = locks.getOrPut(key) { Mutex() }
    private val stationInfoCache = ConcurrentHashMap<String, StationDto>()

    // ------------------------------------------------------------------ temps réel

    /** Récupère les mesures temps réel manquantes depuis [fromEpoch] (borné aux 30 jours de Hub'Eau). */
    suspend fun refreshRealtime(code: String, grandeur: String, fromEpoch: Long) = withContext(Dispatchers.IO) {
        val key = "tr:$code:$grandeur"
        lock(key).withLock {
            val now = Instant.now().epochSecond
            val from = maxOf(fromEpoch, now - 30 * 86400L + 3600)
            val sync = dao.sync(key)
            val latest = dao.latestObs(code, grandeur)?.t
            val covered = sync?.coveredFrom
            val fetchFrom = if (covered == null || latest == null || covered > from + 900) from
            else maxOf(from, latest - 3 * 3600)
            val points = fetchTr(code, grandeur, fetchFrom)
            if (points.isNotEmpty()) dao.insertObs(points)
            dao.putSync(SyncEntity(key, System.currentTimeMillis(), minOf(covered ?: fetchFrom, fetchFrom)))
        }
    }

    /**
     * Mesures temps réel manquantes de plusieurs stations, par requêtes groupées (paquets de 5 stations lancés
     * en parallèle : le serveur répond plus vite à plusieurs petites requêtes qu'à une grosse).
     * Premier chargement en deux temps : les 6 dernières heures d'abord (valeur actuelle et tendance, ~1-2 s),
     * [onRecent] est alors appelé pour afficher, puis le reste de la fenêtre (courbes 48 h).
     */
    suspend fun refreshRealtimeMany(
        codes: Collection<String>, grandeur: String, fromEpoch: Long, onRecent: (suspend () -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        if (codes.isEmpty()) return@withContext
        val now = Instant.now().epochSecond
        val from = maxOf(fromEpoch, now - 30 * 86400L + 3600)
        val recent = maxOf(from, now - 6 * 3600)
        // début utile par station : depuis la dernière mesure connue (moins 3 h), sinon toute la fenêtre
        val starts = codes.distinct().associateWith { code ->
            val covered = dao.sync("tr:$code:$grandeur")?.coveredFrom
            val latest = dao.latestObs(code, grandeur)?.t
            if (covered == null || latest == null || covered > from + 900) from else maxOf(from, latest - 3 * 3600)
        }
        // 1. le récent (ou tout, si la station est déjà à jour depuis moins de 6 h)
        fetchGrouped(starts.mapValues { maxOf(it.value, recent) }, grandeur, null)
        val deep = starts.filter { it.value < recent }
        starts.forEach { (code, start) -> markCovered(code, grandeur, maxOf(start, recent)) }
        if (deep.isEmpty()) return@withContext
        onRecent?.invoke()
        // 2. complément de l'historique (premier lancement ou longue absence)
        fetchGrouped(deep, grandeur, recent)
        deep.forEach { (code, start) -> markCovered(code, grandeur, start) }
    }

    private suspend fun markCovered(code: String, grandeur: String, start: Long) {
        val key = "tr:$code:$grandeur"
        val covered = dao.sync(key)?.coveredFrom
        dao.putSync(SyncEntity(key, System.currentTimeMillis(), minOf(covered ?: start, start)))
    }

    /** Requêtes groupées (paquets de 5 stations en parallèle) depuis le début propre à chaque station, jusqu'à [toEpoch]. */
    private suspend fun fetchGrouped(starts: Map<String, Long>, grandeur: String, toEpoch: Long?) = coroutineScope {
        val toIso = toEpoch?.let { Instant.ofEpochSecond(it).truncatedTo(ChronoUnit.SECONDS).toString() }
        starts.entries.sortedBy { it.value }.chunked(5).map { chunk ->
            async {
                val fromIso = Instant.ofEpochSecond(chunk.minOf { it.value }).truncatedTo(ChronoUnit.SECONDS).toString()
                val out = ArrayList<ObsEntity>()
                var page = api.observationsTrMany(chunk.joinToString(",") { it.key }, grandeur, fromIso, toIso)
                var guard = 0
                while (true) {
                    for (d in page.data) {
                        val code = d.codeStation ?: continue
                        val v = d.value ?: continue
                        val t = runCatching { Instant.parse(d.date).epochSecond }.getOrNull() ?: continue
                        out += ObsEntity(code, grandeur, t, v / 1000.0)
                    }
                    val next = page.next ?: break
                    if (page.data.isEmpty() || ++guard > 30) break
                    page = api.observationsTrNext(next)
                }
                if (out.isNotEmpty()) out.chunked(5000).forEach { dao.insertObs(it) }
            }
        }.awaitAll()
    }

    /** Rafraîchit plusieurs stations : 2 requêtes groupées (Q et H) au lieu de 2 par station. */
    suspend fun refreshStations(list: List<StationDef>, hours: Long = 48, onRecent: (suspend () -> Unit)? = null) = coroutineScope {
        val from = Instant.now().epochSecond - hours * 3600
        val q = async { refreshRealtimeMany(list.filter { it.hasDischarge }.map { it.codeStation }, "Q", from, onRecent) }
        val h = async { refreshRealtimeMany(list.map { it.codeStation }, "H", from, onRecent) }
        q.await(); h.await()
    }

    /** Rafraîchit H (et Q si la station en mesure) sur [hours] heures. */
    suspend fun refreshStation(st: StationDef, hours: Long = 48) {
        val from = Instant.now().epochSecond - hours * 3600
        if (st.hasDischarge) refreshRealtime(st.codeStation, "Q", from)
        refreshRealtime(st.codeStation, "H", from)
    }

    private suspend fun fetchTr(code: String, g: String, fromEpoch: Long): List<ObsEntity> {
        val out = ArrayList<ObsEntity>()
        val fromIso = Instant.ofEpochSecond(fromEpoch).truncatedTo(ChronoUnit.SECONDS).toString()
        var page = api.observationsTr(code, g, fromIso)
        var guard = 0
        while (true) {
            page.data.toEntities(code, g, out)
            val next = page.next ?: break
            if (page.data.isEmpty() || ++guard > 30) break
            page = api.observationsTrNext(next)
        }
        return out
    }

    private fun List<TrDto>.toEntities(code: String, g: String, out: MutableList<ObsEntity>) {
        for (d in this) {
            val v = d.value ?: continue
            val t = runCatching { Instant.parse(d.date).epochSecond }.getOrNull() ?: continue
            out += ObsEntity(code, g, t, v / 1000.0) // l/s → m³/s ; mm → m
        }
    }

    suspend fun series(code: String, grandeur: String, fromEpoch: Long, toEpoch: Long = Long.MAX_VALUE): List<Point> =
        withContext(Dispatchers.IO) { dao.obs(code, grandeur, fromEpoch, toEpoch).map { Point(it.t, it.v) } }

    suspend fun allSeries(code: String, grandeur: String): List<Point> =
        withContext(Dispatchers.IO) { dao.allObs(code, grandeur).map { Point(it.t, it.v) } }

    suspend fun oldestArchived(code: String, grandeur: String): Long? = withContext(Dispatchers.IO) {
        dao.oldestObsTime(code, grandeur)
    }

    // ------------------------------------------------------------------ données élaborées

    /**
     * S'assure que la chronique élaborée [grandeur] est en cache. Premier appel : toute la chronique
     * (pagination complète). Ensuite : mise à jour des 90 derniers jours au plus une fois par [maxAgeMillis].
     */
    suspend fun ensureElab(st: StationDef, grandeur: String, maxAgeMillis: Long = 12 * 3600_000L) =
        withContext(Dispatchers.IO) {
            val code = st.codeStation
            val key = "elab:$code:$grandeur"
            lock(key).withLock {
                val sync = dao.sync(key)
                if (sync != null && System.currentTimeMillis() - sync.lastFetch < maxAgeMillis) return@withLock
                val latestDay = dao.latestElabDay(code, grandeur)
                val from = latestDay?.let { LocalDate.ofEpochDay(it - 90).toString() }
                var list = fetchElab(code, grandeur, from)
                if (list.isEmpty() && latestDay == null && st.codeSite != code) {
                    list = fetchElab(st.codeSite, grandeur, from)
                }
                val entities = list.mapNotNull { d ->
                    val v = d.value ?: return@mapNotNull null
                    val day = runCatching { LocalDate.parse(d.date.take(10)).toEpochDay() }.getOrNull()
                        ?: return@mapNotNull null
                    ElabEntity(code, grandeur, day, v / 1000.0, d.statut, d.qualification)
                }.associateBy { it.day }.values.toList()
                entities.chunked(5000).forEach { dao.insertElab(it) }
                dao.putSync(SyncEntity(key, System.currentTimeMillis(), null))
            }
        }

    private suspend fun fetchElab(code: String, g: String, from: String?): List<ElabDto> {
        val out = ArrayList<ElabDto>()
        var page = api.obsElab(code, g, from = from)
        var guard = 0
        while (true) {
            out += page.data
            val next = page.next ?: break
            if (page.data.isEmpty() || ++guard > 100) break
            page = api.obsElabNext(next)
        }
        return out
    }

    suspend fun elab(code: String, grandeur: String, from: LocalDate? = null, to: LocalDate? = null): List<ElabPoint> =
        withContext(Dispatchers.IO) {
            dao.elab(code, grandeur, from?.toEpochDay() ?: Long.MIN_VALUE, to?.toEpochDay() ?: Long.MAX_VALUE)
                .map { ElabPoint(LocalDate.ofEpochDay(it.day), it.v, it.statut, it.qualification) }
        }

    suspend fun elabBounds(code: String, grandeur: String): Pair<LocalDate, LocalDate>? = withContext(Dispatchers.IO) {
        val a = dao.oldestElabDay(code, grandeur) ?: return@withContext null
        val b = dao.latestElabDay(code, grandeur) ?: return@withContext null
        LocalDate.ofEpochDay(a) to LocalDate.ofEpochDay(b)
    }

    // ------------------------------------------------------------------ statistiques

    suspend fun cachedStats(code: String): StationStats? = withContext(Dispatchers.IO) {
        val e = dao.stats(code) ?: return@withContext null
        decode(e)
    }

    private fun decode(e: StatsEntity): StationStats? = runCatching {
        when (e.kind) {
            "Q" -> StationStats.Discharge(Network.json.decodeFromString<DischargeStats>(e.json), e.computedAt)
            else -> StationStats.Height(Network.json.decodeFromString<HeightStats>(e.json), e.computedAt)
        }
    }.getOrNull()

    /** Statistiques en cache si elles ont moins de 30 jours, sinon (ou si [force]) recalculées. */
    suspend fun stats(st: StationDef, force: Boolean = false): StationStats {
        val cached = cachedStats(st.codeStation)
        if (!force && cached != null && System.currentTimeMillis() - cached.computedAt < STATS_MAX_AGE) return cached
        return computeStats(st, refreshData = force || cached != null)
    }

    private suspend fun computeStats(st: StationDef, refreshData: Boolean): StationStats {
        val maxAge = if (refreshData) 0L else 12 * 3600_000L
        val now = System.currentTimeMillis()
        return if (st.hasDischarge) {
            ensureElab(st, "QmnJ", maxAge)
            runCatching { ensureElab(st, "QIXnJ", maxAge) }
            val daily = dailyValues(st.codeStation, "QmnJ")
            val inst = dailyValues(st.codeStation, "QIXnJ")
            val s = withContext(Dispatchers.Default) { HydroStats.discharge(daily, inst) }
            withContext(Dispatchers.IO) {
                dao.putStats(StatsEntity(st.codeStation, "Q", Network.json.encodeToString(DischargeStats.serializer(), s), now))
            }
            StationStats.Discharge(s, now)
        } else {
            ensureElab(st, "HIXnJ", maxAge)
            val daily = dailyValues(st.codeStation, "HIXnJ")
            val s = withContext(Dispatchers.Default) { HydroStats.height(daily) }
            withContext(Dispatchers.IO) {
                dao.putStats(StatsEntity(st.codeStation, "H", Network.json.encodeToString(HeightStats.serializer(), s), now))
            }
            StationStats.Height(s, now)
        }
    }

    suspend fun dailyValues(code: String, grandeur: String): List<DailyValue> =
        elab(code, grandeur).map { DailyValue(it.day, it.v) }

    fun observeStatStamps() = dao.observeStatStamps()

    // ------------------------------------------------------------------ valeurs officielles

    suspend fun official(code: String): OfficialEntity? = withContext(Dispatchers.IO) { dao.official(code) }
    fun observeOfficial(code: String) = dao.observeOfficial(code)
    suspend fun saveOfficial(o: OfficialEntity) = withContext(Dispatchers.IO) { dao.putOfficial(o) }

    // ------------------------------------------------------------------ stations suivies

    private val seedLock = Mutex()

    /** Au premier lancement, enregistre les 10 stations par défaut (une seule fois, même si on les supprime ensuite). */
    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        seedLock.withLock {
            if (dao.sync("seeded") != null) return@withLock
            if (dao.stationCount() == 0) {
                dao.putStations(DefaultStations.stations.mapIndexed { i, s -> s.toEntity(i) })
            }
            dao.putSync(SyncEntity("seeded", System.currentTimeMillis(), null))
        }
    }

    fun observeStations(): Flow<List<StationDef>> =
        dao.observeStations().onStart { ensureSeeded() }.map { l -> l.map { it.toDef() } }

    suspend fun stations(): List<StationDef> {
        ensureSeeded()
        return withContext(Dispatchers.IO) { dao.stations().map { it.toDef() } }
    }

    suspend fun station(code: String): StationDef? {
        ensureSeeded()
        return withContext(Dispatchers.IO) { dao.station(code)?.toDef() }
            ?: DefaultStations.stations.firstOrNull { it.codeStation == code }
    }

    /** Ajoute la station à la fin de son groupe (ou à la fin de la liste). */
    suspend fun addStation(def: StationDef) = withContext(Dispatchers.IO) {
        ensureSeeded()
        val list = dao.stations().map { it.toDef() }.filter { it.codeStation != def.codeStation }.toMutableList()
        val lastOfGroup = list.indexOfLast { it.group.equals(def.group, ignoreCase = true) }
        list.add(if (lastOfGroup >= 0) lastOfGroup + 1 else list.size, def)
        dao.putStations(list.mapIndexed { i, s -> s.toEntity(i) })
    }

    suspend fun updateStation(def: StationDef) = withContext(Dispatchers.IO) {
        val e = dao.station(def.codeStation) ?: return@withContext
        dao.putStations(listOf(def.toEntity(e.position)))
    }

    /** Enregistre un nouvel ordre (liste complète). */
    suspend fun reorder(ordered: List<StationDef>) = withContext(Dispatchers.IO) {
        dao.putStations(ordered.mapIndexed { i, s -> s.toEntity(i) })
    }

    /** Retire la station et libère toutes ses données locales (archive, chroniques, statistiques). */
    suspend fun removeStation(code: String) = withContext(Dispatchers.IO) {
        dao.deleteStation(code)
        dao.deleteObs(code)
        dao.deleteElab(code)
        dao.deleteStats(code)
        dao.deleteOfficial(code)
        dao.deleteSync("%:$code:%")
    }

    /** Vide les chroniques élaborées et statistiques en cache (l'archive temps réel est conservée). */
    suspend fun clearElabCache() = withContext(Dispatchers.IO) {
        dao.deleteAllElab()
        dao.deleteAllStats()
        dao.deleteSync("elab:%")
    }

    /** Recherche dans le référentiel Hub'Eau : par numéro de département (ex. 25) ou par nom/commune. */
    suspend fun searchStations(query: String): List<StationDto> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        val page = if (q.matches(Regex("\\d{2,3}|2[AB]", RegexOption.IGNORE_CASE))) {
            api.stations(departement = q.uppercase(), size = 300)
        } else {
            api.stations(libelle = q, size = 100)
        }
        page.data.sortedWith(compareByDescending<StationDto> { it.enService == true }.thenBy { it.libelle ?: "" })
    }

    /** Débit mesuré ? (temps réel Q ou débits journaliers historiques). */
    suspend fun probeDischarge(code: String): Boolean = withContext(Dispatchers.IO) {
        val tr = runCatching { (api.probeTr(code, "Q").count ?: 0) > 0 }.getOrDefault(false)
        tr || runCatching { (api.probeElab(code, "QmnJ").count ?: 0) > 0 }.getOrDefault(false)
    }

    // ------------------------------------------------------------------ référentiel

    suspend fun stationInfo(code: String): StationDto? = withContext(Dispatchers.IO) {
        stationInfoCache[code] ?: api.stations(code).data.firstOrNull()?.also { stationInfoCache[code] = it }
    }

    private fun StationEntity.toDef() = StationDef(codeStation, codeSite, label, shortName, riverGroup, hasDischarge)
    private fun StationDef.toEntity(pos: Int) = StationEntity(codeStation, codeSite, label, shortName, group, hasDischarge, pos)

    companion object {
        const val STATS_MAX_AGE = 30L * 24 * 3600_000L

        /** Valeurs de référence : officielles en priorité, sinon calculées. */
        fun refValues(s: DischargeStats?, o: OfficialEntity?): RefValues {
            val flood = s?.floodInstant?.takeIf { it.quantiles.isNotEmpty() } ?: s?.floodDaily
            fun q(t: Int) = flood?.quantiles?.firstOrNull { it.period == t }?.value
            return RefValues(
                module = o?.module ?: s?.module,
                qmna5 = o?.qmna5 ?: s?.lowFlow?.qmna5,
                q2 = o?.q2 ?: q(2),
                q5 = o?.q5 ?: q(5),
                q10 = o?.q10 ?: q(10),
                q75 = s?.duration?.table?.firstOrNull { it.first == 75 }?.second,
                q10pct = s?.duration?.table?.firstOrNull { it.first == 10 }?.second,
            )
        }

        fun statutLabel(code: Int?): String = when (code) {
            4 -> "Brute"
            8 -> "Corrigée"
            12 -> "Pré-validée"
            16 -> "Validée"
            null -> "—"
            else -> "code $code"
        }

        fun qualificationLabel(code: Int?): String = when (code) {
            0, 16 -> "Non qualifiée"
            8 -> "Incorrecte"
            12 -> "Douteuse"
            20 -> "Bonne"
            null -> "—"
            else -> "code $code"
        }
    }
}
