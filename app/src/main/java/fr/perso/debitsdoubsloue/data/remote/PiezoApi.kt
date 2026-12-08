package fr.perso.debitsdoubsloue.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url

@Serializable
data class PiezoStationDto(
    @SerialName("code_bss") val codeBss: String,
    @SerialName("bss_id") val bssId: String,
    @SerialName("nom_commune") val commune: String? = null,
    @SerialName("code_departement") val departement: String? = null,
    @SerialName("nom_departement") val nomDepartement: String? = null,
    @SerialName("date_debut_mesure") val dateDebut: String? = null,
    @SerialName("date_fin_mesure") val dateFin: String? = null,
    @SerialName("nb_mesures_piezo") val nbMesures: Int? = null,
    @SerialName("libelle_pe") val libelle: String? = null,
    @SerialName("noms_masse_eau_edl") val massesEau: List<String>? = null,
    @SerialName("altitude_station") val altitude: String? = null,
    @SerialName("x") val longitude: Double? = null,
    @SerialName("y") val latitude: Double? = null,
) {
    val nappe: String? get() = massesEau?.firstOrNull()
}

@Serializable
data class ChroniqueDto(
    @SerialName("date_mesure") val date: String,
    @SerialName("bss_id") val bssId: String? = null,
    @SerialName("niveau_nappe_eau") val niveau: Double? = null,
    @SerialName("profondeur_nappe") val profondeur: Double? = null,
)

@Serializable
data class ChroniqueTrDto(
    @SerialName("date_mesure") val date: String,
    @SerialName("bss_id") val bssId: String? = null,
    @SerialName("niveau_eau_ngf") val niveau: Double? = null,
    @SerialName("profondeur_nappe") val profondeur: Double? = null,
)

/** Hub'Eau – Piézométrie (données ADES). */
interface PiezoApi {
    @GET("stations")
    suspend fun stations(
        @Query("code_departement") departement: String? = null,
        @Query("bss_id") bssId: String? = null,
        @Query("size") size: Int = 2000,
        @Query("format") format: String = "json",
        @Query("fields") fields: String = "code_bss,bss_id,nom_commune,code_departement,nom_departement,date_debut_mesure," +
            "date_fin_mesure,nb_mesures_piezo,libelle_pe,noms_masse_eau_edl,altitude_station,x,y",
    ): Page<PiezoStationDto>

    @GET("chroniques")
    suspend fun chroniques(
        @Query("bss_id") bssId: String,
        @Query("date_debut_mesure") from: String? = null,
        @Query("size") size: Int = 20000,
        @Query("sort") sort: String = "asc",
        @Query("fields") fields: String = "date_mesure,niveau_nappe_eau,profondeur_nappe",
    ): Page<ChroniqueDto>

    @GET
    suspend fun chroniquesNext(@Url url: String): Page<ChroniqueDto>

    @GET("chroniques_tr")
    suspend fun chroniquesTr(
        @Query("bss_id") bssId: String,
        @Query("date_debut_mesure") from: String? = null,
        @Query("size") size: Int = 5000,
        @Query("sort") sort: String = "desc",
        @Query("fields") fields: String = "date_mesure,niveau_eau_ngf,profondeur_nappe",
    ): Page<ChroniqueTrDto>

    companion object {
        const val BASE_URL = "https://hubeau.eaufrance.fr/api/v1/niveaux_nappes/"
        val instance: PiezoApi by lazy {
            Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(Network.client)
                .addConverterFactory(Network.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(PiezoApi::class.java)
        }
    }
}
