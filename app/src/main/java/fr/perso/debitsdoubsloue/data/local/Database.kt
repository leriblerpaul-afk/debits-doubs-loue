package fr.perso.debitsdoubsloue.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** Mesure temps réel (aussi l'archive locale au-delà des 30 jours de Hub'Eau). t en secondes epoch UTC. */
@Entity(tableName = "obs", primaryKeys = ["station", "grandeur", "t"])
data class ObsEntity(val station: String, val grandeur: String, val t: Long, val v: Double)

/** Donnée élaborée journalière ou mensuelle. day = jour epoch (LocalDate.toEpochDay). */
@Entity(tableName = "elab", primaryKeys = ["station", "grandeur", "day"])
data class ElabEntity(
    val station: String,
    val grandeur: String,
    val day: Long,
    val v: Double,
    val statut: Int?,
    val qualification: Int?,
)

@Entity(tableName = "sync")
data class SyncEntity(@PrimaryKey val key: String, val lastFetch: Long, val coveredFrom: Long?)

@Entity(tableName = "stats")
data class StatsEntity(@PrimaryKey val station: String, val kind: String, val json: String, val computedAt: Long)

@Entity(tableName = "official")
data class OfficialEntity(
    @PrimaryKey val station: String,
    val module: Double? = null,
    val qmna5: Double? = null,
    val q2: Double? = null,
    val q5: Double? = null,
    val q10: Double? = null,
    val q20: Double? = null,
    val q50: Double? = null,
)

data class StatStamp(val station: String, val computedAt: Long)

/** Station suivie par l'utilisateur, dans l'ordre d'affichage [position]. */
@Entity(tableName = "stations")
data class StationEntity(
    @PrimaryKey val codeStation: String,
    val codeSite: String,
    val label: String,
    val shortName: String,
    val riverGroup: String,
    val hasDischarge: Boolean,
    val position: Int,
)

/** Piézomètre suivi. */
@Entity(tableName = "piezos")
data class PiezoEntity(
    @PrimaryKey val bssId: String,
    val codeBss: String,
    val commune: String,
    val departement: String?,
    val nappe: String?,
    val shortName: String,
    val groupName: String,
    val position: Int,
    val altitude: Double?,
    val latitude: Double?,
    val longitude: Double?,
)

/** Niveau journalier (m NGF) et profondeur sous le sol (m). */
@Entity(tableName = "piezo_day", primaryKeys = ["bssId", "day"])
data class PiezoDayEntity(val bssId: String, val day: Long, val level: Double, val depth: Double?)

/** Mesure temps réel (horaire), t en secondes epoch UTC – archivée localement. */
@Entity(tableName = "piezo_tr", primaryKeys = ["bssId", "t"])
data class PiezoTrEntity(val bssId: String, val t: Long, val level: Double, val depth: Double?)

/** Seuils sécheresse (arrêté cadre départemental), en m NGF, saisis par l'utilisateur. */
@Entity(tableName = "piezo_seuils")
data class PiezoSeuilsEntity(
    @PrimaryKey val bssId: String,
    val vigilance: Double? = null,
    val alerte: Double? = null,
    val alerteRenforcee: Double? = null,
    val crise: Double? = null,
)

/** Station VigiCrues suivie (onglet Crues). [floodsJson] : crues historiques (JSON). */
@Entity(tableName = "vc_stations")
data class VcStationEntity(
    @PrimaryKey val code: String,
    val name: String,
    val river: String,
    val tronconCode: String,
    val tronconName: String,
    val prevision: Boolean,
    val position: Int,
    val floodsJson: String? = null,
)

/** Seuil d'alerte défini par l'utilisateur sur une station (grandeur « H » en m ou « Q » en m³/s). */
@Entity(tableName = "alert_rules")
data class AlertRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val station: String,
    val stationName: String,
    val grandeur: String,
    val value: Double,
    val label: String,
    val enabled: Boolean = true,
    /** Dernier état connu : niveau observé au-dessus du seuil. */
    val above: Boolean = false,
    /** Dernière heure (epoch s) de dépassement prévu déjà notifiée. */
    val forecastNotified: Long? = null,
)

