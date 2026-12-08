package fr.perso.debitsdoubsloue.ui.crues

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.data.local.AlertRuleEntity
import fr.perso.debitsdoubsloue.ui.charts.Sparkline
import fr.perso.debitsdoubsloue.ui.charts.XY
import fr.perso.debitsdoubsloue.ui.components.TrendIcon
import fr.perso.debitsdoubsloue.ui.components.WaveHeader
import fr.perso.debitsdoubsloue.ui.components.WaveLine
import fr.perso.debitsdoubsloue.ui.theme.BigNumberStyle
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.ui.theme.HeaderColors
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import fr.perso.debitsdoubsloue.vigicrues.VigiLevel

fun formatValue(g: String, v: Double) = if (g == "Q") Format.dischargeWithUnit(v) else Format.heightWithUnit(v)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CruesScreen(
    onOpen: (String) -> Unit,
    onManage: () -> Unit,
    onSettings: () -> Unit,
    vm: CruesViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val rules by vm.rules.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh(minIntervalMs = 300_000) }
    val bg = MaterialTheme.colorScheme.background
    val now = System.currentTimeMillis() / 1000
    // tronçons suivis, dans l'ordre des stations
    val troncons = state.items.map { it.station.tronconCode to it.station.tronconName }.distinctBy { it.first }

    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize().background(bg)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "header") {
                WaveHeader(background = bg, colors = listOf(HeaderColors.Start, HeaderColors.End)) {
                    Column(Modifier.statusBarsPadding().padding(start = 24.dp, end = 4.dp, top = 4.dp, bottom = 48.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = onManage) { Icon(Icons.Outlined.EditLocationAlt, "Gérer les stations VigiCrues", tint = Color.White) }
                            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Réglages", tint = Color.White) }
                        }
                        Text("Crues", style = MaterialTheme.typography.headlineLarge, color = Color.White)
                        Text(
                            "Vigilance et prévisions VigiCrues" + (state.lastRefresh?.let { " · à jour ${Time.relative(it / 1000, now)}" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        AnimatedVisibility(state.error != null) {
                            Row(
                                Modifier.padding(top = 10.dp, end = 16.dp).background(Color.White.copy(alpha = 0.16f), MaterialTheme.shapes.small)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.CloudOff, null, tint = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text(state.error ?: "", style = MaterialTheme.typography.bodySmall, color = Color.White)
                            }
                        }
                    }
                }
            }
            item(key = "vigi") { VigilanceCard(troncons, state.vigilance, state.vigilanceUpdated?.epochSecond, now) }
            if (state.items.isEmpty() && !state.refreshing && state.lastRefresh != null) {
                item(key = "empty") {
                    Text(
                        "Aucune station suivie. Touchez l'icône de gestion en haut pour en ajouter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            troncons.forEach { (code, name) ->
                val items = state.items.filter { it.station.tronconCode == code }
                item(key = "t-$code") {
                    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            VigiDot(state.vigilance[code]?.second ?: 1)
                            Spacer(Modifier.width(8.dp))
                            Text(name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, maxLines = 2)
                        }
                        WaveLine(MaterialTheme.colorScheme.secondary, Modifier.padding(top = 2.dp))
                    }
                }
                items(items, key = { "s-" + it.station.code }) { s ->
                    CrueCard(s, rules.filter { r -> r.station == s.station.code && r.enabled }, now, state.refreshing, onOpen)
                }
            }
            item(key = "alerts") { AlertsCard(rules, onOpen, vm::toggleRule) }
            item(key = "legend") {
                Text(
                    "Hauteurs et débits : mesures temps réel (Hub'Eau, identiques à VigiCrues). Vigilance et prévisions : " +
                        "service public VigiCrues (SPC Rhône amont-Saône). En cas de crue, suivez les consignes officielles.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun VigilanceCard(troncons: List<Pair<String, String>>, vigi: Map<String, Pair<String, Int>>, updated: Long?, now: Long) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Vigilance crues", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            WaveLine(MaterialTheme.colorScheme.secondary, Modifier.padding(top = 2.dp, bottom = 8.dp))
            val max = troncons.maxOfOrNull { vigi[it.first]?.second ?: 1 } ?: 1
            Text(
                VigiLevel.meaning(max),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            troncons.forEach { (code, name) ->
                val l = vigi[code]?.second
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    VigiDot(l ?: 1)
                    Spacer(Modifier.width(10.dp))
                    Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        l?.let { VigiLevel.label(it) } ?: "?",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
            updated?.let {
                Text(
                    "Carte VigiCrues ${Time.relative(it, now)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun CrueCard(s: CrueSnapshot, rules: List<AlertRuleEntity>, now: Long, loading: Boolean, onOpen: (String) -> Unit) {
    val stale = s.h?.let { now - it.t > 6 * 3600 } ?: !loading
    val triggered = rules.any { it.above }
    Card(
        onClick = { onOpen(s.station.code) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(s.station.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(s.station.river, s.h?.let { "mesure ${Time.relative(it.t, now)}" } ?: if (loading) "chargement…" else "aucune mesure récente")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (stale) EtatColors.Basses else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (rules.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.NotificationsActive, null,
                                tint = if (triggered) VigiColors.Rouge else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                            Text(
                                if (triggered) "Seuil dépassé" else "${rules.size} alerte${if (rules.size > 1) "s" else ""}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (triggered) VigiColors.Rouge else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TrendIcon(s.trend, Modifier.padding(end = 6.dp))
                        Text(s.h?.let { Format.height(it.v) } ?: "—", style = BigNumberStyle, color = MaterialTheme.colorScheme.primary)
                    }
                    Text("m (hauteur)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.q?.let {
                        Text(
                            Format.dischargeWithUnit(it.v),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (s.spark.size >= 2) {
                Spacer(Modifier.height(8.dp))
                Sparkline(s.spark.map { XY(it.t.toDouble(), it.v) })
            }
            s.nextFlood?.let { f ->
                Text(
                    "À ${Format.height(f.height!! - s.h!!.v)} m sous ${f.label.ifBlank { "la crue de " + f.year }} (${Format.heightWithUnit(f.height)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AlertsCard(rules: List<AlertRuleEntity>, onOpen: (String) -> Unit, onToggle: (AlertRuleEntity) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Mes alertes", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            WaveLine(MaterialTheme.colorScheme.secondary, Modifier.padding(top = 2.dp, bottom = 8.dp))
            if (rules.isEmpty()) {
                Text(
                    "Aucune alerte. Ouvrez une station puis « Ajouter une alerte » : le téléphone vérifie toutes les 15 minutes " +
                        "et vous prévient au franchissement du seuil, ou dès que VigiCrues prévoit de l'atteindre.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            rules.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(r.station) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (r.enabled) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff, null,
                        tint = when { !r.enabled -> MaterialTheme.colorScheme.outline; r.above -> VigiColors.Rouge; else -> MaterialTheme.colorScheme.secondary },
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.stationName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            "${r.label.ifBlank { "Seuil" }} : ${if (r.grandeur == "Q") "débit" else "hauteur"} ≥ ${formatValue(r.grandeur, r.value)}" +
                                if (r.above) " · dépassé" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (r.above) VigiColors.Rouge else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = r.enabled, onCheckedChange = { onToggle(r) })
                }
            }
        }
    }
}
