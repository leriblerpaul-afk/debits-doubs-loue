package fr.perso.digues

import android.app.Application
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import fr.perso.digues.digues.DiguesRepository
import fr.perso.digues.work.DiguesBackupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.TimeUnit

class DiguesApp : Application() {
    val digues by lazy { DiguesRepository(this) }
    val updates by lazy { fr.perso.digues.data.UpdateChecker(this) }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Sauvegarde locale quotidienne de la base (7 jours conservés). Ne jamais bloquer le démarrage.
        runCatching {
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "digues-backup", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DiguesBackupWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}

val Context.app: DiguesApp get() = applicationContext as DiguesApp
