package fr.perso.debitsdoubsloue.ui.nappes

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.data.local.PiezoSeuilsEntity
import fr.perso.debitsdoubsloue.stats.NappeClass
import fr.perso.debitsdoubsloue.stats.PiezoStats
import fr.perso.debitsdoubsloue.ui.charts.LineChart
import fr.perso.debitsdoubsloue.ui.charts.RefLine
import fr.perso.debitsdoubsloue.ui.charts.TimeAxis
import fr.perso.debitsdoubsloue.ui.charts.XY
import fr.perso.debitsdoubsloue.ui.components.KeyValue
import fr.perso.debitsdoubsloue.ui.components.SectionCard
import fr.perso.debitsdoubsloue.ui.components.TableRow
import fr.perso.debitsdoubsloue.ui.components.WaveHeader
import fr.perso.debitsdoubsloue.ui.theme.BigNumberStyle
import fr.perso.debitsdoubsloue.ui.theme.Charte
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.ui.theme.HeaderColors
import fr.perso.debitsdoubsloue.util.CsvExport
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TABS = listOf("Situation", "Chronique", "Statistiques", "Infos")

/** Couleurs des années superposées (distinctes de la palette des classes). */
private val YEAR_COLORS = listOf(Color(0xFF7B1FA2), Color(0xFFC2185B), Color(0xFF6D4C41), Color(0xFF00897B), Color(0xFF546E7A), Color(0xFFEF6C00))

private fun seuilLines(s: PiezoSeuilsEntity?): List<RefLine> = listOfNotNull(
    s?.vigilance?.let { RefLine("Vigilance", it, Color(0xFFE0B000)) },
    s?.alerte?.let { RefLine("Alerte", it, Color(0xFFEF6C00)) },
    s?.alerteRenforcee?.let { RefLine("Alerte renforcée", it, Color(0xFFD32F2F)) },
    s?.crise?.let { RefLine("Crise", it, Color(0xFF7F0000)) },
)

@Composable
fun PiezoScreen(onBack: () -> Unit, vm: PiezoViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val state by vm.state.collectAsStateWithLifecycle()
    val bg = MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxSize().background(bg)) {
        PiezoHeader(vm, state, bg, onBack)
        PrimaryScrollableTabRow(selectedTabIndex = tab, containerColor = bg, edgePadding = 12.dp) {
            TABS.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, style = MaterialTheme.typography.titleSmall) })
            }
        }
        state.loading?.let {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        }
        state.error?.let {
            Text(it, color = EtatColors.Basses, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        when (tab) {
            0 -> SituationTab(vm, state)
            1 -> ChroniqueTab(vm, state)
            2 -> PiezoStatsTab(state)
            else -> PiezoInfoTab(vm)
        }
    }
}

