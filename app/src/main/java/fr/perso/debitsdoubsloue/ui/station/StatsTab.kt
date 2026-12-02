package fr.perso.debitsdoubsloue.ui.station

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.perso.debitsdoubsloue.data.StationStats
import fr.perso.debitsdoubsloue.data.local.OfficialEntity
import fr.perso.debitsdoubsloue.stats.DischargeStats
import fr.perso.debitsdoubsloue.stats.DurationStats
import fr.perso.debitsdoubsloue.stats.FloodStats
import fr.perso.debitsdoubsloue.stats.HeightStats
import fr.perso.debitsdoubsloue.stats.HydroStats
import fr.perso.debitsdoubsloue.stats.ReturnValue
import fr.perso.debitsdoubsloue.ui.charts.BarChart
import fr.perso.debitsdoubsloue.ui.charts.LineChart
import fr.perso.debitsdoubsloue.ui.charts.LinearAxis
import fr.perso.debitsdoubsloue.ui.charts.XY
import fr.perso.debitsdoubsloue.ui.components.KeyValue
import fr.perso.debitsdoubsloue.ui.components.SectionCard
import fr.perso.debitsdoubsloue.ui.components.StatePill
import fr.perso.debitsdoubsloue.ui.components.TableRow
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import java.time.LocalDate
import java.util.Locale

private val MONTHS = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")

private fun pct(x: Double) = "%.0f %%".format(Locale.FRANCE, x * 100)
private fun q(v: Double?) = v?.let { Format.discharge(it) } ?: "—"

