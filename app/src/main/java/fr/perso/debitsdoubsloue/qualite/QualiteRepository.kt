package fr.perso.debitsdoubsloue.qualite

import android.content.Context
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** Station de suivi de la qualité (liste embarquée, préparée par tools/qualite/build_stations.py). */
@Serializable
data class QStation(
    val c: String,
    val n: String,
    val lon: Double,
    val lat: Double,
    val r: String? = null,
    val cm: String? = null,
    /** Dernière année de physico-chimie, d'hydrobiologie, de pêche (null = pas de données). */
    val pc: Int? = null,
    val bio: Int? = null,
    val fish: Int? = null,
) {
    /** Libellé lisible (« LOUE A ORNANS » → « Loue à Ornans »). */
    val nom: String get() = prettify(n)

    companion object {
        private val small = setOf("a", "à", "au", "aux", "de", "du", "des", "la", "le", "les", "l", "d", "et", "en", "sur", "sous")
        fun prettify(s: String): String = s.trim().lowercase().split(' ').mapIndexed { i, w ->
            when {
                i > 0 && w in small -> if (w == "a") "à" else w
                else -> w.split('-').joinToString("-") { p -> p.replaceFirstChar { it.uppercase() } }
            }
        }.joinToString(" ").replace(" L'", " l'").replace(" D'", " d'")
    }
}

@Serializable
data class QStationList(val source: String, val genere_le: String, val annee_min_pc: Int, val stations: List<QStation>)

/** Analyse physico-chimique : paramètre, date (AAAA-MM-JJ), valeur, « inférieur au seuil de quantification ». */
@Serializable data class PcValue(val p: String, val d: String, val v: Double, val lt: Boolean = false)
@Serializable data class BioValue(val i: String, val d: String, val v: Double)
@Serializable data class FishOp(val op: String, val d: String, val ipr: Double? = null, val cls: Int? = null, val proto: String? = null) {
    /** Méthode de pêche en clair (deux pêches le même jour = deux protocoles différents). */
    val methode: String? get() = proto?.let {
        when {
            it.contains("complète", true) -> "pêche complète"
            it.contains("points", true) -> "pêche par points"
            it.contains("berge", true) -> "pêche en berge"
            else -> it.replaceFirstChar { c -> c.lowercase() }
        }
    }
}
@Serializable data class Taxon(val nom: String, val groupe: String? = null, val n: Double, val latin: String? = null)

@Serializable data class PcData(val at: Long, val values: List<PcValue>)
@Serializable data class BioData(val at: Long, val values: List<BioValue>)
@Serializable data class FishData(val at: Long, val ops: List<FishOp>)
@Serializable data class TaxaData(val at: Long, val taxa: List<Taxon>)

/**
 * Qualité de l'eau et biologie (Hub'Eau). Rapidité :
 * - la liste des stations est embarquée (le service la donne en 60 s environ) ;
 * - les données d'une station sont gardées sur le téléphone et affichées tout de suite ; elles ne sont
 *   redemandées qu'au-delà de [MAX_AGE] (ces résultats ne changent que quelques fois par an).
 */
class QualiteRepository(private val context: Context) {
    companion object {
        const val BASE = "https://hubeau.eaufrance.fr/api/"
        const val MAX_AGE = 7L * 24 * 3600_000
        /** Années de physico-chimie téléchargées. */
        const val PC_YEARS = 6
    }

    private val dir = File(context.filesDir, "qualite").apply { mkdirs() }
    private val locks = ConcurrentHashMap<String, Mutex>()
    private fun lock(k: String) = locks.getOrPut(k) { Mutex() }

    val list: QStationList by lazy {
        context.assets.open("qualite_stations.json").use { Network.json.decodeFromString(QStationList.serializer(), it.readBytes().decodeToString()) }
    }
    val stations: List<QStation> get() = list.stations
    private val byCode by lazy { stations.associateBy { it.c } }
    fun station(code: String) = byCode[code]

    // ------------------------------------------------------------------ cache local

    private inline fun <reified T> readCache(name: String): T? = runCatching {
        File(dir, "$name.json").takeIf { it.exists() }?.readText()?.let { Network.json.decodeFromString<T>(it) }
    }.getOrNull()

    private inline fun <reified T> writeCache(name: String, v: T) = runCatching {
        val f = File(dir, "$name.json.tmp"); f.writeText(Network.json.encodeToString(v)); f.renameTo(File(dir, "$name.json"))
    }

