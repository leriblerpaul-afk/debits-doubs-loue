package fr.perso.debitsdoubsloue.qualite

/** Synthèses d'une station (calculs purs, testés). */
object Synthese {
    data class ParamYear(val year: Int, val n: Int, val retained: Double?, val classe: Classe?)
    data class ParamRow(
        val param: Param,
        val last: PcValue?,
        val lastClasse: Classe?,
        val years: List<ParamYear>,
        val series: List<PcValue>,
    )
    data class PcSummary(
        val years: List<Int>,
        /** altération → (année → classe la plus défavorable de ses paramètres). */
        val alterations: List<Pair<String, Map<Int, Classe?>>>,
        val params: List<ParamRow>,
    )

    fun pc(values: List<PcValue>, maxYears: Int = 6): PcSummary {
        val years = values.map { it.d.take(4).toInt() }.distinct().sortedDescending().take(maxYears).sorted()
        val byParam = values.groupBy { it.p }
        val rows = SeqEau.params.mapNotNull { p ->
            val vs = byParam[p.code] ?: return@mapNotNull null
            val last = vs.maxByOrNull { it.d }
            val ys = years.map { y ->
                val inYear = vs.filter { it.d.startsWith(y.toString()) }.map { it.v }
                ParamYear(y, inYear.size, if (p.seuilsMin != null) null else SeqEau.retained(p, inYear), SeqEau.classePeriode(p, inYear))
            }
            ParamRow(p, last, last?.let { SeqEau.classe(p, it.v) }, ys, vs)
        }
        val alts = SeqEau.alterations.mapNotNull { a ->
            val ps = rows.filter { it.param.alteration == a && it.param.seuils != null }
            if (ps.isEmpty()) null else a to years.associateWith { y -> Classe.worst(ps.map { r -> r.years.firstOrNull { it.year == y }?.classe }) }
        }
        return PcSummary(years, alts, rows)
    }

    data class BioRow(val date: String, val values: Map<String, Double>)

    /** Indices biologiques par prélèvement (date), les plus récents d'abord. */
    fun bio(values: List<BioValue>): List<BioRow> =
        values.groupBy { it.d }.map { (d, l) -> BioRow(d, l.associate { it.i to it.v }) }.sortedByDescending { it.date }
}
