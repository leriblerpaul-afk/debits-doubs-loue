package fr.perso.debitsdoubsloue.ui.qualite

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.qualite.BioIndices
import fr.perso.debitsdoubsloue.qualite.Classe
import fr.perso.debitsdoubsloue.qualite.FishOp
import fr.perso.debitsdoubsloue.qualite.SeqEau
import fr.perso.debitsdoubsloue.qualite.Synthese
import fr.perso.debitsdoubsloue.qualite.TaxaData
import fr.perso.debitsdoubsloue.ui.theme.Charte
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFr = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH)
private fun fmtDate(d: String) = runCatching { LocalDate.parse(d.take(10)).format(dateFr) }.getOrDefault(d)
private fun fmtNum(v: Double): String = when {
    v >= 100 -> "%.0f".format(Locale.FRANCE, v)
    v >= 10 -> "%.1f".format(Locale.FRANCE, v)
    v >= 1 -> "%.2f".format(Locale.FRANCE, v)
    else -> "%.3f".format(Locale.FRANCE, v).trimEnd('0').trimEnd(',')
}
private fun Classe.color() = Color(argb)
private fun Classe.onColor() = if (darkText) Color.Black else Color.White
private val shortLabel = mapOf(Classe.TRES_BON to "TB", Classe.BON to "B", Classe.MOYEN to "Moy", Classe.MEDIOCRE to "Méd", Classe.MAUVAIS to "Mauv")

