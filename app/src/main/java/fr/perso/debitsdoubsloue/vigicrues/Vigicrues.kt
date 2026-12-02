package fr.perso.debitsdoubsloue.vigicrues

import fr.perso.debitsdoubsloue.BuildConfig
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.time.Instant
import java.time.OffsetDateTime

@Serializable
data class HistoricFlood(val label: String, val height: Double?, val flow: Double?) {
    /** « Crue du 23/01/2018 » → « 2018 ». */
    val year: String get() = Regex("(\\d{4})").findAll(label).lastOrNull()?.value ?: label
}

data class VcStationInfo(val code: String, val name: String, val river: String, val prevision: Boolean, val floods: List<HistoricFlood>)

data class ForecastPoint(val t: Long, val min: Double?, val mean: Double, val max: Double?)
data class VcForecast(val grandeur: String, val produced: Instant?, val points: List<ForecastPoint>, val comment: String?)

data class Troncon(val code: String, val name: String)

/** Niveaux de vigilance : 1 vert, 2 jaune, 3 orange, 4 rouge. */
object VigiLevel {
    fun label(l: Int) = when (l) { 2 -> "jaune"; 3 -> "orange"; 4 -> "rouge"; else -> "vert" }
    fun meaning(l: Int) = when (l) {
        2 -> "risque de crue génératrice de débordements et de dommages localisés"
        3 -> "risque de crue génératrice de débordements importants"
        4 -> "risque de crue majeure"
        else -> "pas de vigilance particulière"
    }
}

/** Accès aux services publics VigiCrues (sans clé) et au relais GitHub pour les niveaux de vigilance. */
object VigicruesApi {
    private const val BASE = "https://www.vigicrues.gouv.fr/services"

    private suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        Network.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }

    private fun obj(s: String) = Network.json.parseToJsonElement(s).jsonObject
    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.num(k: String) = this[k]?.jsonPrimitive?.doubleOrNull

    suspend fun station(code: String): VcStationInfo? {
        val o = obj(get("$BASE/station.json/index.php?CdStationHydro=$code") ?: return null)
        val vc = o["VigilanceCrues"] as? JsonObject
        val floods = (vc?.get("CruesHistoriques") as? JsonArray)?.map { e ->
            val f = e.jsonObject
            HistoricFlood(f.str("LbUsuel") ?: "", f.num("ValHauteur")?.takeIf { it > 0 }, f.num("ValDebit")?.takeIf { it > 0 })
        }.orEmpty()
        return VcStationInfo(code, o.str("LbStationHydro") ?: code, o.str("LbCoursEau") ?: "", vc?.get("StationPrevision")?.jsonPrimitive?.contentOrNull == "true", floods)
    }

    /** Prévision VigiCrues (« H » hauteur en m, « Q » débit en m³/s) ; liste vide hors épisode de crue. */
    suspend fun forecast(code: String, grandeur: String): VcForecast? {
        val q = if (grandeur == "Q") "&GrdSimul=Q" else ""
        val s = get("$BASE/previsions.json/index.php?CdStationHydro=$code&FormatDate=iso$q") ?: return null
        return parseForecast(s, grandeur)
    }

    fun parseForecast(json: String, grandeur: String): VcForecast {
        val simul = obj(json)["Simul"]?.jsonObject ?: return VcForecast(grandeur, null, emptyList(), null)
        val produced = simul["DtProdSimul"]?.let { runCatching { OffsetDateTime.parse(it.jsonPrimitive.content).toInstant() }.getOrNull() }
        val pts = (simul["Prevs"] as? JsonArray)?.mapNotNull { e ->
            val p = e.jsonObject
            val t = p.str("DtPrev")?.let { runCatching { OffsetDateTime.parse(it).toEpochSecond() }.getOrNull() } ?: return@mapNotNull null
            val mean = p.num("ResMoyPrev") ?: return@mapNotNull null
            ForecastPoint(t, p.num("ResMinPrev"), mean, p.num("ResMaxPrev"))
        }.orEmpty().sortedBy { it.t }
        return VcForecast(grandeur, produced, pts, simul.str("CommentSimul")?.takeIf { it.isNotBlank() })
    }

    /** Tous les tronçons de vigilance de France (référentiel, ≈ 90 Ko). */
    suspend fun troncons(): List<Troncon> {
        val o = obj(get("$BASE/TronEntVigiCru.json") ?: return emptyList())
        return o["ListEntVigiCru"]!!.jsonArray.mapNotNull { e ->
            val t = e.jsonObject
            if (t.str("TypEntVigiCru") != "8") null else Troncon(t.str("CdEntVigiCru") ?: return@mapNotNull null, t.str("LbEntVigiCru") ?: "")
        }.sortedBy { it.name }
    }

    /** Stations d'un tronçon (code, nom). */
    suspend fun tronconStations(code: String): List<Pair<String, String>> {
        val o = obj(get("$BASE/TronEntVigiCru.json?CdEntVigiCru=$code&TypEntVigiCru=8") ?: return emptyList())
        val e = o["ListEntVigiCru"]?.jsonArray?.firstOrNull()?.jsonObject ?: return emptyList()
        return (e["aNMoinsUn"] as? JsonArray)?.mapNotNull { s ->
            val so = s.jsonObject
            (so.str("CdEntVigiCruInferieur") ?: return@mapNotNull null) to (so.str("LbEntVigiCruInferieur") ?: "")
        }.orEmpty().sortedBy { it.second }
    }

    /** Niveaux de vigilance de tous les tronçons, publiés par le relais GitHub (≈ 9 Ko). */
    suspend fun vigilance(): Pair<Instant?, Map<String, Pair<String, Int>>>? {
        val s = get("https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/radar-data/vigicrues.json") ?: return null
        return parseVigilance(s)
    }

    fun parseVigilance(s: String): Pair<Instant?, Map<String, Pair<String, Int>>> {
        val o = obj(s)
        val updated = o.str("updated")?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
        val t = o["t"]!!.jsonObject.mapValues { (_, v) -> v.jsonArray.let { a -> a[0].jsonPrimitive.content to (a[1].jsonPrimitive.content.toIntOrNull() ?: 1) } }
        return updated to t
    }
}

