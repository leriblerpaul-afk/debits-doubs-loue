package fr.perso.debitsdoubsloue.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { SYSTEM("Système"), LIGHT("Clair"), DARK("Sombre") }

/** Dernière version publiée trouvée sur GitHub. */
data class UpdateInfo(val version: String, val apkUrl: String, val pageUrl: String)

data class Settings(
    val compact: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Chroniques complètes (historique, statistiques automatiques) uniquement en Wi-Fi. */
    val wifiOnly: Boolean = true,
    /** Archivage automatique : intervalle en heures, 0 = désactivé. */
    val archiveHours: Int = 1,
)

class Prefs(private val store: DataStore<Preferences>) {
    private val compactKey = booleanPreferencesKey("compact")
    private val themeKey = stringPreferencesKey("theme")
    private val wifiOnlyKey = booleanPreferencesKey("wifi_only")
    private val archiveKey = intPreferencesKey("archive_hours")
    private val lastUpdateCheckKey = longPreferencesKey("last_update_check")
    private val updVersionKey = stringPreferencesKey("upd_version")
    private val updApkKey = stringPreferencesKey("upd_apk")
    private val updPageKey = stringPreferencesKey("upd_page")

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            compact = p[compactKey] ?: false,
            theme = p[themeKey]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            wifiOnly = p[wifiOnlyKey] ?: true,
            archiveHours = p[archiveKey] ?: 1,
        )
    }
    val compact: Flow<Boolean> = settings.map { it.compact }

    suspend fun current(): Settings = settings.first()

    suspend fun setCompact(value: Boolean) { store.edit { it[compactKey] = value } }
    suspend fun setTheme(value: ThemeMode) { store.edit { it[themeKey] = value.name } }
    suspend fun setWifiOnly(value: Boolean) { store.edit { it[wifiOnlyKey] = value } }
    suspend fun setArchiveHours(value: Int) { store.edit { it[archiveKey] = value } }

    val update: Flow<UpdateInfo?> = store.data.map { p ->
        val v = p[updVersionKey] ?: return@map null
        UpdateInfo(v, p[updApkKey] ?: "", p[updPageKey] ?: "")
    }

    suspend fun lastUpdateCheck(): Long = store.data.first()[lastUpdateCheckKey] ?: 0L

    suspend fun saveUpdateCheck(info: UpdateInfo?) {
        store.edit {
            it[lastUpdateCheckKey] = System.currentTimeMillis()
            if (info == null) {
                it.remove(updVersionKey); it.remove(updApkKey); it.remove(updPageKey)
            } else {
                it[updVersionKey] = info.version; it[updApkKey] = info.apkUrl; it[updPageKey] = info.pageUrl
            }
        }
    }
}
