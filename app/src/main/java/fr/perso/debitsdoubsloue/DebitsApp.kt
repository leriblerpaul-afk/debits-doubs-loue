package fr.perso.debitsdoubsloue

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import fr.perso.debitsdoubsloue.data.HydroRepository
import fr.perso.debitsdoubsloue.data.Prefs
import fr.perso.debitsdoubsloue.data.local.AppDatabase
import fr.perso.debitsdoubsloue.work.Workers

private val Context.dataStore by preferencesDataStore(name = "prefs")

class DebitsApp : Application() {
    val database by lazy { AppDatabase.build(this) }
    val repository by lazy { HydroRepository(database.dao()) }
    val prefs by lazy { Prefs(dataStore) }

    override fun onCreate() {
        super.onCreate()
        // Ne jamais empêcher l'appli de démarrer si la planification échoue.
        runCatching { Workers.schedule(this) }
    }
}

val Context.app: DebitsApp get() = applicationContext as DebitsApp