/** Stations VigiCrues proposées par défaut : points de prévision du bassin du Doubs (Loue, Allan, Savoureuse comprises). */
object DefaultVcStations {
    data class Def(val code: String, val name: String, val river: String, val troncon: String, val tronconName: String)
    val list = listOf(
        Def("U222201001", "Mathay", "Doubs", "RS31", "Doubs en amont de l'Arcier"),
        Def("U240201001", "Voujeaucourt", "Doubs", "RS31", "Doubs en amont de l'Arcier"),
        Def("U250201001", "Esnans", "Doubs", "RS31", "Doubs en amont de l'Arcier"),
        Def("U251201001", "Besançon", "Doubs", "RS32", "Doubs de l'Arcier à la Loue"),
        Def("U254201001", "Rochefort-sur-Nenon", "Doubs", "RS32", "Doubs de l'Arcier à la Loue"),
        Def("U255201001", "Dole", "Doubs", "RS32", "Doubs de l'Arcier à la Loue"),
        Def("U260404001", "Ornans", "Loue", "RS41", "Loue"),
        Def("U260403001", "Vuillafans", "Loue", "RS41", "Loue"),
        Def("U262401001", "Chenecey", "Loue", "RS41", "Loue"),
        Def("U263401001", "Champagne-sur-Loue", "Loue", "RS41", "Loue"),
        Def("U272201001", "Neublans", "Doubs", "RS70", "Doubs en aval de la Loue"),
        Def("U273201001", "Navilly", "Doubs", "RS70", "Doubs en aval de la Loue"),
        Def("U235401001", "Courcelles", "Allan", "RS17", "Allan"),
        Def("U234503001", "Belfort", "Savoureuse", "RS18", "Savoureuse"),
    )
}

