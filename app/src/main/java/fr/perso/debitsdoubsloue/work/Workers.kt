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
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.model.DefaultStations
import java.util.concurrent.TimeUnit

/** Archive locale : récupère toutes les heures les nouvelles mesures H et Q des stations. */
class ArchiveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.app.repository
        var failures = 0
        for (st in DefaultStations.stations) {
            runCatching { repo.refreshStation(st, hours = 48) }.onFailure { failures++ }
        }
        return if (failures == DefaultStations.stations.size && runAttemptCount < 3) Result.retry() else Result.success()
    }
}

/** Statistiques : calcul initial puis recalcul mensuel à partir de toute la chronique. */
class StatsWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.app.repository
        val force = inputData.getBoolean(KEY_FORCE, false)
        var failures = 0
        for (st in DefaultStations.stations) {
            runCatching { repo.stats(st, force = force) }.onFailure { failures++ }
        }
        return if (failures > 0 && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object { const val KEY_FORCE = "force" }
}

object Workers {
    private val network = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            "archive",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ArchiveWorker>(1, TimeUnit.HOURS)
                .setConstraints(network)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .build(),
        )
        wm.enqueueUniquePeriodicWork(
            "stats-monthly",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StatsWorker>(30, TimeUnit.DAYS)
                .setConstraints(network)
                .build(),
        )
    }

    /** Calcul (ou recalcul forcé) immédiat des statistiques de toutes les stations. */
    fun computeStatsNow(context: Context, force: Boolean) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "stats-now",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<StatsWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(androidx.work.workDataOf(StatsWorker.KEY_FORCE to force))
                .build(),
        )
    }
}