/** Pastille de classe colorée. */
@Composable
fun ClassChip(c: Classe?, text: String? = null, modifier: Modifier = Modifier) {
    if (c == null) { Text(text ?: "—", modifier = modifier, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    Text(
        text ?: c.label, color = c.onColor(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = modifier.background(c.color(), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualiteStationScreen(onBack: () -> Unit, vm: QualiteStationViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s = ui.station
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(s?.nom ?: "Station", maxLines = 1, style = MaterialTheme.typography.titleMedium)
                        Text(listOfNotNull(s?.r, s?.cm).joinToString(" · "), maxLines = 1, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                actions = { IconButton(onClick = { vm.refresh() }) { Icon(Icons.Outlined.Refresh, "Actualiser") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (s == null) return@Column
            val tabs = QTab.entries
            PrimaryTabRow(selectedTabIndex = tabs.indexOf(ui.tab), containerColor = MaterialTheme.colorScheme.background) {
                tabs.forEach { t ->
                    val has = when (t) { QTab.PC -> s.pc != null; QTab.BIO -> s.bio != null; QTab.FISH -> s.fish != null }
                    Tab(selected = ui.tab == t, enabled = has, onClick = { vm.setTab(t) }, text = {
                        Text(t.label, color = if (has) Color.Unspecified else MaterialTheme.colorScheme.outline, maxLines = 1)
                    })
                }
            }
            if (ui.tab in ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.error?.let { Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = Color(0xFFC62828)) }
            when (ui.tab) {
                QTab.PC -> PcTab(ui, vm)
                QTab.BIO -> BioTab(ui, vm)
                QTab.FISH -> FishTab(ui, vm)
            }
        }
    }
}

@Composable
private fun Explain(t: String) = Card(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
) { Text(t, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
private fun Title(t: String) = Text(t, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)

@Composable
private fun Empty(loading: Boolean, what: String) = Text(
    if (loading) "Chargement des $what…" else "Pas de $what récentes pour cette station.",
    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
)

// ------------------------------------------------------------------ physico-chimie

@Composable
private fun PcTab(ui: QStationUi, vm: QualiteStationViewModel) {
    val pc = ui.pc
    if (pc == null || pc.params.isEmpty()) { Empty(QTab.PC in ui.loading, "analyses"); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Explain("Qualité de l'eau évaluée avec la grille SEQ-Eau v2 : 5 classes, du bleu (très bon) au rouge (mauvais). Chaque case donne la classe de l'année pour une famille de paramètres (« altération »), la plus défavorable de ses paramètres.")
            Title("Synthèse par année")
            AlterationTable(pc)
            Legend()
            Title("Paramètres")
            Text("Touchez un paramètre pour voir toutes ses mesures.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(pc.params, key = { it.param.code }) { r -> ParamCard(r, pc.years, ui.expanded == r.param.code) { vm.toggle(r.param.code) } }
        item { Text(SeqEau.SOURCE, Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun AlterationTable(pc: Synthese.PcSummary) {
    // libellés fixes à gauche ; seules les années défilent, calées sur les plus récentes
    val scroll = rememberScrollState(Int.MAX_VALUE)
    Row(Modifier.padding(horizontal = 12.dp)) {
        Column(Modifier.width(124.dp)) {
            Spacer(Modifier.height(20.dp))
            pc.alterations.forEach { (a, _) ->
                Box(Modifier.height(32.dp), contentAlignment = Alignment.CenterStart) {
                    Text(a, style = MaterialTheme.typography.bodySmall, maxLines = 2, lineHeight = 14.sp)
                }
            }
        }
        Column(Modifier.horizontalScroll(scroll)) {
            Row(Modifier.height(20.dp)) {
                pc.years.forEach { y -> Text("$y", Modifier.width(44.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
            }
            pc.alterations.forEach { (_, byYear) ->
                Row(Modifier.height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    pc.years.forEach { y ->
                        val c = byYear[y]
                        Box(
                            Modifier.width(44.dp).height(28.dp).padding(horizontal = 1.dp)
                                .background(c?.color() ?: MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text(c?.let { shortLabel[it] } ?: "–", color = c?.onColor() ?: MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend() {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Classe.entries.forEach { ClassChip(it) }
    }
}

@Composable
private fun ParamCard(r: Synthese.ParamRow, years: List<Int>, expanded: Boolean, onClick: () -> Unit) {
    val p = r.param
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.nom, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    r.last?.let { l ->
                        Text(
                            "Dernière mesure : ${if (l.lt) "< " else ""}${fmtNum(l.v)} ${p.unite} · ${fmtDate(l.d)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                ClassChip(r.lastClasse, r.lastClasse?.label ?: if (p.seuils == null) "sans classe" else null)
            }
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                r.years.forEach { y ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                        Text("${y.year}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(
                            Modifier.fillMaxWidth().height(22.dp).background(y.classe?.color() ?: MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(y.retained?.let { fmtNum(it) } ?: if (y.n == 0) "–" else "${y.n} m.", color = y.classe?.onColor() ?: MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (expanded) {
                ParamChart(r, Modifier.fillMaxWidth().height(160.dp).padding(top = 10.dp))
                Text(
                    buildString {
                        append("${r.series.size} mesures depuis ${years.firstOrNull() ?: ""}.")
                        p.seuils?.let { s -> append(" Limites de classes : ${s.joinToString(" / ") { fmtNum(it) }} ${p.unite}") }
                        p.seuilsMin?.let { s -> append(" (côté acide : ${s.joinToString(" / ") { fmtNum(it) }})") }
                        if (p.decroissant) append(" (plus la valeur est basse, moins c'est bon)")
                        p.note?.let { append(" — $it") }
                        append(". Les valeurs « < » sont sous le seuil de quantification du laboratoire.")
                    },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** Mesures dans le temps, sur fond des bandes de classes. */
@Composable
private fun ParamChart(r: Synthese.ParamRow, modifier: Modifier) {
    val pts = r.series.mapNotNull { v -> runCatching { LocalDate.parse(v.d).toEpochDay().toDouble() to v.v }.getOrNull() }
    if (pts.size < 2) return
    val p = r.param
    val line = MaterialTheme.colorScheme.onSurface
    val x0 = pts.minOf { it.first }; val x1 = pts.maxOf { it.first }
    var yMin = pts.minOf { it.second }; var yMax = pts.maxOf { it.second }
    p.seuils?.let { s -> if (!p.decroissant) yMax = maxOf(yMax, s[1]) else yMin = minOf(yMin, s[1]) }
    if (p.seuilsMin != null) { yMin = minOf(yMin, 6.0); yMax = maxOf(yMax, 8.5) }
    if (yMax - yMin < 1e-9) yMax = yMin + 1
    val pad = (yMax - yMin) * 0.08; yMin = maxOf(0.0, yMin - pad); yMax += pad
    val axis = MaterialTheme.typography.labelSmall
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier) {
        Row(Modifier.weight(1f)) {
            // graduations : haut et bas de l'échelle
            Column(Modifier.fillMaxHeight().padding(end = 4.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                Text(fmtNum(yMax), style = axis, color = axisColor)
                Text(fmtNum((yMin + yMax) / 2), style = axis, color = axisColor)
                Text(fmtNum(yMin), style = axis, color = axisColor)
            }
            ChartCanvas(pts, p, line, x0, x1, yMin, yMax, Modifier.weight(1f).fillMaxHeight())
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(LocalDate.ofEpochDay(x0.toLong()).year.toString(), style = axis, color = axisColor)
            Spacer(Modifier.weight(1f))
            Text(p.unite, style = axis, color = axisColor)
            Spacer(Modifier.weight(1f))
            Text(LocalDate.ofEpochDay(x1.toLong()).year.toString(), style = axis, color = axisColor)
        }
    }
}

@Composable
private fun ChartCanvas(
    pts: List<Pair<Double, Double>>, p: fr.perso.debitsdoubsloue.qualite.Param, line: Color,
    x0: Double, x1: Double, yMin: Double, yMax: Double, modifier: Modifier,
) {
    Canvas(modifier) {
        fun x(v: Double) = ((v - x0) / (x1 - x0).coerceAtLeast(1.0) * size.width).toFloat()
        fun y(v: Double) = (size.height - (v - yMin) / (yMax - yMin) * size.height).toFloat()
        // bandes de classes
        p.seuils?.let { s ->
            val bounds = if (p.decroissant) listOf(Double.MAX_VALUE) + s.toList() + listOf(-Double.MAX_VALUE) else listOf(-Double.MAX_VALUE) + s.toList() + listOf(Double.MAX_VALUE)
            for (k in 0 until 5) {
                val a = bounds[k].coerceIn(yMin, yMax); val b = bounds[k + 1].coerceIn(yMin, yMax)
                val top = y(maxOf(a, b)); val bot = y(minOf(a, b))
                if (bot - top > 0.5f) drawRect(Color(Classe.entries[k].argb).copy(alpha = 0.22f), Offset(0f, top), Size(size.width, bot - top))
            }
        }
        val path = Path()
        pts.sortedBy { it.first }.forEachIndexed { i, (a, b) -> if (i == 0) path.moveTo(x(a), y(b)) else path.lineTo(x(a), y(b)) }
        drawPath(path, line.copy(alpha = 0.6f), style = Stroke(1.5f * density))
        pts.forEach { (a, b) -> drawCircle(line, 2.4f * density, Offset(x(a), y(b))) }
    }
}

// ------------------------------------------------------------------ invertébrés

@Composable
private fun BioTab(ui: QStationUi, vm: QualiteStationViewModel) {
    val rows = ui.bio
    if (rows.isNullOrEmpty()) { Empty(QTab.BIO in ui.loading, "indices biologiques"); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Explain("Les petites bêtes de la rivière (larves d'insectes, gammares, mollusques…) révèlent la qualité du milieu sur plusieurs mois. I2M2 : indice actuel (0 à 1) ; IBGN : indice historique (sur 20). IBD : algues diatomées. IBMR : plantes aquatiques (niveau d'enrichissement).")
            Title("Indices par prélèvement")
            BioTable(rows)
            Text(BioIndices.all.joinToString("\n") { "${it.court} : ${it.note}" }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val dates = rows.filter { r -> r.values.keys.any { it == BioIndices.I2M2.code || it == BioIndices.IBGN.code } }.map { it.date }
            if (dates.isNotEmpty()) {
                Title("Macroinvertébrés inventoriés")
                Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dates.forEach { d -> FilterChip(selected = ui.bioDate == d, onClick = { vm.selectBioDate(d) }, label = { Text(fmtDate(d)) }) }
                }
            }
        }
        taxaItems(ui.taxa, ui.taxaLoading, grouped = true)
    }
}

@Composable
private fun BioTable(rows: List<Synthese.BioRow>) {
    val cols = BioIndices.all.filter { i -> rows.any { i.code in it.values } }
    Column(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState())) {
        Row {
            Text("Date", Modifier.width(96.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            cols.forEach { Text(it.court, Modifier.width(86.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
        }
        rows.take(15).forEach { r ->
            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(fmtDate(r.date), Modifier.width(96.dp), style = MaterialTheme.typography.bodySmall)
                cols.forEach { i ->
                    val v = r.values[i.code]
                    val c = v?.let { BioIndices.classe(i.code, it) }
                    Box(Modifier.width(86.dp).height(30.dp).padding(horizontal = 2.dp).background(c?.color() ?: MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                        Text(
                            v?.let { (if (i.code == BioIndices.I2M2.code) "%.3f" else "%.1f").format(Locale.FRANCE, it) } ?: "–",
                            color = c?.onColor() ?: MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { Classe.entries.forEach { ClassChip(it) } }
}

/** Tableau d'espèces : nom, groupe, effectif, barre proportionnelle. */
private fun androidx.compose.foundation.lazy.LazyListScope.taxaItems(t: TaxaData?, loading: Boolean, grouped: Boolean) {
    if (t == null) {
        item { Text(if (loading) "Chargement de l'inventaire…" else "Inventaire indisponible.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall) }
        return
    }
    val total = t.taxa.sumOf { it.n }
    val max = t.taxa.maxOfOrNull { it.n } ?: 1.0
    item {
        Text(
            "${t.taxa.size} ${if (grouped) "taxons" else "espèces"} · ${"%.0f".format(total)} individus" +
                if (grouped) " · ${t.taxa.mapNotNull { it.groupe }.distinct().size} groupes" else "",
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        )
        Row(Modifier.padding(horizontal = 16.dp)) {
            Text(if (grouped) "Taxon" else "Espèce", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Effectif", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    items(t.taxa, key = { "tx" + it.nom }) { x ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(x.nom, style = MaterialTheme.typography.bodyMedium)
                (x.latin ?: x.groupe)?.let { Text(it, style = MaterialTheme.typography.labelSmall, fontStyle = if (x.latin != null) FontStyle.Italic else FontStyle.Normal, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Box(Modifier.width(90.dp).height(8.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(4.dp))) {
                Box(Modifier.fillMaxWidth((x.n / max).toFloat().coerceIn(0.02f, 1f)).height(8.dp).background(Charte.Canard, RoundedCornerShape(4.dp)))
            }
            Text("%.0f".format(x.n), Modifier.width(52.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
    item { Spacer(Modifier.height(24.dp)) }
}

// ------------------------------------------------------------------ poissons

@Composable
private fun FishTab(ui: QStationUi, vm: QualiteStationViewModel) {
    val ops = ui.fish
    if (ops.isNullOrEmpty()) { Empty(QTab.FISH in ui.loading, "pêches"); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Explain("Indice Poisson Rivière (IPR) : compare les poissons pêchés à ceux qu'on devrait trouver dans un cours d'eau de ce type en bon état. Plus la note est basse, meilleur est l'état. Classe calculée par l'OFB.")
            Title("Pêches électriques")
            ops.sortedByDescending { it.d }.forEach { op -> FishRow(op, op == ui.fishOp) { vm.selectFishOp(op) } }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { Classe.entries.forEach { ClassChip(it) } }
            ui.fishOp?.let { Title("Espèces pêchées le ${fmtDate(it.d)}") }
        }
        taxaItems(ui.species, ui.speciesLoading, grouped = false)
    }
}

@Composable
private fun FishRow(op: FishOp, selected: Boolean, onClick: () -> Unit) {
    val c = BioIndices.classeIpr(op.cls)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
            .border(if (selected) 2.dp else 0.dp, if (selected) Charte.Canard else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(fmtDate(op.d), style = MaterialTheme.typography.bodyMedium)
            op.methode?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(op.ipr?.let { "IPR %.1f".format(Locale.FRANCE, it) } ?: "IPR –", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        ClassChip(c, modifier = Modifier.width(96.dp))
    }
}