    suspend fun cachedPc(code: String): PcData? = withContext(Dispatchers.IO) { readCache("pc_$code") }
    suspend fun cachedBio(code: String): BioData? = withContext(Dispatchers.IO) { readCache("bio_$code") }
    suspend fun cachedFish(code: String): FishData? = withContext(Dispatchers.IO) { readCache("fish2_$code") }

    private fun fresh(at: Long?) = at != null && System.currentTimeMillis() - at < MAX_AGE

    // ------------------------------------------------------------------ réseau

    /** Toutes les pages d'une requête Hub'Eau (« next »). */
    private suspend fun pages(path: String, params: Map<String, String>): List<JsonObject> = withContext(Dispatchers.IO) {
        val b = (BASE + path).toHttpUrl().newBuilder()
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        var url: String? = b.build().toString()
        val out = ArrayList<JsonObject>()
        var guard = 0
        while (url != null && guard++ < 40) {
            val body = Network.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) error("Hub'Eau ${r.code}")
                r.body!!.string()
            }
            val o = Network.json.parseToJsonElement(body).jsonObject
            o["data"]?.jsonArray?.forEach { out += it.jsonObject }
            url = (o["next"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() && it != "null" }
            if ((o["data"] as? JsonArray)?.isEmpty() != false) break
        }
        out
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull ?: num(k)?.toInt()
    private fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray) ?: emptyList()

    /** Physico-chimie des [PC_YEARS] dernières années (paramètres de la grille). */
    suspend fun pc(code: String, force: Boolean = false): PcData = lock("pc$code").withLock {
        cachedPc(code)?.takeIf { !force && fresh(it.at) }?.let { return it }
        val from = LocalDate.now().minusYears(PC_YEARS.toLong()).withDayOfYear(1).toString()
        val rows = pages(
            "v2/qualite_rivieres/analyse_pc",
            mapOf("code_station" to code, "code_parametre" to SeqEau.codes, "date_debut_prelevement" to from, "size" to "5000",
                "fields" to "code_parametre,date_prelevement,resultat,code_remarque"),
        )
        val values = rows.mapNotNull { r ->
            val v = r.num("resultat") ?: return@mapNotNull null
            val p = r.str("code_parametre") ?: return@mapNotNull null
            val d = r.str("date_prelevement")?.take(10) ?: return@mapNotNull null
            // code remarque 1 = résultat quantifié ; 2 / 10 / 7… = inférieur au seuil (on garde la valeur du seuil)
            PcValue(p, d, v, lt = r.str("code_remarque").let { it != null && it != "1" })
        }.sortedBy { it.d }
        PcData(System.currentTimeMillis(), values).also { withContext(Dispatchers.IO) { writeCache("pc_$code", it) } }
    }

    suspend fun bio(code: String, force: Boolean = false): BioData = lock("bio$code").withLock {
        cachedBio(code)?.takeIf { !force && fresh(it.at) }?.let { return it }
        val rows = pages("v1/hydrobio/indices", mapOf("code_station_hydrobio" to code, "code_indice" to BioIndices.codes, "size" to "5000",
            "fields" to "code_indice,date_prelevement,resultat_indice"))
        val values = rows.mapNotNull { r ->
            BioValue(r.str("code_indice") ?: return@mapNotNull null, r.str("date_prelevement")?.take(10) ?: return@mapNotNull null, r.num("resultat_indice") ?: return@mapNotNull null)
        }.sortedBy { it.d }
        BioData(System.currentTimeMillis(), values).also { withContext(Dispatchers.IO) { writeCache("bio_$code", it) } }
    }

    suspend fun fish(code: String, force: Boolean = false): FishData = lock("fish$code").withLock {
        cachedFish(code)?.takeIf { !force && fresh(it.at) }?.let { return it }
        val rows = pages("v1/etat_piscicole/indicateurs", mapOf("code_station" to code, "size" to "1000",
            "fields" to "code_operation,date_operation,ipr_note,ipr_code_classe,protocole_peche"))
        val ops = rows.mapNotNull { r ->
            FishOp(r.str("code_operation") ?: return@mapNotNull null, r.str("date_operation")?.take(10) ?: return@mapNotNull null, r.num("ipr_note"), r.int("ipr_code_classe"), r.str("protocole_peche"))
        }.distinctBy { it.op }.sortedBy { it.d }
        FishData(System.currentTimeMillis(), ops).also { withContext(Dispatchers.IO) { writeCache("fish2_$code", it) } }
    }

    /** Poissons pêchés lors d'une opération : effectif par espèce (somme des lots). */
    suspend fun fishSpecies(code: String, op: String): TaxaData = lock("fs$code$op").withLock {
        val name = "fishsp_${code}_$op"
        withContext(Dispatchers.IO) { readCache<TaxaData>(name) }?.let { return it } // une pêche ne change plus
        val rows = pages("v1/etat_piscicole/observations", mapOf("code_station" to code, "code_operation" to op, "size" to "5000",
            "fields" to "code_lot,effectif_lot,nom_commun_taxon,nom_latin_taxon"))
        val lots = rows.distinctBy { it.str("code_lot") ?: it.toString() }
        val taxa = lots.groupBy { it.str("nom_commun_taxon") ?: it.str("nom_latin_taxon") ?: "Espèce inconnue" }.map { (nom, l) ->
            Taxon(nom, null, l.sumOf { it.num("effectif_lot") ?: 0.0 }, l.firstNotNullOfOrNull { it.str("nom_latin_taxon") })
        }.sortedByDescending { it.n }
        TaxaData(System.currentTimeMillis(), taxa).also { withContext(Dispatchers.IO) { writeCache(name, it) } }
    }

    /** Macroinvertébrés d'un prélèvement : taxon, groupe (ordre), nombre d'individus. */
    suspend fun invertebrates(code: String, date: String): TaxaData = lock("inv$code$date").withLock {
        val name = "inv2_${code}_$date"
        withContext(Dispatchers.IO) { readCache<TaxaData>(name) }?.let { return it }
        // le service attend des dates-heures complètes et une fenêtre autour du jour ; on garde ensuite le jour exact
        val day = LocalDate.parse(date)
        val rows = pages("v1/hydrobio/taxons", mapOf("code_station_hydrobio" to code, "code_support" to "13",
            "date_debut_prelevement" to "${day.minusDays(1)}T00:00:00Z", "date_fin_prelevement" to "${day.plusDays(1)}T00:00:00Z",
            // pas de « fields » : avec ce filtre, le service renvoie libelles_taxons_parents = null
            "size" to "5000"))
            .filter { it.str("date_prelevement")?.startsWith(date) == true }
        val taxa = rows.mapNotNull { r ->
            val nom = r.str("libelle_appel_taxon") ?: return@mapNotNull null
            val parents = r.arr("libelles_taxons_parents").mapNotNull { (it as? JsonPrimitive)?.content }
            Taxon(nom, Groups.of(parents), r.num("resultat_taxon") ?: 0.0)
        }.groupBy { it.nom }.map { (nom, l) -> Taxon(nom, l.first().groupe, l.sumOf { it.n }) }.sortedByDescending { it.n }
        TaxaData(System.currentTimeMillis(), taxa).also { withContext(Dispatchers.IO) { writeCache(name, it) } }
    }

    /** Les trois jeux de données d'une station, en parallèle (chacun s'affiche dès qu'il arrive). */
    suspend fun refreshAll(s: QStation, force: Boolean = false, onEach: suspend () -> Unit) = coroutineScope {
        val a = if (s.pc != null) async { runCatching { pc(s.c, force) }.also { onEach() } } else null
        val b = if (s.bio != null) async { runCatching { bio(s.c, force) }.also { onEach() } } else null
        val c = if (s.fish != null) async { runCatching { fish(s.c, force) }.also { onEach() } } else null
        listOfNotNull(a, b, c).map { it.await() }.all { it.isSuccess }
    }
}

