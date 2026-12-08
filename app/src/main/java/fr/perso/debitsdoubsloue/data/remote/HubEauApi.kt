package fr.perso.debitsdoubsloue.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url

@Serializable
data class Page<T>(
    val count: Int? = null,
    val next: String? = null,
    val data: List<T> = emptyList(),
)

@Serializable
data class TrDto(
    @SerialName("date_obs") val date: String,
    @SerialName("resultat_obs") val value: Double? = null,
    /** Présent seulement dans les requêtes groupées (plusieurs stations à la fois). */
    @SerialName("code_station") val codeStation: String? = null,
)

@Serializable
data class ElabDto(
    @SerialName("date_obs_elab") val date: String,
    @SerialName("resultat_obs_elab") val value: Double? = null,
    @SerialName("code_statut") val statut: Int? = null,
    @SerialName("code_qualification") val qualification: Int? = null,
)

@Serializable
data class StationDto(
    @SerialName("code_station") val codeStation: String,
    @SerialName("code_site") val codeSite: String? = null,
    @SerialName("libelle_station") val libelle: String? = null,
    @SerialName("libelle_site") val libelleSite: String? = null,
    @SerialName("libelle_cours_eau") val coursEau: String? = null,
    @SerialName("libelle_commune") val commune: String? = null,
    @SerialName("code_departement") val departement: String? = null,
    @SerialName("libelle_departement") val libelleDepartement: String? = null,
    @SerialName("longitude_station") val longitude: Double? = null,
    @SerialName("latitude_station") val latitude: Double? = null,
    @SerialName("altitude_ref_alti_station") val altitude: Double? = null,
    @SerialName("date_ouverture_station") val dateOuverture: String? = null,
    @SerialName("date_fermeture_station") val dateFermeture: String? = null,
    @SerialName("en_service") val enService: Boolean? = null,
    @SerialName("type_station") val type: String? = null,
    @SerialName("commentaire_station") val commentaire: String? = null,
)

interface HubEauApi {
    @GET("observations_tr")
    suspend fun observationsTr(
        @Query("code_entite") code: String,
        @Query("grandeur_hydro") grandeur: String,
        @Query("date_debut_obs") from: String? = null,
        @Query("size") size: Int = 20000,
        @Query("fields") fields: String = "date_obs,resultat_obs",
    ): Page<TrDto>

    @GET
    suspend fun observationsTrNext(@Url url: String): Page<TrDto>

    /** Plusieurs stations en une requête (codes séparés par des virgules) : bien plus rapide que station par station. */
    @GET("observations_tr")
    suspend fun observationsTrMany(
        @Query("code_entite") codes: String,
        @Query("grandeur_hydro") grandeur: String,
        @Query("date_debut_obs") from: String,
        @Query("date_fin_obs") to: String? = null,
        @Query("size") size: Int = 20000,
        @Query("fields") fields: String = "code_station,date_obs,resultat_obs",
    ): Page<TrDto>

    @GET("obs_elab")
    suspend fun obsElab(
        @Query("code_entite") code: String,
        @Query("grandeur_hydro_elab") grandeur: String,
        @Query("date_debut_obs_elab") from: String? = null,
        @Query("date_fin_obs_elab") to: String? = null,
        @Query("size") size: Int = 20000,
        @Query("fields") fields: String = "date_obs_elab,resultat_obs_elab,code_statut,code_qualification",
    ): Page<ElabDto>

    @GET
    suspend fun obsElabNext(@Url url: String): Page<ElabDto>

    @GET("referentiel/stations")
    suspend fun stations(
        @Query("code_station") code: String? = null,
        @Query("size") size: Int = 50,
        @Query("format") format: String = "json",
        @Query("libelle_station") libelle: String? = null,
        @Query("code_departement") departement: String? = null,
    ): Page<StationDto>

    /** Sonde légère : existe-t-il des mesures pour cette grandeur ? (count) */
    @GET("observations_tr")
    suspend fun probeTr(
        @Query("code_entite") code: String,
        @Query("grandeur_hydro") grandeur: String,
        @Query("size") size: Int = 1,
        @Query("fields") fields: String = "date_obs",
    ): Page<TrDto>

    @GET("obs_elab")
    suspend fun probeElab(
        @Query("code_entite") code: String,
        @Query("grandeur_hydro_elab") grandeur: String,
        @Query("size") size: Int = 1,
        @Query("fields") fields: String = "date_obs_elab",
    ): Page<ElabDto>
}
