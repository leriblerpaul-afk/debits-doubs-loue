package fr.perso.debitsdoubsloue.digues.terrain

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.util.UUID
import kotlin.math.max

/**
 * Photos du module Digues : rangées à côté de la base (`photos/` et vignettes `photos/mini/`),
 * chemins relatifs à la base (lisibles par QGIS après export). JPEG 2048 px, qualité 80 ; vignettes 256 px.
 */
class PhotoStore(private val baseDir: File) {
    val dir get() = File(baseDir, "photos")
    val miniDir get() = File(dir, "mini")

    fun file(chemin: String) = File(baseDir, chemin)
    fun thumb(chemin: String): File = File(miniDir, File(chemin).name).takeIf { it.exists() } ?: file(chemin)

    /** Traite une photo brute (fichier de l'appareil photo ou de la galerie) et renvoie son chemin relatif. */
    fun importJpeg(raw: File, maxSize: Int = 2048, quality: Int = 80): String {
        dir.mkdirs(); miniDir.mkdirs()
        val name = UUID.randomUUID().toString() + ".jpg"
        val rotation = runCatching {
            when (ExifInterface(raw.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
            }
        }.getOrDefault(0f)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(raw.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSize) sample *= 2
        val src = BitmapFactory.decodeFile(raw.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Photo illisible")
        val big = scaled(src, maxSize, rotation)
        File(dir, name).outputStream().use { big.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        val mini = scaled(big, 256, 0f)
        File(miniDir, name).outputStream().use { mini.compress(Bitmap.CompressFormat.JPEG, 75, it) }
        if (mini !== big) mini.recycle()
        if (big !== src) big.recycle()
        src.recycle()
        return "photos/$name"
    }

    private fun scaled(b: Bitmap, maxSize: Int, rotation: Float): Bitmap {
        val s = minOf(1f, maxSize.toFloat() / max(b.width, b.height))
        if (s == 1f && rotation == 0f) return b
        val m = Matrix().apply { postScale(s, s); postRotate(rotation) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }
}
