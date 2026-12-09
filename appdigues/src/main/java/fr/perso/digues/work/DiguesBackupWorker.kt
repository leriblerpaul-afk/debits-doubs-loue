package fr.perso.digues.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import fr.perso.digues.app

/** Sauvegarde locale quotidienne de la base Digues (7 jours conservés). */
class DiguesBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { applicationContext.app.digues.backup(keep = 7) }
        return Result.success()
    }
}
