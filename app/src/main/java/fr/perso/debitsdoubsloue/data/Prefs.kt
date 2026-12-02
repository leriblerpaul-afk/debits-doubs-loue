package fr.perso.debitsdoubsloue.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class Prefs(private val store: DataStore<Preferences>) {
    private val compactKey = booleanPreferencesKey("compact")

    val compact: Flow<Boolean> = store.data.map { it[compactKey] ?: false }

    suspend fun setCompact(value: Boolean) {
        store.edit { it[compactKey] = value }
    }
}
