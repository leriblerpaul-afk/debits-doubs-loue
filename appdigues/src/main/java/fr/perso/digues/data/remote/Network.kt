package fr.perso.digues.data.remote

import fr.perso.digues.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Client HTTP commun (tuiles IGN, cadastre, mises à jour). */
object Network {
    val USER_AGENT = "DiguesDoubsLoue/${BuildConfig.VERSION_NAME} (application Android personnelle)"

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build()) }
            .build()
    }
}
