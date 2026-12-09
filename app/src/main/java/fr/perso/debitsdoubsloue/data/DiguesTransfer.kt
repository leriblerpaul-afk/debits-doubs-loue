package fr.perso.debitsdoubsloue.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Données du volet Digues laissées sur le téléphone par les versions 2.x de cette appli.
 * Le volet vit désormais dans l'appli « Digues » : on les lui envoie (ZIP), puis on peut les supprimer ici.
 */
object DiguesTransfer {
    private const val ACTION = "fr.perso.digues.action.TRANSFER"
    private val PACKAGES = listOf("fr.perso.digues", "fr.perso.digues.debug")

    private fun root(ctx: Context) = File(ctx.filesDir, "digues")

    /** Vrai s'il reste une base Digues de l'ancienne version. */
    fun exists(ctx: Context) = File(root(ctx), "terrain.gpkg").exists()

    /** Taille des données (Mo), hors fonds de carte hors ligne et jeu de démonstration. */
    fun sizeMb(ctx: Context) = files(ctx).sumOf { it.length() } / 1e6

    private fun files(ctx: Context): List<File> {
        val r = root(ctx)
        return r.walkTopDown().filter { it.isFile }
            .filter { f -> f.relativeTo(r).path.let { !it.startsWith("fonds") && !it.startsWith("demo") } }.toList()
    }

    /** Prépare le ZIP et ouvre l'appli Digues. Renvoie un message d'erreur, ou null si l'envoi est parti. */
    suspend fun send(ctx: Context): String? {
        val zip = withContext(Dispatchers.IO) {
            val r = root(ctx)
            val out = File(File(ctx.cacheDir, "exports").apply { mkdirs() }, "digues_transfert.zip")
            ZipOutputStream(out.outputStream().buffered()).use { z ->
                files(ctx).forEach { f ->
                    z.putNextEntry(ZipEntry(f.relativeTo(r).path.replace(File.separatorChar, '/')))
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
            out
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", zip)
        val sp = ctx.getSharedPreferences("digues", Context.MODE_PRIVATE)
        for (p in PACKAGES) {
            val i = Intent(ACTION).setPackage(p).setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra("fr.perso.digues.extra.DEVICE_ID", sp.getString("device_id", null))
                .putExtra("fr.perso.digues.extra.AGENT", sp.getString("agent", null))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            i.clipData = ClipData.newRawUri("digues", uri)
            try { ctx.startActivity(i); return null } catch (_: ActivityNotFoundException) { }
        }
        return "L'appli « Digues » n'est pas installée. Installez-la d'abord (page des versions sur GitHub), puis réessayez."
    }

    /** Supprime définitivement les anciennes données Digues de cette appli. */
    suspend fun delete(ctx: Context) = withContext(Dispatchers.IO) {
        root(ctx).deleteRecursively()
        ctx.getSharedPreferences("digues", Context.MODE_PRIVATE).edit().clear().apply()
        File(ctx.cacheDir, "exports/digues_transfert.zip").delete()
    }
}
