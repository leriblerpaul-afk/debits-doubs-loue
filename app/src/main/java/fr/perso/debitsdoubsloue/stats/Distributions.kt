package fr.perso.debitsdoubsloue.stats

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Lois statistiques utilisées pour les étiages (log-normale) et les crues (Gumbel). */
object Distributions {

    /** Quantile de la loi normale centrée réduite (algorithme d'Acklam, précision ~1e-9). */
    fun normalInv(p: Double): Double {
        require(p > 0.0 && p < 1.0) { "p hors de ]0,1[" }
        val a = doubleArrayOf(-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
            1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00)
        val b = doubleArrayOf(-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
            6.680131188771972e+01, -1.328068155288572e+01)
        val c = doubleArrayOf(-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
            -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00)
        val d = doubleArrayOf(7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00,
            3.754408661907416e+00)
        val pLow = 0.02425
        val pHigh = 1 - pLow
        return when {
            p < pLow -> {
                val q = sqrt(-2 * ln(p))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
            }
            p <= pHigh -> {
                val q = p - 0.5
                val r = q * q
                (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                    (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1)
            }
            else -> {
                val q = sqrt(-2 * ln(1 - p))
                -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
            }
        }
    }

    /** Ajustement log-normal (Galton) : moyenne et écart-type des logarithmes. */
    data class LogNormal(val mu: Double, val sigma: Double) {
        /** Valeur sèche de période de retour [t] ans (non-dépassement 1/t). */
        fun lowFlow(t: Int): Double = exp(mu + sigma * normalInv(1.0 / t))
    }

    fun fitLogNormal(values: List<Double>): LogNormal? {
        val logs = values.filter { it > 0 }.map { ln(it) }
        if (logs.size < 5) return null
        val mu = logs.average()
        val sd = sqrt(logs.sumOf { (it - mu) * (it - mu) } / (logs.size - 1))
        return LogNormal(mu, sd)
    }

    /** Loi de Gumbel : Q(T) = u − α·ln(−ln(1 − 1/T)). */
    data class Gumbel(val u: Double, val alpha: Double, val n: Int) {
        fun reducedVariate(t: Int): Double = -ln(-ln(1.0 - 1.0 / t))
        fun quantile(t: Int): Double = u + alpha * reducedVariate(t)

        /** Écart-type d'échantillonnage du quantile (formule classique de Gumbel). */
        fun standardError(t: Int): Double {
            val y = reducedVariate(t)
            return alpha / sqrt(n.toDouble()) * sqrt(1.1086 + 0.5140 * y + 0.6079 * y * y)
        }
    }

    private const val EULER = 0.5772156649

    /** Ajustement de Gumbel par la méthode des L-moments. */
    fun fitGumbel(values: List<Double>): Gumbel? {
        if (values.size < 5) return null
        val x = values.sorted()
        val n = x.size
        val b0 = x.average()
        var b1 = 0.0
        for (i in x.indices) b1 += i.toDouble() / (n - 1) * x[i]
        b1 /= n
        val l2 = 2 * b1 - b0
        if (abs(l2) < 1e-12) return null
        val alpha = l2 / ln(2.0)
        val u = b0 - EULER * alpha
        return Gumbel(u, alpha, n)
    }

    /** Quantile empirique (interpolation linéaire, type 7) d'une liste triée croissante. */
    fun quantileSorted(sorted: List<Double>, p: Double): Double {
        require(sorted.isNotEmpty())
        if (sorted.size == 1) return sorted[0]
        val h = (sorted.size - 1) * p.coerceIn(0.0, 1.0)
        val lo = h.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (h - lo) * (sorted[hi] - sorted[lo])
    }
}
