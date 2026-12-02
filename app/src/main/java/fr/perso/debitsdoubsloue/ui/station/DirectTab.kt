package fr.perso.debitsdoubsloue.ui.station

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.perso.debitsdoubsloue.ui.charts.LineChart
import fr.perso.debitsdoubsloue.ui.charts.RefLine
import fr.perso.debitsdoubsloue.ui.charts.TimeAxis
import fr.perso.debitsdoubsloue.ui.charts.XY
import fr.perso.debitsdoubsloue.ui.components.KeyValue
import fr.perso.debitsdoubsloue.ui.components.SectionCard
import fr.perso.debitsdoubsloue.ui.theme.Charte
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.util.CsvExport
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import kotlinx.coroutines.launch

@Composable
fun DirectTab(vm: StationViewModel) {
    val s by vm.direct.collectAsStateWithLifecycle()
    val statsState by vm.stats.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isQ = s.grandeur == "Q"
    val fmt: (Double) -> String = if (isQ) Format::discharge else Format::height
    val unit = if (isQ) "m³/s" else "m"
    var shown by remember { mutableStateOf(setOf<String>()) }
    val ref = remember(statsState) { vm.refValues() }
    val candidates = if (!isQ) emptyList() else listOfNotNull(
        ref.module?.let { RefLine("Module", it, Charte.Vert) },
        ref.qmna5?.let { RefLine("QMNA5", it, EtatColors.Critique) },
        ref.q2?.let { RefLine("Crue 2 ans", it, Charte.Canard) },
        ref.q5?.let { RefLine("Crue 5 ans", it, EtatColors.Crue) },
        ref.q10?.let { RefLine("Crue 10 ans", it, Charte.Marine) },
    )

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (vm.station.hasDischarge) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                listOf("Q" to "Débit", "H" to "Hauteur").forEachIndexed { i, (g, l) ->
                    SegmentedButton(
                        selected = s.grandeur == g,
                        onClick = { vm.setDirectGrandeur(g) },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(l) }
                }
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DirectRange.entries.forEach { r ->
                FilterChip(selected = s.range == r, onClick = { vm.setDirectRange(r) }, label = { Text(r.label) })
            }
        }
        if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        else Spacer(Modifier.height(12.dp))

        val points = remember(s.points) { s.points.map { XY(it.t.toDouble(), it.v) } }
        LineChart(
            points = points,
            xAxis = remember { TimeAxis(withTime = true) },
            yFormatter = fmt,
            unit = unit,
            refLines = candidates.filter { it.label in shown },
            modifier = Modifier.padding(horizontal = 8.dp),
            height = 280.dp,
            description = "Graphique ${if (isQ) "des débits" else "des hauteurs"} ${s.range.label}",
        )
        Text(
            "Toucher ou glisser un doigt : valeur · deux doigts : zoom",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (candidates.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                candidates.forEach { c ->
                    FilterChip(
                        selected = c.label in shown,
                        onClick = { shown = if (c.label in shown) shown - c.label else shown + c.label },
                        label = { Text(c.label) },
                    )
                }
            }
        } else if (isQ) {
            Text(
                "Lignes de référence disponibles après le calcul des statistiques (onglet Statistiques).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        s.error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = EtatColors.Basses, modifier = Modifier.padding(horizontal = 20.dp))
        }

        if (s.points.isNotEmpty()) {
            val min = s.points.minBy { it.v }
            val max = s.points.maxBy { it.v }
            val last = s.points.last()
            SectionCard("Sur la période") {
                KeyValue("Dernière valeur", "${fmt(last.v)} $unit · ${Time.shortDateTime(last.t)}")
                KeyValue("Minimum", "${fmt(min.v)} $unit · ${Time.shortDateTime(min.t)}")
                KeyValue("Maximum", "${fmt(max.v)} $unit · ${Time.shortDateTime(max.t)}")
                KeyValue("Moyenne", "${fmt(s.points.map { it.v }.average())} $unit")
                KeyValue("Nombre de mesures", "${s.points.size}")
            }
        }
        s.archiveSince?.let {
            Text(
                "Archive locale depuis le ${Time.dateTime(it)}. Hub'Eau ne conserve que 30 jours de temps réel : " +
                    "l'appli archive les mesures toutes les heures pour construire sa propre chronique.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    val st = vm.station
                    val f = CsvExport.write(
                        context,
                        "${st.codeStation}_${s.grandeur}_${s.range.name}.csv",
                        listOf("date_heure_paris", if (isQ) "debit_m3s" else "hauteur_m"),
                        s.points.asSequence().map { listOf(Time.dateTime(it.t), CsvExport.number(it.v)) },
                    )
                    CsvExport.share(context, f, "${st.label} – ${if (isQ) "débits" else "hauteurs"} ${s.range.label}")
                }
            },
            enabled = s.points.isNotEmpty(),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(),
        ) {
            Icon(Icons.Outlined.FileDownload, null)
            Text("  Exporter en CSV")
        }
        Spacer(Modifier.height(16.dp))
    }
}
