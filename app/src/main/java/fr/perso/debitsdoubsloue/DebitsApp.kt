package fr.perso.debitsdoubsloue

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import fr.perso.debitsdoubsloue.data.HydroRepository
import fr.perso.debitsdoubsloue.data.PiezoRepository
import fr.perso.debitsdoubsloue.data.Prefs
import fr.perso.debitsdoubsloue.data.UpdateChecker
import fr.perso.debitsdoubsloue.data.local.AppDatabase
import fr.perso.debitsdoubsloue.work.Workers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val Context.dataStore by preferencesDataStore(name = "prefs")

class DebitsApp : Application() {
    val database by lazy { AppDatabase.build(this) }
    val repository by lazy { HydroRepository(database.dao()) }
    val piezoRepository by lazy { PiezoRepository(database.piezoDao(), database.dao()) }
    val prefs by lazy { Prefs(dataStore) }
    val updates by lazy { UpdateChecker(prefs) }
    val secrets by lazy { fr.perso.debitsdoubsloue.meteo.SecretStore(this) }
    val meteoFrance by lazy { fr.perso.debitsdoubsloue.meteo.MeteoFranceClient(secrets) }
    val meteo by lazy { fr.perso.debitsdoubsloue.meteo.MeteoRepository(this, meteoFrance) }
    val vigicrues by lazy { fr.perso.debitsdoubsloue.vigicrues.VigicruesRepository(database.vigicruesDao(), database.dao(), repository) }
    val qualite by lazy { fr.perso.debitsdoubsloue.qualite.QualiteRepository(this) }
    val live by lazy { fr.perso.debitsdoubsloue.data.LiveRefresh(this) }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        fr.perso.debitsdoubsloue.work.Notifier.createChannels(this)
        appScope.launch {
            // Ne jamais empêcher l'appli de démarrer si la planification échoue.
            runCatching { Workers.schedule(this@DebitsApp, prefs.current()) }
        }
    }
}

val Context.app: DebitsApp get() = applicationContext as DebitsApp
