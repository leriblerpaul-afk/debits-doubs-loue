package fr.perso.debitsdoubsloue.data

import fr.perso.debitsdoubsloue.BuildConfig
import fr.perso.debitsdoubsloue.data.remote.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Request

/** Vérifie (au plus une fois par jour) s'il existe une Release GitHub plus récente. */
class UpdateChecker(private val prefs: Prefs) {

    @Serializable
    private data class Asset(val name: String, @SerialName("browser_download_url") val url: String)

    @Serializable
    private data class Release(
        @SerialName("tag_name") val tag: String,
        @SerialName("html_url") val html: String,
        val assets: List<Asset> = emptyList(),
    )

    sealed interface Result {
        data class Available(val info: UpdateInfo) : Result
        data object UpToDate : Result
        data class Error(val message: String) : Result
    }

    suspend fun checkIfDue(): Result? {
        if (System.currentTimeMillis() - prefs.lastUpdateCheck() < 24 * 3600_000L) return null
        return check()
    }

    suspend fun check(): Result = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .build()
            Network.client.newCall(req).execute().use { r ->
                if (r.code == 404) error("Aucune version publique trouvée (dépôt privé ?)")
                if (!r.isSuccessful) error("GitHub a répondu ${r.code}")
                Network.json.decodeFromString<Release>(r.body?.string().orEmpty())
            }
        }.fold(
            onSuccess = { rel ->
                val v = rel.tag.removePrefix("v")
                val apk = rel.assets.firstOrNull { it.name.endsWith(".apk") }?.url ?: rel.html
                val info = if (isNewer(v, BuildConfig.VERSION_NAME)) UpdateInfo(v, apk, rel.html) else null
                prefs.saveUpdateCheck(info)
                if (info != null) Result.Available(info) else Result.UpToDate
            },
            onFailure = { Result.Error(it.message ?: "Erreur réseau") },
        )
    }

    companion object {
        private fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        /** Compare deux versions « 1.2.3 » (les suffixes -debug/-dev sont ignorés). */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