/** Grands groupes de macroinvertébrés, en français, d'après la classification (ordre ou classe). */
object Groups {
    private val names = linkedMapOf(
        "Ephemeroptera" to "Éphémères", "Plecoptera" to "Plécoptères", "Trichoptera" to "Trichoptères", "Coleoptera" to "Coléoptères",
        "Diptera" to "Diptères", "Odonata" to "Libellules", "Heteroptera" to "Hétéroptères", "Megaloptera" to "Mégaloptères",
        "Amphipoda" to "Gammares (amphipodes)", "Isopoda" to "Aselles (isopodes)", "Decapoda" to "Écrevisses", "Gastropoda" to "Mollusques gastéropodes",
        "Bivalvia" to "Mollusques bivalves", "Oligochaeta" to "Vers oligochètes", "Hirudinea" to "Sangsues", "Clitellata" to "Vers (clitellates)",
        "Turbellaria" to "Planaires", "Platyhelminthes" to "Planaires", "Hydracarina" to "Hydracariens", "Arachnida" to "Hydracariens",
        "Nematoda" to "Nématodes", "Crustacea" to "Crustacés", "Malacostraca" to "Crustacés",
    )
    fun of(parents: List<String>): String? = names.entries.firstOrNull { (k, _) -> k in parents }?.value
}
