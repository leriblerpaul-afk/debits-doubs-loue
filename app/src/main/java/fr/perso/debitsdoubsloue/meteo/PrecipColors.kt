package fr.perso.debitsdoubsloue.meteo

/** Échelles de couleurs météo classiques (bleu clair → bleu → violet → rose), 0 = transparent. */
object PrecipColors {
    /** Seuils d'intensité en mm/h. */
    val INTENSITY = floatArrayOf(0.1f, 0.5f, 1f, 2f, 5f, 10f, 20f, 50f)
    /** Seuils de cumul en mm. */
    val CUMUL = floatArrayOf(1f, 2f, 5f, 10f, 15f, 20f, 30f, 50f, 75f, 100f, 150f)

    private val INTENSITY_COLORS = intArrayOf(
        0xFFB4E1FA.toInt(), 0xFF78C3F0.toInt(), 0xFF3C96E6.toInt(), 0xFF1E5FD2.toInt(),
        0xFF5A32B4.toInt(), 0xFF9628A0.toInt(), 0xFFD2288C.toInt(), 0xFFFF5AB4.toInt(),
    )
    private val CUMUL_COLORS = intArrayOf(
        0xFFC8EBFA.toInt(), 0xFF9BD7F5.toInt(), 0xFF64B9EB.toInt(), 0xFF3291DC.toInt(), 0xFF1E64C8.toInt(),
        0xFF2D3CAA.toInt(), 0xFF5A2DA5.toInt(), 0xFF8C28A0.toInt(), 0xFFBE2896.toInt(), 0xFFE6328C.toInt(), 0xFFFF78BE.toInt(),
    )

    fun thresholds(cumul: Boolean) = if (cumul) CUMUL else INTENSITY
    fun colors(cumul: Boolean) = if (cumul) CUMUL_COLORS else INTENSITY_COLORS

    /** Couleur ARGB d'une valeur (0 si sous le premier seuil ou sans donnée), avec opacité [alpha] 0–1. */
    fun color(v: Float, cumul: Boolean, alpha: Float = 1f): Int {
        if (v.isNaN()) return 0
        val t = thresholds(cumul)
        if (v < t[0]) return 0
        var i = t.size - 1
        while (i > 0 && v < t[i]) i--
        val c = colors(cumul)[i]
        val a = (alpha.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
        return (a shl 24) or (c and 0x00FFFFFF)
    }

    /** Colorise une grille entière (pixels ARGB, même disposition que la grille). */
    fun colorize(g: Grid, cumul: Boolean, alpha: Float): IntArray = IntArray(g.values.size) { color(g.values[it], cumul, alpha) }
}
