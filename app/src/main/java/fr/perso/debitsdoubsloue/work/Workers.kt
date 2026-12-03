package fr.perso.debitsdoubsloue.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Settings
import java.util.concurrent.TimeUnit

/** Archive locale : récupère régulièrement les nouvelles mesures H et Q (quelques Ko par station). */
class ArchiveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.app.repository
        val stations = repo.stations()
        var failures = 0
        for (st in stations) {
            runCatching { repo.refreshStation(st, hours = 48) }.onFailure { failures++ }
        }
        // Nappes : niveaux journaliers manquants et temps réel (quelques Ko)
        val pz = applicationContext.app.piezoRepository
        val wifi = fr.perso.debitsdoubsloue.util.Net.isUnmetered(applicationContext)
        val allowFull = wifi || !applicationContext.app.prefs.current().wifiOnly
        for (p in pz.piezos()) runCatching { pz.refresh(p, allowFull) }
        return if (stations.isNotEmpty() && failures == stations.size && runAttemptCount < 3) Result.retry() else Result.success()
    }
}

/** Sauvegarde locale quotidienne de la base Digues (7 jours conservés). */
class DiguesBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { applicationContext.app.digues.backup(keep = 7) }
        return Result.success()
    }
}

/** Statistiques : calcul initial puis recalcul mensuel (téléchargement incrémental des chroniques). */
class StatsWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.app.repository
        val force = inputData.getBoolean(KEY_FORCE, false)
        var failures = 0
        for (st in repo.stations()) {
            runCatching { repo.stats(st, force = force) }.onFailure { failures++ }
        }
        return if (failures > 0 && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object { const val KEY_FORCE = "force" }
}

/** Préchargement des prévisions de pluie (si l'onglet Pluie a servi dans les 48 h). */
class RainPrefetchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val s = app.prefs.current()
        runCatching { app.meteo.purge(s.rainCacheDays) }
        if (!app.secrets.hasKey.value) return Result.success()
        if (System.currentTimeMillis() - app.prefs.rainOpenedAt() > 48 * 3600_000L) return Result.success()
        return runCatching {
            val frames = app.meteo.futureFrames("AUTO")
            // AROME-PI complet + 24 premières heures d'AROME : l'essentiel de la frise (cache disque)
            frames.filter { it.end.epochSecond - System.currentTimeMillis() / 1000 <= 24 * 3600 }.forEach { f ->
                app.meteo.modelGrid(f.model!!, f.run!!, f.window!!, f.end)
            }
            app.meteo.radar()
            Result.success()
        }.getOrElse { if (runAttemptCount < 2) Result.retry() else Result.success() }
    }
}

object Workers {
    private fun bulkConstraints(s: Settings) = Constraints.Builder()
        .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    /** (Re)programme les tâches de fond selon les réglages. */
    fun schedule(context: Context, s: Settings) {
        val wm = WorkManager.getInstance(context)
        if (s.archiveHours <= 0) {
            wm.cancelUniqueWork("archive")
        } else {
            wm.enqueueUniquePeriodicWork(
                "archive",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<ArchiveWorker>(s.archiveHours.toLong(), TimeUnit.HOURS)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .setRequiresBatteryNotLow(true)
                            .build(),
                    )
                    .setInitialDelay(15, TimeUnit.MINUTES)
                    .build(),
            )
        }
        wm.enqueueUniquePeriodicWork(
            "digues-backup",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DiguesBackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
                .setInitialDelay(2, TimeUnit.HOURS)
                .build(),
        )
        wm.enqueueUniquePeriodicWork(
            "rain-prefetch",
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<RainPrefetchWorker>(1, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (s.rainPrefetchWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build(),
        )
        AlertWorker.schedule(context, s.alertsEnabled)
        wm.enqueueUniquePeriodicWork(
            "stats-monthly",
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<StatsWorker>(30, TimeUnit.DAYS)
                .setConstraints(bulkConstraints(s))
                .build(),
        )
    }

    /** Calcul (ou recalcul forcé) des statistiques de toutes les stations, dès que le réseau le permet. */
    fun computeStatsNow(context: Context, s: Settings, force: Boolean) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "stats-now",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<StatsWorker>()
                .setConstraints(bulkConstraints(s))
                .setInputData(workDataOf(StatsWorker.KEY_FORCE to force))
                .build(),
        )
    }
}