@Composable
fun StatsTab(vm: StationViewModel) {
    val s by vm.stats.collectAsStateWithLifecycle()
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    var editOfficial by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        s.loading?.let {
            Column(Modifier.padding(16.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                Text(
                    "La première fois, toute la chronique (jusqu'à un siècle de données) est téléchargée : comptez de quelques secondes à une minute.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        s.error?.let {
            Column(Modifier.padding(16.dp)) {
                Text(it, color = EtatColors.Critique, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { vm.loadStats() }, modifier = Modifier.padding(top = 8.dp)) { Text("Réessayer") }
            }
        }
        when (val st = s.stats) {
            is StationStats.Discharge -> DischargeContent(vm, st.stats, s, snap?.q?.v, snap?.state)
            is StationStats.Height -> HeightContent(st.stats)
            null -> {}
        }
        s.stats?.let { st ->
            Text(
                "Statistiques calculées par l'appli à partir des données Hub'Eau le ${Time.dateTime(st.computedAt / 1000)} ; " +
                    "elles peuvent différer légèrement des valeurs officielles de l'Hydroportail. Recalcul automatique chaque mois.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            Row(
                Modifier.padding(horizontal = 16.dp).navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { vm.loadStats(force = true) }, enabled = s.loading == null) {
                    Icon(Icons.Outlined.Refresh, null); Text("  Recalculer")
                }
                if (vm.station.hasDischarge) {
                    OutlinedButton(onClick = { editOfficial = true }) {
                        Icon(Icons.Outlined.EditNote, null); Text("  Valeurs officielles")
                    }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }

    if (editOfficial) {
        OfficialDialog(
            initial = s.official ?: OfficialEntity(vm.station.codeStation),
            onDismiss = { editOfficial = false },
            onSave = { vm.saveOfficial(it); editOfficial = false },
        )
    }
}

@Composable
private fun DischargeContent(
    vm: StationViewModel,
    d: DischargeStats,
    s: StatsState,
    current: Double?,
    state: fr.perso.debitsdoubsloue.stats.FlowState?,
) {
    val o = s.official
    val hasOfficial = o != null && listOf(o.module, o.qmna5, o.q2, o.q5, o.q10, o.q20, o.q50).any { it != null }

    SectionCard("Situation actuelle") {
        if (current == null) {
            Text("Pas de mesure de débit récente.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Row {
                Text(
                    "${Format.discharge(current)} m³/s",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                state?.let { StatePill(it) }
            }
            s.situation?.let { sit ->
                Spacer(Modifier.height(6.dp))
                Text("Ce débit est dépassé ${pct(sit.exceedanceGlobal)} du temps.", style = MaterialTheme.typography.bodyLarge)
                sit.exceedanceSeason?.let {
                    Text(
                        "À cette saison (±15 jours autour du ${LocalDate.now(Time.PARIS).format(Time.dayShortFmt)}), il est dépassé ${pct(it)} du temps.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                sit.ratioToModule?.let {
                    Text(
                        "Soit ${"%.2f".format(Locale.FRANCE, it).trimEnd('0').trimEnd(',')} × le module.",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
    }

    SectionCard("Valeurs caractéristiques", subtitle = "Années complètes : ${d.period.label}") {
        val cols = if (hasOfficial) listOf("", "Calculé", "Officiel") else listOf("", "m³/s")
        TableRow(cols, header = true)
        HorizontalDivider()
        fun row(name: String, calc: Double?, off: Double? = null) =
            if (hasOfficial) listOf(name, q(calc), q(off)) else listOf(name, q(calc))
        TableRow(row("Module (moyen interannuel)", d.module, o?.module))
        d.lowFlow?.let { lf ->
            TableRow(row("QMNA2 (médian)", lf.qmna2))
            TableRow(row("QMNA5 (quinquennal sec)", lf.qmna5, o?.qmna5))
            lf.vcn3.forEach { TableRow(row("VCN3 – ${it.period} ans", it.value)) }
            lf.vcn10.forEach { TableRow(row("VCN10 – ${it.period} ans", it.value)) }
        }
        d.lowFlow?.let {
            Text(
                "Étiage : QMNA ajusté par une loi log-normale (Galton) sur ${it.period.label}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }

    FloodCard(d.floodDaily, d.floodInstant, o, hasOfficial)

    SectionCard("Débits mensuels moyens", subtitle = "Moyennes interannuelles (m³/s) – mois en cours en couleur") {
        BarChart(
            values = d.monthlyMeans,
            labels = MONTHS,
            valueFormatter = { Format.discharge(it) },
            highlight = LocalDate.now(Time.PARIS).monthValue - 1,
            description = "Débits mensuels moyens interannuels",
        )
    }

    d.duration?.let { DurationCard(it, "Débits classés", "m³/s", Format::discharge, current) }
}

@Composable
private fun FloodCard(daily: FloodStats?, inst: FloodStats?, o: OfficialEntity?, hasOfficial: Boolean) {
    if (daily == null && inst == null) return
    val period = (inst ?: daily)!!.period
    SectionCard("Crues", subtitle = "Ajustement de Gumbel (L-moments), intervalle de confiance à 95 % · ${period.label}") {
        val header = buildList {
            add("Période de retour")
            if (inst != null && inst.quantiles.isNotEmpty()) add("Instantané")
            if (daily != null && daily.quantiles.isNotEmpty()) add("Journalier")
            if (hasOfficial) add("Officiel")
        }
        TableRow(header, header = true)
        HorizontalDivider()
        var anyExtrapolated = false
        HydroStats.RETURN_PERIODS.forEach { t ->
            val i = inst?.quantiles?.firstOrNull { it.period == t }
            val j = daily?.quantiles?.firstOrNull { it.period == t }
            val off = when (t) { 2 -> o?.q2; 5 -> o?.q5; 10 -> o?.q10; 20 -> o?.q20; 50 -> o?.q50; else -> null }
            if ((i?.extrapolated == true) || (j?.extrapolated == true)) anyExtrapolated = true
            val cells = buildList {
                add("${t} ans" + if (i?.extrapolated == true || j?.extrapolated == true) " ⚠" else "")
                if (inst != null && inst.quantiles.isNotEmpty()) add(fmtReturn(i))
                if (daily != null && daily.quantiles.isNotEmpty()) add(fmtReturn(j))
                if (hasOfficial) add(q(off))
            }
            TableRow(cells)
        }
        if (anyExtrapolated) {
            Text(
                "⚠ Extrapolation : période de retour supérieure à deux fois la longueur de la chronique.",
                style = MaterialTheme.typography.bodySmall,
                color = EtatColors.Basses,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        val maxInst = inst?.annualMax?.maxByOrNull { it.value }
        val maxDay = daily?.annualMax?.maxByOrNull { it.value }
        Spacer(Modifier.height(6.dp))
        maxInst?.let { KeyValue("Plus fort maximum annuel instantané", "${q(it.value)} m³/s (${it.key})") }
        maxDay?.let { KeyValue("Plus fort débit journalier", "${q(it.value)} m³/s (${it.key})") }
    }
}

private fun fmtReturn(r: ReturnValue?): String {
    if (r == null) return "—"
    val ic = if (r.low != null && r.high != null) "\n[${Format.discharge(r.low)} – ${Format.discharge(r.high)}]" else ""
    return Format.discharge(r.value) + ic
}

@Composable
private fun DurationCard(d: DurationStats, title: String, unit: String, fmt: (Double) -> String, current: Double?) {
    SectionCard(title, subtitle = "Valeur dépassée x % du temps · ${d.count} valeurs journalières") {
        TableRow(listOf("Dépassé", unit), header = true)
        HorizontalDivider()
        d.table.forEach { (p, v) ->
            TableRow(listOf(if (p == 50) "50 % (médiane)" else "$p % du temps", fmt(v)))
        }
        Spacer(Modifier.height(8.dp))
        LineChart(
            points = d.curve.map { XY(it.first, it.second) },
            xAxis = LinearAxis(label = { "${it.toInt()} %" }, tooltipLabel = { "dépassé ${it.toInt()} % du temps" }),
            yFormatter = fmt,
            unit = unit,
            logY = true,
            zoomable = false,
            height = 220.dp,
            refLines = listOfNotNull(current?.let { fr.perso.debitsdoubsloue.ui.charts.RefLine("Actuel", it, EtatColors.Crue) }),
            description = "Courbe des valeurs classées",
        )
    }
}

@Composable
private fun HeightContent(h: HeightStats) {
    SectionCard("Hauteurs", subtitle = "Station de hauteur – pas de débit mesuré") {
        if (h.maxValue == null) {
            Text("Aucune donnée de hauteur élaborée disponible pour cette station.", style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        KeyValue("Chronique", "${h.firstDate?.let { Time.day(LocalDate.parse(it)) }} → ${h.lastDate?.let { Time.day(LocalDate.parse(it)) }}")
        KeyValue("Années complètes", h.period.label)
        KeyValue("Plus haute valeur", "${Format.heightWithUnit(h.maxValue)} (${h.maxDate?.let { Time.day(LocalDate.parse(it)) }})")
        h.meanAnnualMax?.let { KeyValue("Moyenne des maxima annuels", Format.heightWithUnit(it)) }
    }
    if (h.annualMax.isNotEmpty()) {
        SectionCard("Maxima annuels (HIXnJ)") {
            LineChart(
                points = h.annualMax.map { XY(it.key.toDouble(), it.value) },
                xAxis = LinearAxis(label = { it.toInt().toString() }),
                yFormatter = Format::height,
                unit = "m",
                height = 200.dp,
                description = "Maxima annuels de hauteur",
            )
        }
    }
    h.duration?.let { DurationCard(it, "Hauteurs classées (max journaliers)", "m", Format::height, null) }
}

@Composable
private fun OfficialDialog(initial: OfficialEntity, onDismiss: () -> Unit, onSave: (OfficialEntity) -> Unit) {
    fun str(v: Double?) = v?.let { Format.discharge(it).replace(" ", "") } ?: ""
    var module by remember { mutableStateOf(str(initial.module)) }
    var qmna5 by remember { mutableStateOf(str(initial.qmna5)) }
    var q2 by remember { mutableStateOf(str(initial.q2)) }
    var q5 by remember { mutableStateOf(str(initial.q5)) }
    var q10 by remember { mutableStateOf(str(initial.q10)) }
    var q20 by remember { mutableStateOf(str(initial.q20)) }
    var q50 by remember { mutableStateOf(str(initial.q50)) }
    fun parse(t: String) = t.trim().replace(" ", "").replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Valeurs officielles (m³/s)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Saisissez les valeurs de l'Hydroportail. Elles seront utilisées en priorité pour les pastilles et les lignes de référence. Laissez vide pour ignorer.",
                    style = MaterialTheme.typography.bodySmall,
                )
                listOf(
                    Triple("Module", module) { v: String -> module = v },
                    Triple("QMNA5", qmna5) { v: String -> qmna5 = v },
                    Triple("Crue 2 ans (Q2)", q2) { v: String -> q2 = v },
                    Triple("Crue 5 ans (Q5)", q5) { v: String -> q5 = v },
                    Triple("Crue 10 ans (Q10)", q10) { v: String -> q10 = v },
                    Triple("Crue 20 ans (Q20)", q20) { v: String -> q20 = v },
                    Triple("Crue 50 ans (Q50)", q50) { v: String -> q50 = v },
                ).forEach { (label, value, set) ->
                    OutlinedTextField(
                        value = value,
                        onValueChange = set,
                        label = { Text(label) },
                        singleLine = true,
                        isError = value.isNotBlank() && parse(value) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    initial.copy(
                        module = parse(module), qmna5 = parse(qmna5), q2 = parse(q2), q5 = parse(q5),
                        q10 = parse(q10), q20 = parse(q20), q50 = parse(q50),
                    ),
                )
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
