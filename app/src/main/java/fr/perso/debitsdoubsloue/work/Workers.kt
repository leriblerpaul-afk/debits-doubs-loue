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