@Composable
private fun PiezoHeader(vm: PiezoViewModel, s: PiezoUiState, bg: Color, onBack: () -> Unit) {
    val snap = s.snapshot
    WaveHeader(background = bg, colors = listOf(HeaderColors.Start, HeaderColors.End), waveHeight = 22.dp) {
        Column(Modifier.statusBarsPadding().padding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 34.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(vm.def.shortName, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(vm.def.group, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.padding(start = 16.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
                val l = snap?.latest
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(l?.depth?.let { Format.height(it) } ?: "—", style = BigNumberStyle, color = Color.White)
                        Text(" m sous le sol", style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(bottom = 4.dp))
                    }
                    Text(
                        (l?.let { "${Format.height(it.level)} m NGF" } ?: "") + (snap?.change7d?.let { " · ${formatChange(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
                Spacer(Modifier.weight(1f))
                snap?.cls?.let { NappePill(it, Modifier.background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(50))) }
            }
            Text(
                snap?.latest?.let { l ->
                    if (l.realtime) "Mesure ${Time.relative(l.epochSec)} · temps réel brut" else "Dernière mesure journalière : ${Time.paris(l.epochSec).format(Time.dayFmt)}"
                } ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.padding(start = 16.dp, top = 4.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------- Situation

@Composable
private fun SituationTab(vm: PiezoViewModel, s: PiezoUiState) {
    val seuils by vm.seuils.collectAsStateWithLifecycle()
    val stats = s.stats
    val today = LocalDate.now(Time.PARIS)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SectionCard("Où en est la nappe ?") {
            val snap = s.snapshot
            if (snap?.cls != null && snap.quantile != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Niveau ", style = MaterialTheme.typography.bodyLarge)
                    NappePill(snap.cls)
                    Text(" pour la saison", style = MaterialTheme.typography.bodyLarge)
                }
                val p = snap.quantile
                Text(
                    when {
                        p < 0.5 -> "Plus bas que ${"%.0f".format(Locale.FRANCE, (1 - p) * 100)} % des années passées à la même date."
                        else -> "Plus haut que ${"%.0f".format(Locale.FRANCE, p * 100)} % des années passées à la même date."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else if (stats == null) {
                Text("La situation s'affiche une fois l'historique téléchargé.", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text("Historique insuffisant à cette date pour situer le niveau (moins de ${PiezoStats.MIN_YEARS} années).", style = MaterialTheme.typography.bodyMedium)
            }
            if (s.comparisons.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Par rapport au ${today.format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE))} de…", style = MaterialTheme.typography.titleSmall)
                s.comparisons.forEach { (y, d) ->
                    val txt = when {
                        d > 0.005 -> "${"%.2f".format(Locale.FRANCE, d)} m plus haut"
                        d < -0.005 -> "${"%.2f".format(Locale.FRANCE, -d)} m plus bas"
                        else -> "au même niveau"
                    }
                    KeyValue("$y" + if (y == stats?.recordMin?.year) " (année du record bas)" else "", txt)
                }
            }
            s.monthlyIps.lastOrNull { it.z != null }?.let { m ->
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Indicateur mensuel (IPS) de ${m.month.format(DateTimeFormatter.ofPattern("MMMM", Locale.FRANCE))} : ", style = MaterialTheme.typography.bodyMedium)
                    m.cls?.let { NappePill(it) }
                }
            }
        }

        SectionCard("Comparaison avec les années passées", subtitle = stats?.let { "Bandes de couleur : ${it.referenceYears} années de mesure (fenêtre de ±${PiezoStats.WINDOW} jours)" }) {
            if (stats == null) {
                Text("Disponible après le téléchargement de l'historique.", style = MaterialTheme.typography.bodyMedium)
            } else {
                val curves = s.selectedYears.sortedDescending().mapIndexed { i, y ->
                    val emph = y == today.year
                    YearCurve(
                        y, PiezoStats.yearCurve(s.daily, y),
                        if (emph) MaterialTheme.colorScheme.onSurface else YEAR_COLORS[i % YEAR_COLORS.size],
                        emphasized = emph,
                    )
                }
                SituationChart(
                    envelope = stats.envelope,
                    curves = curves,
                    thresholds = seuilLines(seuils),
                    todayKey = PiezoStats.dayKey(today),
                )
                Text(
                    "Toucher ou glisser : valeurs de chaque année à cette date.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
                NappeLegend(Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(8.dp))
                Text("Années affichées", style = MaterialTheme.typography.titleSmall)
                val colorOf = curves.associate { it.year to it.color }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.years.forEach { y ->
                        val sel = y in s.selectedYears
                        FilterChip(
                            selected = sel,
                            onClick = { vm.toggleYear(y) },
                            label = { Text(y.toString() + if (y == stats.recordMin?.year) " ▼" else "") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = (colorOf[y] ?: Charte.Canard).copy(alpha = 0.22f),
                            ),
                            leadingIcon = if (sel) {
                                { Box(Modifier.width(10.dp).height(4.dp).background(colorOf[y] ?: Charte.Canard, RoundedCornerShape(2.dp))) }
                            } else null,
                        )
                    }
                }
                Text(
                    "▼ = année du niveau le plus bas jamais mesuré. Les seuils sécheresse se saisissent dans l'onglet Infos.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Text(
            "Classes calculées par l'appli sur le modèle des bulletins de situation du BRGM (quantiles 10, 20, 40, 60, 80, 90 %) ; " +
                "elles peuvent différer légèrement des cartes officielles.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(),
        )
    }
}

// ---------------------------------------------------------------------------------- Chronique

@Composable
private fun ChroniqueTab(vm: PiezoViewModel, s: PiezoUiState) {
    val seuils by vm.seuils.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now(Time.PARIS)
    val points = remember(s.range, s.daily, s.realtime) {
        when (s.range) {
            ChronRange.TR -> s.realtime.map { XY(it.t.toDouble(), it.v) }.ifEmpty {
                s.daily.filter { it.date >= today.minusDays(30) }.map { XY(it.date.toEpochDay() * 86400.0, it.value) }
            }
            ChronRange.Y1 -> s.daily.filter { it.date >= today.minusYears(1) }.map { XY(it.date.toEpochDay() * 86400.0, it.value) }
            ChronRange.Y5 -> s.daily.filter { it.date >= today.minusYears(5) }.map { XY(it.date.toEpochDay() * 86400.0, it.value) }
            ChronRange.ALL -> s.daily.map { XY(it.date.toEpochDay() * 86400.0, it.value) }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChronRange.entries.forEach { r -> FilterChip(selected = s.range == r, onClick = { vm.setRange(r) }, label = { Text(r.label) }) }
        }
        LineChart(
            points = points,
            xAxis = remember(s.range) { TimeAxis(withTime = s.range == ChronRange.TR) },
            yFormatter = Format::height,
            unit = "m NGF",
            refLines = seuilLines(seuils),
            modifier = Modifier.padding(horizontal = 8.dp),
            height = 280.dp,
            description = "Chronique des niveaux de la nappe",
        )
        Text(
            "Toucher ou glisser un doigt : valeur · deux doigts : zoom" + if (s.range == ChronRange.TR && s.realtime.isEmpty()) " · pas de temps réel pour ce piézomètre (niveaux journaliers)" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (points.isNotEmpty()) {
            val mn = points.minBy { it.y }
            val mx = points.maxBy { it.y }
            val fmtX: (Double) -> String = { x -> if (s.range == ChronRange.TR && s.realtime.isNotEmpty()) Time.shortDateTime(x.toLong()) else Time.paris(x.toLong()).format(Time.dayFmt) }
            SectionCard("Sur la période") {
                KeyValue("Minimum", "${Format.height(mn.y)} m NGF · ${fmtX(mn.x)}")
                KeyValue("Maximum", "${Format.height(mx.y)} m NGF · ${fmtX(mx.x)}")
                KeyValue("Battement", "${Format.height(mx.y - mn.y)} m")
                KeyValue("Nombre de mesures", "${points.size}")
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val f = CsvExport.write(
                            context, "${vm.def.bssId}_${s.range.name}.csv",
                            listOf("date", "niveau_m_ngf"),
                            points.asSequence().map { listOf(fmtX(it.x), CsvExport.number(it.y, 3)) },
                        )
                        CsvExport.share(context, f, "${vm.def.shortName} – niveaux ${s.range.label}")
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(),
            ) { Icon(Icons.Outlined.FileDownload, null); Text("  Exporter en CSV") }
        }
    }
}

// ---------------------------------------------------------------------------------- Statistiques

@Composable
private fun PiezoStatsTab(s: PiezoUiState) {
    val st = s.stats
    val today = LocalDate.now(Time.PARIS)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (st == null) {
            Text("Statistiques disponibles après le téléchargement de l'historique.", modifier = Modifier.padding(20.dp))
            return@Column
        }
        SectionCard("Caractéristiques", subtitle = "Années complètes : ${st.period.label}") {
            KeyValue("Chronique", "${st.firstDate?.let { Time.day(LocalDate.parse(it)) }} → ${st.lastDate?.let { Time.day(LocalDate.parse(it)) }}")
            st.mean?.let { KeyValue("Niveau moyen", "${Format.height(it)} m NGF") }
            st.recordMin?.let { KeyValue("Plus bas niveau mesuré", "${Format.height(it.value)} m · ${Time.day(LocalDate.parse(it.date))}", valueColor = NappeColors.classes[0]) }
            st.recordMax?.let { KeyValue("Plus haut niveau mesuré", "${Format.height(it.value)} m · ${Time.day(LocalDate.parse(it.date))}", valueColor = NappeColors.classes[6]) }
            st.meanAnnualAmplitude?.let { KeyValue("Battement annuel moyen", "${Format.height(it)} m") }
        }

        SectionCard("Indicateur mensuel – 24 derniers mois", subtitle = "Niveau moyen du mois comparé au même mois des autres années (IPS)") {
            val rows = s.monthlyIps.chunked(12)
            rows.forEach { row ->
                Text(row.first().month.year.toString() + if (row.last().month.year != row.first().month.year) "–${row.last().month.year}" else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    row.forEach { m ->
                        val c = m.cls
                        Box(
                            Modifier.weight(1f).aspectRatio(0.8f)
                                .background(c?.let { NappeColors.of(it) } ?: MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                m.month.format(DateTimeFormatter.ofPattern("MMMMM", Locale.FRANCE)).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (c == null || c == NappeClass.MOD_BAS || c == NappeClass.NORMAL || c == NappeClass.MOD_HAUT) Color.Black.copy(alpha = 0.7f) else Color.White,
                            )
                        }
                    }
                }
            }
            NappeLegend(Modifier.padding(top = 6.dp))
        }

        SectionCard("Années les plus basses", subtitle = "Minimum annuel (années complètes)") {
            TableRow(listOf("Rang · année", "Minimum (m NGF)", "Date"), header = true, weights = listOf(1.1f, 1.1f, 1f))
            HorizontalDivider()
            val currentMin = s.daily.filter { it.date.year == today.year }.minByOrNull { it.value }
            st.annualMinima.take(10).forEachIndexed { i, y ->
                TableRow(
                    listOf("${i + 1}. ${y.year}", Format.height(y.value), LocalDate.parse(y.date).format(Time.dayShortFmt)),
                    weights = listOf(1.1f, 1.1f, 1f),
                    highlight = y.year == 2003,
                )
            }
            currentMin?.let { c ->
                val rank = st.annualMinima.count { it.value < c.value } + 1
                Text(
                    "${today.year} (en cours) : minimum ${Format.height(c.value)} m le ${c.date.format(Time.dayShortFmt)}, soit le ${rank}${if (rank == 1) "er" else "e"} plus bas sur ${st.annualMinima.size + 1} années.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(24.dp).navigationBarsPadding())
    }
}

// ---------------------------------------------------------------------------------- Infos

@Composable
private fun PiezoInfoTab(vm: PiezoViewModel) {
    val info by vm.info.collectAsStateWithLifecycle()
    val seuils by vm.seuils.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val d = vm.def
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SectionCard("Piézomètre") {
            KeyValue("Commune", d.commune + (d.departement?.let { " ($it)" } ?: ""))
            KeyValue("Code BSS", d.codeBss)
            KeyValue("Identifiant", d.bssId)
            info?.libelle?.let { KeyValue("Ouvrage", it) }
            (info?.nappe ?: d.nappe)?.let { KeyValue("Nappe (masse d'eau)", it) }
            info?.altitude?.toDoubleOrNull()?.let { KeyValue("Altitude du sol", "${Format.height(it)} m NGF") }
            info?.dateDebut?.let { a -> KeyValue("Mesures", "${Time.day(LocalDate.parse(a))} → ${info?.dateFin?.let { Time.day(LocalDate.parse(it)) } ?: "…"}") }
            info?.nbMesures?.let { KeyValue("Nombre de mesures", "$it") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                val lat = info?.latitude; val lon = info?.longitude
                if (lat != null && lon != null) {
                    Button(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(d.shortName)})"))) }
                    }) { Icon(Icons.Outlined.Map, null); Text("  Maps") }
                }
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ades.eaufrance.fr/Fiche/PtEau?Code=${d.bssId}"))) }
                }) { Text("Fiche ADES") }
            }
        }
        SeuilsCard(d.bssId, seuils, vm::saveSeuils)
        Text(
            "Source : ADES (BRGM) via Hub'Eau – API Piézométrie. Application personnelle non officielle.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(20.dp).navigationBarsPadding(),
        )
    }
}

@Composable
private fun SeuilsCard(id: String, current: PiezoSeuilsEntity?, onSave: (PiezoSeuilsEntity) -> Unit) {
    fun str(v: Double?) = v?.let { "%.2f".format(Locale.FRANCE, it) } ?: ""
    fun parse(t: String) = t.trim().replace(" ", "").replace(',', '.').toDoubleOrNull()
    var vig by remember(current) { mutableStateOf(str(current?.vigilance)) }
    var al by remember(current) { mutableStateOf(str(current?.alerte)) }
    var ar by remember(current) { mutableStateOf(str(current?.alerteRenforcee)) }
    var cr by remember(current) { mutableStateOf(str(current?.crise)) }
    var saved by remember { mutableStateOf(false) }
    SectionCard("Seuils sécheresse", subtitle = "Niveaux de l'arrêté cadre départemental (m NGF), affichés sur les graphiques") {
        Text(
            "Ces seuils (vigilance, alerte, alerte renforcée, crise) ne sont pas publiés par une API : " +
                "saisissez-les depuis l'arrêté cadre sécheresse du département si ce piézomètre y figure.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        listOf(
            Triple("Vigilance", vig) { v: String -> vig = v },
            Triple("Alerte", al) { v: String -> al = v },
            Triple("Alerte renforcée", ar) { v: String -> ar = v },
            Triple("Crise", cr) { v: String -> cr = v },
        ).forEach { (label, value, set) ->
            OutlinedTextField(
                value = value, onValueChange = { set(it); saved = false }, singleLine = true,
                label = { Text("$label (m NGF)") },
                isError = value.isNotBlank() && parse(value) == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Button(onClick = {
                onSave(PiezoSeuilsEntity(id, parse(vig), parse(al), parse(ar), parse(cr)))
                saved = true
            }) { Text("Enregistrer les seuils") }
            if (saved) Text("  ✓ enregistrés", color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Start)
        }
    }
}
