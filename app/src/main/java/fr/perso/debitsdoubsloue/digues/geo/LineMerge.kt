package fr.perso.debitsdoubsloue.digues.geo

import kotlin.math.hypot

/**
 * Assemble les parties d'une MultiLineString en une seule ligne : les parties sont remises dans
 * l'ordre (de proche en proche) et retournées si besoin, au lieu d'être mises bout à bout telles quelles.
 * Le sens de la plus longue partie est conservé. Les sauts entre parties sont mesurés.
 */
object LineMerge {
    /** [gaps] : longueur (m) de chaque raccord entre deux parties, dans l'ordre de la ligne obtenue. */
    class Result(val xy: DoubleArray, val gaps: List<Double>) {
        fun gapsOver(limit: Double) = gaps.filter { it > limit }
    }

    private fun sx(p: DoubleArray) = p[0]; private fun sy(p: DoubleArray) = p[1]
    private fun ex(p: DoubleArray) = p[p.size - 2]; private fun ey(p: DoubleArray) = p[p.size - 1]

    fun reverse(p: DoubleArray): DoubleArray {
        val out = DoubleArray(p.size)
        var i = 0
        while (i < p.size) { out[p.size - 2 - i] = p[i]; out[p.size - 1 - i] = p[i + 1]; i += 2 }
        return out
    }

    fun merge(parts0: List<DoubleArray>): Result {
        val parts = parts0.filter { it.size >= 4 }
        if (parts.isEmpty()) return Result(parts0.firstOrNull() ?: DoubleArray(0), emptyList())
        if (parts.size == 1) return Result(parts[0], emptyList())
        val rest = parts.toMutableList()
        val first = rest.maxBy { LinearRef.length(it) }
        rest.remove(first)
        // chaîne sous forme de liste de morceaux orientés, gaps aux raccords
        val chain = ArrayDeque<DoubleArray>().apply { add(first) }
        val gaps = ArrayDeque<Double>()
        while (rest.isNotEmpty()) {
            val head = chain.first(); val tail = chain.last()
            var best = -1; var bestD = Double.MAX_VALUE; var atEnd = true; var flip = false
            rest.forEachIndexed { i, p ->
                // ajout en fin : début ou fin de p près de la fin de la chaîne
                val d1 = hypot(sx(p) - ex(tail), sy(p) - ey(tail))
                val d2 = hypot(ex(p) - ex(tail), ey(p) - ey(tail))
                // ajout en tête : fin ou début de p près du début de la chaîne
                val d3 = hypot(ex(p) - sx(head), ey(p) - sy(head))
                val d4 = hypot(sx(p) - sx(head), sy(p) - sy(head))
                listOf(Triple(d1, true, false), Triple(d2, true, true), Triple(d3, false, false), Triple(d4, false, true)).forEach { (d, end, f) ->
                    if (d < bestD) { bestD = d; best = i; atEnd = end; flip = f }
                }
            }
            val p = rest.removeAt(best).let { if (flip) reverse(it) else it }
            if (atEnd) { chain.addLast(p); gaps.addLast(bestD) } else { chain.addFirst(p); gaps.addFirst(bestD) }
        }
        // concaténation, sans doubler le sommet de raccord quand les extrémités coïncident
        val out = ArrayList<Double>()
        chain.forEachIndexed { k, p ->
            val skip = k > 0 && gaps[k - 1] < 1e-6
            var i = if (skip) 2 else 0
            while (i < p.size) { out += p[i]; i++ }
        }
        return Result(out.toDoubleArray(), gaps.toList())
    }
}