/** Dernier niveau de vigilance connu par tronçon (pour ne notifier que les changements). */
@Entity(tableName = "vigi_state")
data class VigiStateEntity(@PrimaryKey val troncon: String, val level: Int)

@Dao
interface VigicruesDao {
    @Query("SELECT * FROM vc_stations ORDER BY position") fun observeStations(): Flow<List<VcStationEntity>>
    @Query("SELECT * FROM vc_stations ORDER BY position") suspend fun stations(): List<VcStationEntity>
    @Query("SELECT * FROM vc_stations WHERE code = :code") suspend fun station(code: String): VcStationEntity?
    @Query("SELECT COUNT(*) FROM vc_stations") suspend fun count(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putStations(l: List<VcStationEntity>)
    @Query("DELETE FROM vc_stations WHERE code = :code") suspend fun deleteStation(code: String)

    @Query("SELECT * FROM alert_rules ORDER BY stationName, value") fun observeRules(): Flow<List<AlertRuleEntity>>
    @Query("SELECT * FROM alert_rules ORDER BY stationName, value") suspend fun rules(): List<AlertRuleEntity>
    @Query("SELECT * FROM alert_rules WHERE station = :code ORDER BY value") fun observeRulesFor(code: String): Flow<List<AlertRuleEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRule(r: AlertRuleEntity): Long
    @Query("DELETE FROM alert_rules WHERE id = :id") suspend fun deleteRule(id: Long)

    @Query("SELECT * FROM vigi_state") suspend fun vigiStates(): List<VigiStateEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putVigiStates(l: List<VigiStateEntity>)
}

@Dao
interface PiezoDao {
    @Query("SELECT * FROM piezos ORDER BY position")
    fun observePiezos(): Flow<List<PiezoEntity>>

    @Query("SELECT * FROM piezos ORDER BY position")
    suspend fun piezos(): List<PiezoEntity>

    @Query("SELECT * FROM piezos WHERE bssId = :id")
    suspend fun piezo(id: String): PiezoEntity?

    @Query("SELECT COUNT(*) FROM piezos")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPiezos(list: List<PiezoEntity>)

