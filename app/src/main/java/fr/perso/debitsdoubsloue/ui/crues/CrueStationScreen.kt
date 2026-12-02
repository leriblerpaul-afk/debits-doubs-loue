package fr.perso.debitsdoubsloue.ui.crues

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.ui.charts.ForecastSeries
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
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import fr.perso.debitsdoubsloue.vigicrues.VigiLevel
import fr.perso.debitsdoubsloue.work.Notifier

private val FLOOD_COLORS = listOf(Color(0xFF6A2C91), Color(0xFF8E24AA), Color(0xFFAB47BC), Color(0xFF7E57C2))

@Composable
fun CrueStationScreen(onBack: () -> Unit, vm: CrueStationViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val rules by vm.rules.collectAsStateWithLifecycle()
    val bg = MaterialTheme.colorScheme.background
    val st = s.station
    val g = s.grandeur
    val fmt: (Double) -> String = if (g == "Q") Format::discharge else Format::height
    val unit = if (g == "Q") "m³/s" else "m"
    var showFloods by rememberSaveable { mutableStateOf(true) }
    val now = System.currentTimeMillis() / 1000

    Column(Modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState())) {
        WaveHeader(background = bg, colors = listOf(HeaderColors.Start, HeaderColors.End), waveHeight = 22.dp) {
            Column(Modifier.statusBarsPadding().padding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 34.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour", tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(st?.name ?: vm.code, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(st?.river?.takeIf { it.isNotBlank() }, st?.tronconName).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 2,
                        )
                    }
                }
                Row(Modifier.padding(start = 16.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
                    val last = s.series.lastOrNull()
                    Text(last?.let { fmt(it.v) } ?: "—", style = BigNumberStyle, color = Color.White)
                    Text(" $unit", style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.padding(bottom = 4.dp))
                    Spacer(Modifier.weight(1f))
                    s.level?.let { VigiPill(it) }
                }
                s.series.lastOrNull()?.let {
                    Text(
                        "${if (g == "Q") "Débit" else "Hauteur"} mesuré${if (g == "Q") "" else "e"} ${Time.relative(it.t, now)} (${Time.dateTime(it.t)})",
                        style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = g == "H", onClick = { vm.setGrandeur("H") }, label = { Text("Hauteur") })
            if (s.hasQ) FilterChip(selected = g == "Q", onClick = { vm.setGrandeur("Q") }, label = { Text("Débit") })
            Spacer(Modifier.width(8.dp))
            listOf(24L to "24 h", 72L to "3 j", 168L to "7 j", 720L to "30 j").forEach { (h, l) ->
                FilterChip(selected = s.hours == h, onClick = { vm.setHours(h) }, label = { Text(l) })
            }
        }
        if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        s.error?.let { Text(it, color = EtatColors.Basses, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }

        val floods = st?.floods.orEmpty().filter { (if (g == "Q") it.flow else it.height) != null }
        val fc = s.forecast?.points.orEmpty()
        val refs = buildList {
            rules.filter { it.grandeur == g && it.enabled }.forEach { add(RefLine(it.label.ifBlank { "Alerte" }, it.value, Color(0xFFD32F2F))) }
            if (showFloods) {
                // crues historiques proches des valeurs affichées (pour ne pas écraser le graphique)
                val top = (s.series.map { it.v } + fc.map { it.max ?: it.mean }).maxOrNull()
                floods.sortedBy { if (g == "Q") it.flow else it.height }
                    .filter { f -> top == null || (if (g == "Q") f.flow!! else f.height!!) <= top * 2.2 + 0.5 }
                    .take(3).forEachIndexed { i, f -> add(RefLine(f.year.ifBlank { f.label }, if (g == "Q") f.flow!! else f.height!!, FLOOD_COLORS[i % 4])) }
            }
        }
        if (s.series.isNotEmpty() || fc.isNotEmpty()) {
            LineChart(
                points = s.series.map { XY(it.t.toDouble(), it.v) },
                xAxis = remember { TimeAxis(withTime = true) },
                yFormatter = fmt, unit = unit, refLines = refs,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp), height = 280.dp,
                description = "Graphique ${if (g == "Q") "des débits" else "des hauteurs"} avec prévision",
                forecast = fc.takeIf { it.isNotEmpty() }?.let { p ->
                    ForecastSeries(
                        p.map { XY(it.t.toDouble(), it.mean) },
                        p.map { it.min ?: it.mean }, p.map { it.max ?: it.mean }, Charte.Vert,
                    )
                },
            )
            if (floods.isNotEmpty()) {
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = showFloods, onCheckedChange = { showFloods = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Repères des crues historiques", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        SectionCard("Prévision VigiCrues") {
            val f = s.forecast
            when {
                st?.prevision == false -> Text("Cette station n'a pas de prévision officielle (station d'observation).", style = MaterialTheme.typography.bodyMedium)
                f == null -> Text("Prévision indisponible pour le moment.", style = MaterialTheme.typography.bodyMedium)
                f.points.isEmpty() -> Text(
                    "Pas de prévision en cours : VigiCrues n'en publie qu'en période de hautes eaux.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> {
                    val max = f.points.maxBy { it.mean }
                    KeyValue("Maximum prévu", "${formatValue(g, max.mean)} le ${Time.dateTime(max.t)}")
                    val hi = f.points.mapNotNull { it.max }.maxOrNull()
                    if (hi != null) KeyValue("Fourchette haute", formatValue(g, hi))
                    KeyValue("Horizon", Time.dateTime(f.points.last().t))
                    f.produced?.let { KeyValue("Produite", Time.dateTime(it.epochSecond)) }
                    f.comment?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
        }

        AlertSection(vm, rules, g, floods.map { f -> f to (if (g == "Q") f.flow!! else f.height!!) }, s.hasQ)

        if (st != null && st.floods.isNotEmpty()) {
            SectionCard("Crues historiques", subtitle = "Repères officiels VigiCrues") {
                TableRow(listOf("Crue", "Hauteur", "Débit"), header = true, weights = listOf(1.8f, 1f, 1.1f))
                st.floods.sortedByDescending { it.height ?: 0.0 }.forEach { f ->
                    TableRow(
                        listOf(f.label, f.height?.let { Format.heightWithUnit(it) } ?: "—", f.flow?.let { Format.dischargeWithUnit(it) } ?: "—"),
                        weights = listOf(1.8f, 1f, 1.1f),
                    )
                }
            }
        }

        SectionCard("Infos") {
            KeyValue("Code station", vm.code)
            st?.let {
                KeyValue("Tronçon", "${it.tronconName} (${it.tronconCode})")
                s.level?.let { l -> KeyValue("Vigilance", VigiLevel.label(l)) }
                KeyValue("Station de prévision", if (it.prevision) "oui" else "non")
            }
            Text(
                "Mesures : Hub'Eau (mêmes données que VigiCrues). Prévisions et crues historiques : vigicrues.gouv.fr.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(24.dp).navigationBarsPadding())
    }
}

@Composable
private fun AlertSection(
    vm: CrueStationViewModel,
    rules: List<fr.perso.debitsdoubsloue.data.local.AlertRuleEntity>,
    current: String,
    floods: List<Pair<fr.perso.debitsdoubsloue.vigicrues.HistoricFlood, Double>>,
    hasQ: Boolean,
) {
    val ctx = LocalContext.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var grandeur by rememberSaveable(current) { mutableStateOf(current) }
    var value by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var notifAllowed by remember { mutableStateOf(Notifier.allowed(ctx)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifAllowed = Notifier.allowed(ctx) }

    SectionCard("Alertes", subtitle = "Notification au franchissement du seuil (contrôle toutes les 15 min)") {
        if (rules.isEmpty() && !adding) {
            Text("Aucune alerte pour cette station.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rules.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.NotificationsActive, null, tint = if (r.above) VigiColors.Rouge else MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${if (r.grandeur == "Q") "Débit" else "Hauteur"} ≥ ${formatValue(r.grandeur, r.value)}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        listOfNotNull(r.label.takeIf { it.isNotBlank() }, if (r.above) "dépassé actuellement" else null).joinToString(" · ").ifEmpty { "—" },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (r.above) VigiColors.Rouge else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = r.enabled, onCheckedChange = { vm.toggle(r) })
                IconButton(onClick = { vm.delete(r) }) { Icon(Icons.Outlined.Delete, "Supprimer l'alerte") }
            }
        }
        if (!adding) {
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Ajouter une alerte") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                FilterChip(selected = grandeur == "H", onClick = { grandeur = "H" }, label = { Text("Hauteur (m)") })
                if (hasQ) FilterChip(selected = grandeur == "Q", onClick = { grandeur = "Q" }, label = { Text("Débit (m³/s)") })
            }
            if (grandeur == current && floods.isNotEmpty()) {
                Text("Repères :", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    floods.sortedBy { it.second }.forEach { (f, v) ->
                        SuggestionChip(
                            onClick = { value = (if (grandeur == "Q") Format.discharge(v) else Format.height(v)).replace(" ", ""); label = "Niveau ${f.label.lowercase()}" },
                            label = { Text("${f.year.ifBlank { f.label }} · ${formatValue(grandeur, v)}") },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = value, onValueChange = { value = it }, singleLine = true,
                label = { Text(if (grandeur == "Q") "Seuil de débit (m³/s)" else "Seuil de hauteur (m)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
            OutlinedTextField(
                value = label, onValueChange = { label = it }, singleLine = true,
                label = { Text("Nom (facultatif), ex. « route inondée »") },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
            val v = value.replace(',', '.').replace(" ", "").toDoubleOrNull()
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = v != null && v > 0,
                    onClick = {
                        vm.addRule(grandeur, v!!, label)
                        if (Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(ctx)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        adding = false; value = ""; label = ""
                    },
                ) { Text("Enregistrer") }
                OutlinedButton(onClick = { adding = false }) { Text("Annuler") }
            }
        }
        if (rules.isNotEmpty() && !notifAllowed) {
            Text(
                "Les notifications de l'appli sont désactivées : autorisez-les dans les réglages Android pour recevoir les alertes.",
                style = MaterialTheme.typography.bodySmall, color = EtatColors.Basses, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
