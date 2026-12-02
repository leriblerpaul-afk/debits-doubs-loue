package fr.perso.debitsdoubsloue.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Export CSV (séparateur « ; », virgule décimale : s'ouvre directement dans un tableur français). */
object CsvExport {
    fun number(v: Double, decimals: Int = 4): String = "%.${decimals}f".format(java.util.Locale.FRANCE, v)

    suspend fun write(context: Context, fileName: String, header: List<String>, rows: Sequence<List<String>>): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000L) it.delete() }
            val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val f = File(dir, safe)
            f.bufferedWriter(Charsets.UTF_8).use { w ->
                w.write("﻿") // BOM : accents corrects dans Excel
                w.write(header.joinToString(";")); w.newLine()
                rows.forEach { w.write(it.joinToString(";")); w.newLine() }
            }
            f
        }

    fun share(context: Context, file: File, title: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