    @Query("DELETE FROM piezos WHERE bssId = :id")
    suspend fun deletePiezo(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDays(list: List<PiezoDayEntity>)

    @Query("SELECT * FROM piezo_day WHERE bssId = :id AND day BETWEEN :from AND :to ORDER BY day")
    suspend fun days(id: String, from: Long, to: Long): List<PiezoDayEntity>

    @Query("SELECT * FROM piezo_day WHERE bssId = :id ORDER BY day DESC LIMIT 1")
    suspend fun lastDay(id: String): PiezoDayEntity?

    @Query("SELECT MIN(day) FROM piezo_day WHERE bssId = :id")
    suspend fun firstDay(id: String): Long?

    @Query("DELETE FROM piezo_day WHERE bssId = :id")
    suspend fun deleteDays(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putTr(list: List<PiezoTrEntity>)

    @Query("SELECT * FROM piezo_tr WHERE bssId = :id AND t >= :from ORDER BY t")
    suspend fun tr(id: String, from: Long): List<PiezoTrEntity>

    @Query("SELECT * FROM piezo_tr WHERE bssId = :id ORDER BY t DESC LIMIT 1")
    suspend fun lastTr(id: String): PiezoTrEntity?

    @Query("DELETE FROM piezo_tr WHERE bssId = :id")
    suspend fun deleteTr(id: String)

    @Query("SELECT * FROM piezo_seuils WHERE bssId = :id")
    fun observeSeuils(id: String): Flow<PiezoSeuilsEntity?>

    @Query("SELECT * FROM piezo_seuils WHERE bssId = :id")
    suspend fun seuils(id: String): PiezoSeuilsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSeuils(s: PiezoSeuilsEntity)

    @Query("DELETE FROM piezo_seuils WHERE bssId = :id")
    suspend fun deleteSeuils(id: String)
}

@Dao
interface HydroDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertObs(list: List<ObsEntity>)

    @Query("SELECT * FROM obs WHERE station = :s AND grandeur = :g AND t BETWEEN :from AND :to ORDER BY t")
    suspend fun obs(s: String, g: String, from: Long, to: Long): List<ObsEntity>

    @Query("SELECT * FROM obs WHERE station = :s AND grandeur = :g ORDER BY t DESC LIMIT 1")
    suspend fun latestObs(s: String, g: String): ObsEntity?

    @Query("SELECT MIN(t) FROM obs WHERE station = :s AND grandeur = :g")
    suspend fun oldestObsTime(s: String, g: String): Long?

    @Query("SELECT * FROM obs WHERE station = :s AND grandeur = :g ORDER BY t")
    suspend fun allObs(s: String, g: String): List<ObsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertElab(list: List<ElabEntity>)

    @Query("SELECT * FROM elab WHERE station = :s AND grandeur = :g AND day BETWEEN :from AND :to ORDER BY day")
    suspend fun elab(s: String, g: String, from: Long, to: Long): List<ElabEntity>

    @Query("SELECT MAX(day) FROM elab WHERE station = :s AND grandeur = :g")
    suspend fun latestElabDay(s: String, g: String): Long?

    @Query("SELECT MIN(day) FROM elab WHERE station = :s AND grandeur = :g")
    suspend fun oldestElabDay(s: String, g: String): Long?

    @Query("SELECT * FROM sync WHERE `key` = :key")
    suspend fun sync(key: String): SyncEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSync(s: SyncEntity)

    @Query("SELECT * FROM stats WHERE station = :s")
    suspend fun stats(s: String): StatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putStats(s: StatsEntity)

    @Query("SELECT station, computedAt FROM stats")
    fun observeStatStamps(): Flow<List<StatStamp>>

    @Query("SELECT * FROM official WHERE station = :s")
    suspend fun official(s: String): OfficialEntity?

    @Query("SELECT * FROM official WHERE station = :s")
    fun observeOfficial(s: String): Flow<OfficialEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putOfficial(o: OfficialEntity)

    // ---- stations suivies
    @Query("SELECT * FROM stations ORDER BY position")
    fun observeStations(): Flow<List<StationEntity>>

    @Query("SELECT * FROM stations ORDER BY position")
    suspend fun stations(): List<StationEntity>

    @Query("SELECT * FROM stations WHERE codeStation = :code")
    suspend fun station(code: String): StationEntity?

    @Query("SELECT COUNT(*) FROM stations")
    suspend fun stationCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putStations(list: List<StationEntity>)

    @Query("DELETE FROM stations WHERE codeStation = :code")
    suspend fun deleteStation(code: String)

    @Query("DELETE FROM obs WHERE station = :code")
    suspend fun deleteObs(code: String)

    @Query("DELETE FROM elab WHERE station = :code")
    suspend fun deleteElab(code: String)

    @Query("DELETE FROM elab")
    suspend fun deleteAllElab()

    @Query("DELETE FROM stats WHERE station = :code")
    suspend fun deleteStats(code: String)

    @Query("DELETE FROM stats")
    suspend fun deleteAllStats()

    @Query("DELETE FROM sync WHERE `key` LIKE :pattern")
    suspend fun deleteSync(pattern: String)

    @Query("DELETE FROM official WHERE station = :code")
    suspend fun deleteOfficial(code: String)
}

@Database(
    entities = [
        ObsEntity::class, ElabEntity::class, SyncEntity::class, StatsEntity::class, OfficialEntity::class,
        StationEntity::class,
        PiezoEntity::class, PiezoDayEntity::class, PiezoTrEntity::class, PiezoSeuilsEntity::class,
        VcStationEntity::class, AlertRuleEntity::class, VigiStateEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): HydroDao
    abstract fun piezoDao(): PiezoDao
    abstract fun vigicruesDao(): VigicruesDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "debits.db").build()
    }
}
