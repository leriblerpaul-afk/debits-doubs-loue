package fr.perso.debitsdoubsloue.digues.geo

/**
 * Index spatial R-tree « tassé » (Sort-Tile-Recursive), construit d'un bloc puis interrogé.
 * Les rectangles sont rangés dans des tableaux primitifs : pas d'objet par élément.
 */
class RTree private constructor(
    private val ids: LongArray,
    private val box: DoubleArray,          // 4 valeurs par nœud (minX, minY, maxX, maxY)
    private val child: IntArray,           // premier enfant (nœud) ou -1 pour une feuille de données
    private val childCount: IntArray,
    private val leafItem: IntArray,        // indice de l'élément pour les feuilles, sinon -1
    private val root: Int,
) {
    val size: Int get() = ids.size

    fun search(q: BBox, out: MutableList<Long> = ArrayList()): MutableList<Long> {
        if (root < 0) return out
        val stack = IntArray(64 * 16)
        var sp = 0
        stack[sp++] = root
        while (sp > 0) {
            val n = stack[--sp]
            val o = n * 4
            if (box[o] > q.maxX || box[o + 2] < q.minX || box[o + 1] > q.maxY || box[o + 3] < q.minY) continue
            if (leafItem[n] >= 0) { out.add(ids[leafItem[n]]); continue }
            val c = child[n]
            for (k in 0 until childCount[n]) {
                if (sp >= stack.size) break
                stack[sp++] = c + k
            }
        }
        return out
    }

    companion object {
        const val FANOUT = 16

        fun build(ids: LongArray, boxes: Array<BBox>): RTree {
            val n = ids.size
            if (n == 0) return RTree(ids, DoubleArray(0), IntArray(0), IntArray(0), IntArray(0), -1)
            // nombre total de nœuds (majoration)
            // chaque niveau recopie ses nœuds à la suite (enfants contigus) puis ajoute ses parents
            var total = n; var level = n
            while (level > 1) { total += level; level = (level + FANOUT - 1) / FANOUT; total += level }
            val box = DoubleArray(total * 4)
            val child = IntArray(total) { -1 }
            val count = IntArray(total)
            val leaf = IntArray(total) { -1 }
            var next = 0
            var current = IntArray(n) { i ->
                val b = boxes[i]
                val o = next * 4
                box[o] = b.minX; box[o + 1] = b.minY; box[o + 2] = b.maxX; box[o + 3] = b.maxY
                leaf[next] = i
                next++
            }
            while (current.size > 1) {
                // tri STR : tranches verticales triées en x, puis en y dans chaque tranche
                val cx = { k: Int -> box[k * 4] + box[k * 4 + 2] }
                val cy = { k: Int -> box[k * 4 + 1] + box[k * 4 + 3] }
                val sorted = current.sortedBy { cx(it) }
                val groups = (current.size + FANOUT - 1) / FANOUT
                val slices = kotlin.math.ceil(kotlin.math.sqrt(groups.toDouble())).toInt()
                val perSlice = slices * FANOUT
                val ordered = sorted.chunked(perSlice).flatMap { s -> s.sortedBy { cy(it) } }
                // les enfants d'un parent doivent être contigus : on les recopie à la suite
                val parents = ArrayList<Int>()
                ordered.chunked(FANOUT).forEach { chunk ->
                    val first = next
                    for (k in chunk) {
                        val o = next * 4; val s = k * 4
                        box[o] = box[s]; box[o + 1] = box[s + 1]; box[o + 2] = box[s + 2]; box[o + 3] = box[s + 3]
                        child[next] = child[k]; count[next] = count[k]; leaf[next] = leaf[k]
                        next++
                    }
                    if (next + 1 > total) error("dépassement R-tree")
                    val p = next++
                    var a = Double.MAX_VALUE; var b = Double.MAX_VALUE; var c = -Double.MAX_VALUE; var d = -Double.MAX_VALUE
                    for (k in first until first + chunk.size) {
                        a = minOf(a, box[k * 4]); b = minOf(b, box[k * 4 + 1]); c = maxOf(c, box[k * 4 + 2]); d = maxOf(d, box[k * 4 + 3])
                    }
                    box[p * 4] = a; box[p * 4 + 1] = b; box[p * 4 + 2] = c; box[p * 4 + 3] = d
                    child[p] = first; count[p] = chunk.size
                    parents.add(p)
                }
                current = parents.toIntArray()
            }
            return RTree(ids, box, child, count, leaf, current[0])
        }
    }
}
