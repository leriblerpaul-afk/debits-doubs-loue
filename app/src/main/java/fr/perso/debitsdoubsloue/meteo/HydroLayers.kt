package fr.perso.debitsdoubsloue.meteo

import android.content.Context
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.serialization.Serializable

@Serializable data class BasinShape(val name: String, val level: Int, val rings: List<List<List<Double>>>)
@Serializable data class RiverShape(val name: String, val cls: Int, val lines: List<List<List<Double>>>)
@Serializable data class Town(val name: String, val lat: Double, val lon: Double, val pop: Int)

/** Contours de bassins, cours d'eau et villes embarqués (assets/hydro_layers.json). */
@Serializable
data class HydroLayers(
    val source: String,
    val date: String,
    /** ouest, sud, est, nord du bassin du Doubs. */
    val bounds: List<Double>,
    val basins: List<BasinShape>,
    val rivers: List<RiverShape>,
    val towns: List<Town>,
) {
    companion object {
        @Volatile private var cached: HydroLayers? = null
        fun load(ctx: Context): HydroLayers = cached ?: ctx.assets.open("hydro_layers.json").use {
            Network.json.decodeFromString<HydroLayers>(it.readBytes().decodeToString())
        }.also { cached = it }
    }
}

/** Emprise de travail : tout le bassin du Doubs (affluents et partie suisse compris) + marge. */
object MeteoArea {
    const val WEST = 4.85
    const val EAST = 7.45
    const val SOUTH = 46.50
    const val NORTH = 47.95
}
