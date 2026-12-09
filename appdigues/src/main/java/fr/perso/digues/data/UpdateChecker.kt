package fr.perso.digues.data

import android.content.Context
import fr.perso.digues.BuildConfig
import fr.perso.digues.data.remote.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Request

/**
 * Mises à jour de l'appli Digues : Releases GitHub du dépôt commun dont le tag commence par « digues-v »
 * (les versions « vX.Y.Z » sont celles de l'appli Débits Doubs-Loue).
 */
class UpdateChecker(context: Context) {
    private val sp = context.getSharedPreferences("updates", 0)

    @Serializable private data class Asset(val name: String, @SerialName("browser_download_url") val url: String)

    @Serializable private data class Release(
        @SerialName("tag_name") val tag: String,
        @SerialName("html_url") val html: String,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<Asset> = emptyList(),
    )

    data class Info(val version: String, val apkUrl: String, val pageUrl: String)

    sealed interface Result {
        data class Available(val info: Info) : Result
        data object UpToDate : Result
        data class Error(val message: String) : Result
    }

    /** Dernière version trouvée lors de la vérification précédente (sans réseau). */
    fun known(): Info? = sp.getString("version", null)?.takeIf { isNewer(it, BuildConfig.VERSION_NAME) }
        ?.let { Info(it, sp.getString("apk", "")!!, sp.getString("page", "")!!) }

    suspend fun checkIfDue(): Result? =
        if (System.currentTimeMillis() - sp.getLong("checked", 0) < 24 * 3600_000L) null else check()

    suspend fun check(): Result = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases?per_page=40")
                .header("Accept", "application/vnd.github+json").build()
            Network.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) error("GitHub a répondu ${r.code}")
                Network.json.decodeFromString<List<Release>>(r.body?.string().orEmpty())
            }.filter { it.tag.startsWith(TAG_PREFIX) && !it.draft && !it.prerelease }
                .maxWithOrNull { a, b -> compare(a.tag.removePrefix(TAG_PREFIX), b.tag.removePrefix(TAG_PREFIX)) }
        }.fold(
            onSuccess = { rel ->
                val e = sp.edit().putLong("checked", System.currentTimeMillis())
                val v = rel?.tag?.removePrefix(TAG_PREFIX)
                if (rel != null && v != null && isNewer(v, BuildConfig.VERSION_NAME)) {
                    val apk = rel.assets.firstOrNull { it.name.endsWith(".apk") }?.url ?: rel.html
                    e.putString("version", v).putString("apk", apk).putString("page", rel.html).apply()
                    Result.Available(Info(v, apk, rel.html))
                } else { e.remove("version").apply(); Result.UpToDate }
            },
            onFailure = { Result.Error(it.message ?: "Erreur réseau") },
        )
    }

    companion object {
        const val TAG_PREFIX = "digues-v"
        private fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        fun compare(a: String, b: String): Int {
            val x = parts(a); val y = parts(b)
            for (i in 0 until maxOf(x.size, y.size)) { val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 }); if (c != 0) return c }
            return 0
        }
        fun isNewer(candidate: String, current: String) = compare(candidate, current) > 0
    }
}
