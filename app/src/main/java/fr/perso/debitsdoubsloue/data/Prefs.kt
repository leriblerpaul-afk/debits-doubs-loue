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
    /** Module Pluie. */
    val rainOpacity: Float = 0.75f,
    val rainSource: String = "AUTO",
    val rainPrefetchWifiOnly: Boolean = true,
    val rainCacheDays: Int = 3,
    val baseLayer: String = "GRIS",
    val layers: Set<String> = setOf("rivers", "basins", "stations", "towns"),
    /** Crues : alertes actives (seuils + vigilance), niveau de vigilance minimal notifié (2 jaune, 3 orange, 0 jamais). */
    val alertsEnabled: Boolean = true,
    val vigiNotifyLevel: Int = 2,
)

class Prefs(private val store: DataStore<Preferences>) {
    private val compactKey = booleanPreferencesKey("compact")
    private val themeKey = stringPreferencesKey("theme")
    private val wifiOnlyKey = booleanPreferencesKey("wifi_only")
    private val archiveKey = intPreferencesKey("archive_hours")
    private val rainOpacityKey = androidx.datastore.preferences.core.floatPreferencesKey("rain_opacity")
    private val rainSourceKey = stringPreferencesKey("rain_source")
    private val rainPrefetchKey = booleanPreferencesKey("rain_prefetch_wifi")
    private val rainCacheKey = intPreferencesKey("rain_cache_days")
    private val baseLayerKey = stringPreferencesKey("base_layer")
    private val layersKey = androidx.datastore.preferences.core.stringSetPreferencesKey("map_layers")
    private val alertsKey = booleanPreferencesKey("alerts_enabled")
    private val vigiLevelKey = intPreferencesKey("vigi_notify_level")
    private val rainOpenedKey = longPreferencesKey("rain_opened")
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
            rainOpacity = p[rainOpacityKey] ?: 0.75f,
            rainSource = p[rainSourceKey] ?: "AUTO",
            rainPrefetchWifiOnly = p[rainPrefetchKey] ?: true,
            rainCacheDays = p[rainCacheKey] ?: 3,
            baseLayer = p[baseLayerKey] ?: "GRIS",
            layers = p[layersKey] ?: setOf("rivers", "basins", "stations", "towns"),
            alertsEnabled = p[alertsKey] ?: true,
            vigiNotifyLevel = p[vigiLevelKey] ?: 2,
        )
    }
    val compact: Flow<Boolean> = settings.map { it.compact }

    suspend fun current(): Settings = settings.first()

    suspend fun setCompact(value: Boolean) { store.edit { it[compactKey] = value } }
    suspend fun setTheme(value: ThemeMode) { store.edit { it[themeKey] = value.name } }
    suspend fun setWifiOnly(value: Boolean) { store.edit { it[wifiOnlyKey] = value } }
    suspend fun setArchiveHours(value: Int) { store.edit { it[archiveKey] = value } }

    suspend fun setRainOpacity(v: Float) { store.edit { it[rainOpacityKey] = v } }
    suspend fun setRainSource(v: String) { store.edit { it[rainSourceKey] = v } }
    suspend fun setRainPrefetchWifiOnly(v: Boolean) { store.edit { it[rainPrefetchKey] = v } }
    suspend fun setRainCacheDays(v: Int) { store.edit { it[rainCacheKey] = v } }
    suspend fun setBaseLayer(v: String) { store.edit { it[baseLayerKey] = v } }
    suspend fun setLayers(v: Set<String>) { store.edit { it[layersKey] = v } }
    suspend fun setAlertsEnabled(v: Boolean) { store.edit { it[alertsKey] = v } }
    suspend fun setVigiNotifyLevel(v: Int) { store.edit { it[vigiLevelKey] = v } }
    suspend fun markRainOpened() { store.edit { it[rainOpenedKey] = System.currentTimeMillis() } }
    suspend fun rainOpenedAt(): Long = store.data.first()[rainOpenedKey] ?: 0L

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
