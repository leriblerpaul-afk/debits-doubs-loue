package fr.perso.debitsdoubsloue.ui.station

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import fr.perso.debitsdoubsloue.data.HydroRepository
import fr.perso.debitsdoubsloue.ui.charts.LineChart
import fr.perso.debitsdoubsloue.ui.charts.TimeAxis
import fr.perso.debitsdoubsloue.ui.charts.XY
import fr.perso.debitsdoubsloue.ui.components.KeyValue
import fr.perso.debitsdoubsloue.ui.components.SectionCard
import fr.perso.debitsdoubsloue.ui.components.TableRow
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.util.CsvExport
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthLabel = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE)

@Composable
fun HistoryTab(vm: StationViewModel) {
    val s by vm.history.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = s.kind
    val isQ = kind?.isDischarge ?: true
    val fmt: (Double) -> String = if (isQ) Format::discharge else Format::height
    val unit = if (isQ) "m³/s" else "m"
    fun dateLabel(d: LocalDate) = if (kind?.monthly == true) d.format(monthLabel) else Time.day(d)
    var picking by remember { mutableStateOf<Boolean?>(null) } // true = début, false = fin
    val today = LocalDate.now(Time.PARIS)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(vm.elabKinds) { k ->
                    FilterChip(selected = kind == k, onClick = { vm.selectKind(k) }, label = { Text(k.code) })
                }
            }
            if (kind != null) {
                Text(
                    kind.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DateButton("Du", Time.day(s.from.coerceAtLeast(s.bounds?.first ?: s.from)), Modifier.weight(1f)) { picking = true }
                DateButton("Au", Time.day(s.to), Modifier.weight(1f)) { picking = false }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { AssistChip(onClick = { vm.setHistoryRange(today.withDayOfMonth(1), today) }, label = { Text("Ce mois") }) }
                item { AssistChip(onClick = { vm.setHistoryRange(today.withDayOfYear(1), today) }, label = { Text("Cette année") }) }
                item { AssistChip(onClick = { vm.setHistoryRange(today.minusYears(1).withDayOfYear(1), today.minusYears(1).withMonth(12).withDayOfMonth(31)) }, label = { Text("Année ${today.year - 1}") }) }
                item { AssistChip(onClick = { vm.setHistoryRange(today.minusYears(1), today) }, label = { Text("12 derniers mois") }) }
                item { AssistChip(onClick = { vm.setWholeChronicle() }, label = { Text("Toute la chronique") }) }
            }
            if (s.loading != null) {
                Column(Modifier.padding(16.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(s.loading!!, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
            s.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = EtatColors.Basses, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            s.bounds?.let { (a, b) ->
                Text(
                    "Chronique disponible : ${dateLabel(a)} → ${dateLabel(b)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
        }
        item {
            val pts = remember(s.points) { s.points.map { XY(it.day.toEpochDay() * 86400.0, it.v) } }
            LineChart(
                points = pts,
                xAxis = remember { TimeAxis(withTime = false) },
                yFormatter = fmt,
                unit = unit,
                modifier = Modifier.padding(horizontal = 8.dp),
                height = 260.dp,
                description = "Graphique ${kind?.label ?: ""}",
            )
        }
        if (s.points.isNotEmpty()) {
            item {
                val min = s.points.minBy { it.v }
                val max = s.points.maxBy { it.v }
                SectionCard("Synthèse", subtitle = "${dateLabel(s.points.first().day)} → ${dateLabel(s.points.last().day)}") {
                    KeyValue("Moyenne", "${fmt(s.points.map { it.v }.average())} $unit")
                    KeyValue("Minimum", "${fmt(min.v)} $unit · ${dateLabel(min.day)}")
                    KeyValue("Maximum", "${fmt(max.v)} $unit · ${dateLabel(max.day)}")
                    KeyValue("Nombre de valeurs", "${s.points.size}")
                    val validated = s.points.count { it.statut == 16 }
                    KeyValue("Valeurs validées", "${validated * 100 / s.points.size} %")
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val st = vm.station
                            val f = CsvExport.write(
                                context,
                                "${st.codeStation}_${kind?.code}_${s.from}_${s.to}.csv",
                                listOf("date", "${kind?.code}_${if (isQ) "m3s" else "m"}", "statut", "qualification"),
                                s.points.asSequence().map {
                                    listOf(
                                        it.day.toString(),
                                        CsvExport.number(it.v),
                                        HydroRepository.statutLabel(it.statut),
                                        HydroRepository.qualificationLabel(it.qualification),
                                    )
                                },
                            )
                            CsvExport.share(context, f, "${st.label} – ${kind?.label}")
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.FileDownload, null)
                    Text("  Exporter en CSV / partager")
                }
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text("Tableau (le plus récent en premier)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    TableRow(listOf("Date", unit, "Statut", "Qualif."), header = true, weights = listOf(1.2f, 1f, 1f, 0.9f))
                    HorizontalDivider()
                }
            }
            val rows = s.points.asReversed()
            items(rows.size, key = { rows[it].day.toEpochDay() }) { i ->
                val p = rows[i]
                Column(Modifier.padding(horizontal = 20.dp)) {
                    TableRow(
                        listOf(
                            dateLabel(p.day),
                            fmt(p.v),
                            HydroRepository.statutLabel(p.statut),
                            HydroRepository.qualificationLabel(p.qualification),
                        ),
                        weights = listOf(1.2f, 1f, 1f, 0.9f),
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    picking?.let { start ->
        DateDialog(
            initial = if (start) s.from.coerceAtLeast(s.bounds?.first ?: s.from) else s.to,
            minYear = s.bounds?.first?.year ?: 1900,
            onDismiss = { picking = null },
            onPick = { d ->
                picking = null
                if (start) vm.setHistoryRange(d, s.to) else vm.setHistoryRange(s.from.coerceAtLeast(s.bounds?.first ?: s.from), d)
            },
        )
    }
}

@Composable
private fun DateButton(label: String, date: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        Icon(Icons.Outlined.CalendarMonth, null, Modifier.padding(end = 8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(date, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: LocalDate, minYear: Int, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = minYear..LocalDate.now().year,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    ) {
        DatePicker(state = state, showModeToggle = true)
    }
}
