package fr.perso.debitsdoubsloue.ui.pluie

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Settings
import fr.perso.debitsdoubsloue.data.snapshot
import fr.perso.debitsdoubsloue.meteo.HydroLayers
import fr.perso.debitsdoubsloue.util.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PluieViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    val layers: HydroLayers = HydroLayers.load(application)
    val hasKey: StateFlow<Boolean> = app.secrets.hasKey
    val settings: StateFlow<Settings> = app.prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    private val _stations = MutableStateFlow<List<MapStation>>(emptyList())
    val stations: StateFlow<List<MapStation>> = _stations.asStateFlow()

    init {
        viewModelScope.launch { app.prefs.markRainOpened() }
        viewModelScope.launch {
            val repo = app.repository
            val out = ArrayList<MapStation>()
            for (st in repo.stations()) {
                val info = runCatching { repo.stationInfo(st.codeStation) }.getOrNull() ?: continue
                val lat = info.latitude ?: continue
                val lon = info.longitude ?: continue
                val snap = runCatching { repo.snapshot(st) }.getOrNull()
                val label = snap?.q?.let { "${Format.discharge(it.v)} m³/s" } ?: snap?.h?.let { "${Format.height(it.v)} m" }
                out += MapStation(st.codeStation, st.shortName, lat, lon, label)
                _stations.value = out.toList()
            }
        }
    }

    fun toggleLayer(l: String) = viewModelScope.launch {
        val cur = settings.value.layers
        app.prefs.setLayers(if (l in cur) cur - l else cur + l)
    }

    fun setBase(b: String) = viewModelScope.launch { app.prefs.setBaseLayer(b) }
}
