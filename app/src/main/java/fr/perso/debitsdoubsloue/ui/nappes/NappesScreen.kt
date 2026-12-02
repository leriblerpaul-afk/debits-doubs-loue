package fr.perso.debitsdoubsloue.ui.nappes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingFlat
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import fr.perso.debitsdoubsloue.data.PiezoSnapshot
import fr.perso.debitsdoubsloue.ui.charts.Sparkline
import fr.perso.debitsdoubsloue.ui.charts.XY
import fr.perso.debitsdoubsloue.ui.components.WaveHeader
import fr.perso.debitsdoubsloue.ui.components.WaveLine
import fr.perso.debitsdoubsloue.ui.theme.BigNumberStyle
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.ui.theme.HeaderColors
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import java.util.Locale
import kotlin.math.abs

/** Variation en cm avec signe, ex. « −12 cm en 7 j ». */
fun formatChange(m: Double): String {
    val cm = m * 100
    val sign = if (cm > 0.5) "+" else if (cm < -0.5) "−" else "±"
    return "$sign${"%.0f".format(Locale.FRANCE, abs(cm))} cm en 7 j"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NappesScreen(
    onOpen: (String) -> Unit,
    onManage: () -> Unit,
    onSettings: () -> Unit,
    vm: NappesViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh(minIntervalMs = 300_000) }
    val bg = MaterialTheme.colorScheme.background
    val byGroup = state.items.groupBy { it.def.group }
    val now = System.currentTimeMillis() / 1000

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = { vm.refresh() },
        modifier = Modifier.fillMaxSize().background(bg),
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "header") {
                WaveHeader(background = bg, colors = listOf(HeaderColors.Start, HeaderColors.End)) {
                    Column(Modifier.statusBarsPadding().padding(start = 24.dp, end = 4.dp, top = 4.dp, bottom = 48.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = onManage) {
                                Icon(Icons.Outlined.EditLocationAlt, "Gérer les piézomètres", tint = Color.White)
                            }
                            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Réglages", tint = Color.White) }
                        }
                        Text("Nappes", style = MaterialTheme.typography.headlineLarge, color = Color.White)
                        Text(
                            "Eaux souterraines · niveaux ADES" + (state.lastRefresh?.let { " · à jour ${Time.relative(it / 1000, now)}" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        AnimatedVisibility(state.error != null || state.waitingWifi) {
                            Row(
                                Modifier.padding(top = 10.dp, end = 16.dp)
                                    .background(Color.White.copy(alpha = 0.16f), MaterialTheme.shapes.small)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(if (state.error != null) Icons.Outlined.CloudOff else Icons.Outlined.Wifi, null, tint = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    state.error ?: "Historique complet (couleurs de situation) téléchargé dès le prochain passage en Wi-Fi, ou en ouvrant un piézomètre.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }
            state.groups.forEach { g ->
                val items = byGroup[g].orEmpty()
                if (items.isEmpty()) return@forEach
                item(key = "g-$g") {
                    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 6.dp)) {
                        Text(g, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        WaveLine(MaterialTheme.colorScheme.secondary, Modifier.padding(top = 2.dp))
                    }
                }
                items(items, key = { it.def.bssId }) { PiezoCard(it, now, onOpen) }
            }
            item(key = "legend") {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
                    Text(
                        "Couleur : niveau actuel comparé aux années passées à la même date (classes des bulletins BRGM).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NappeLegend(Modifier.padding(top = 6.dp))
                    Text(
                        "Données ADES via Hub'Eau (eaufrance) – données brutes non validées pour les plus récentes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PiezoCard(s: PiezoSnapshot, now: Long, onOpen: (String) -> Unit) {
    val stale = s.latest?.let { now - it.epochSec > 3 * 86400 } ?: true
    Card(
        onClick = { onOpen(s.def.bssId) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(s.def.shortName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        s.latest?.let { l ->
                            if (l.realtime) "Mesure ${Time.relative(l.epochSec, now)}"
                            else "Mesure du ${Time.paris(l.epochSec).format(Time.dayShortFmt)}"
                        } ?: "Aucune mesure en mémoire",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (stale) EtatColors.Basses else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    s.cls?.let { NappePill(it) }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        s.change7d?.let { c ->
                            val (icon, tint) = when {
                                c > 0.02 -> Icons.AutoMirrored.Outlined.TrendingUp to MaterialTheme.colorScheme.secondary
                                c < -0.02 -> Icons.AutoMirrored.Outlined.TrendingDown to EtatColors.Basses
                                else -> Icons.AutoMirrored.Outlined.TrendingFlat to MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Icon(icon, "Variation ${formatChange(c)}", tint = tint, modifier = Modifier.padding(end = 6.dp))
                        }
                        Text(
                            s.latest?.depth?.let { Format.height(it) } ?: s.latest?.let { Format.height(it.level) } ?: "—",
                            style = BigNumberStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        if (s.latest?.depth != null) "m sous le sol" else "m NGF",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (s.latest?.depth != null) {
                        Text(
                            "${Format.height(s.latest.level)} m NGF",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    s.change7d?.let {
                        Text(formatChange(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            if (s.spark.size >= 2) {
                Spacer(Modifier.height(8.dp))
                Sparkline(s.spark.map { XY(it.t.toDouble(), it.v) })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("−4 mois", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text("maintenant", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}
