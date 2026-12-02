package fr.perso.debitsdoubsloue.meteo

import android.util.Base64
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class MfError(msg: String) : Exception(msg) {
    class NoKey : MfError("Aucune clé Météo-France saisie")
    class InvalidKey : MfError("Clé refusée (401) : vérifiez-la ou régénérez-la")
    class NotSubscribed(api: String) : MfError("API non souscrite sur le portail : $api")
    class Quota : MfError("Quota Météo-France atteint, nouvel essai dans un moment")
    class Server(code: Int) : MfError("Service Météo-France indisponible ($code)")
    class Missing(code: Int) : MfError("Donnée pas encore publiée ($code)")
    class Net(cause: Throwable) : MfError("Pas de connexion : ${cause.message}")
}

/**
 * Accès au portail Météo-France. Accepte une « API Key » (en-tête apikey) ou un « Application ID »
 * (échange OAuth2 client_credentials, jeton renouvelé automatiquement). Toutes les requêtes passent par
 * le limiteur global (40/min, 250 ms d'écart, pause après 429/5xx).
 */
class MeteoFranceClient(private val secrets: SecretStore, val limiter: RateLimiter = RateLimiter()) {
    private val http = Network.client.newBuilder().readTimeout(90, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build()
    private val tokenLock = Mutex()
    @Volatile private var token: String? = null
    @Volatile private var tokenExpiry = 0L

    companion object {
        const val BASE = "https://public-api.meteofrance.fr/public"
        const val TOKEN_URL = "https://portail-api.meteofrance.fr/token"

        /** Un Application ID est le base64 de « client_id:client_secret ». */
        fun looksLikeAppId(key: String): Boolean = runCatching {
            val d = String(Base64.decode(key.trim(), Base64.DEFAULT))
            d.count { it == ':' } == 1 && d.all { it.code in 32..126 }
        }.getOrDefault(false)
    }

    private suspend fun bearer(key: String, force: Boolean): String = tokenLock.withLock {
        if (!force && token != null && System.currentTimeMillis() < tokenExpiry) return token!!
        limiter.acquire()
        val req = Request.Builder().url(TOKEN_URL)
            .header("Authorization", "Basic ${key.trim()}")
            .post(FormBody.Builder().add("grant_type", "client_credentials").build())
            .build()
        val resp = withContext(Dispatchers.IO) { http.newCall(req).execute() }
        resp.use { r ->
            if (r.code == 401 || r.code == 400) throw MfError.InvalidKey()
            if (!r.isSuccessful) throw MfError.Server(r.code)
            @Serializable data class Tok(@SerialName("access_token") val access: String, @SerialName("expires_in") val expires: Long = 3600)
            val t = Network.json.decodeFromString<Tok>(r.body?.string().orEmpty())
            token = t.access
            tokenExpiry = System.currentTimeMillis() + (t.expires - 120) * 1000
            t.access
        }
    }

    /** Exécute un GET authentifié et renvoie la réponse brute (code HTTP + octets), sans lever pour 4xx. */
    suspend fun raw(url: String): Pair<Int, ByteArray?> {
        val key = secrets.load() ?: throw MfError.NoKey()
        val oauth = looksLikeAppId(key)
        var forceToken = false
        var attempt = 0
        while (true) {
            limiter.acquire()
            val b = Request.Builder().url(url)
            if (oauth) b.header("Authorization", "Bearer ${bearer(key, forceToken)}") else b.header("apikey", key.trim())
            val resp: Response = try {
                withContext(Dispatchers.IO) { http.newCall(b.build()).execute() }
            } catch (e: IOException) {
                if (++attempt >= 3) throw MfError.Net(e)
                limiter.penalize(2_000L * attempt); continue
            }
            val code = resp.code
            when {
                code == 401 && oauth && !forceToken -> { resp.close(); forceToken = true; continue }
                code == 429 || code >= 500 -> {
                    val retry = resp.header("Retry-After")?.toLongOrNull()?.times(1000)
                    resp.close()
                    limiter.penalize(retry ?: (5_000L shl attempt))
                    if (++attempt >= 4) throw if (code == 429) MfError.Quota() else MfError.Server(code)
                    continue
                }
                else -> return code to withContext(Dispatchers.IO) { resp.use { it.body?.bytes() } }
            }
        }
    }

    /** GET authentifié : octets de la réponse, ou exception typée. */
    suspend fun get(url: String, api: String = ""): ByteArray {
        val (code, body) = raw(url)
        return when {
            code in 200..299 -> body ?: ByteArray(0)
            code == 401 -> throw MfError.InvalidKey()
            code == 403 -> throw MfError.NotSubscribed(api)
            code == 404 || code == 400 -> throw MfError.Missing(code)
            else -> throw MfError.Server(code)
        }
    }

    enum class ApiStatus(val label: String) { OK("OK"), NOT_SUBSCRIBED("non souscrite"), INVALID_KEY("clé refusée"), ERROR("erreur") }

    /** Vérifie la clé et les souscriptions avec des requêtes légères. */
    suspend fun testConnection(): List<Pair<String, ApiStatus>> {
        val checks = listOf(
            "AROME" to "$BASE/arome/1.0/wcs/MF-NWP-HIGHRES-AROME-001-FRANCE-WCS/DescribeCoverage?service=WCS&version=2.0.1&coverageID=TEST",
            "AROME-PI" to "$BASE/aromepi/1.0/wcs/MF-NWP-HIGHRES-AROMEPI-001-FRANCE-WCS/DescribeCoverage?service=WCS&version=2.0.1&coverageID=TEST",
            "ARPEGE" to "$BASE/arpege/1.0/wcs/MF-NWP-GLOBAL-ARPEGE-01-EUROPE-WCS/DescribeCoverage?service=WCS&version=2.0.1&coverageID=TEST",
            "Radar" to "$BASE/DPRadar/v1/mosaiques",
            "Vigilance" to "$BASE/DPVigilance/v1/cartevigilance/encours",
        )
        return checks.map { (name, url) ->
            name to runCatching { raw(url).first }.fold(
                onSuccess = { c ->
                    when (c) {
                        401 -> ApiStatus.INVALID_KEY
                        403 -> ApiStatus.NOT_SUBSCRIBED
                        in 200..499 -> ApiStatus.OK // 400/404 = authentifié mais coverage « TEST » inconnue
                        else -> ApiStatus.ERROR
                    }
                },
                onFailure = { if (it is MfError.InvalidKey) ApiStatus.INVALID_KEY else ApiStatus.ERROR },
            )
        }
    }
}
