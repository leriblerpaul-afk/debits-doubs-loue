package fr.perso.debitsdoubsloue.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.data.Snapshot
import fr.perso.debitsdoubsloue.data.model.RiverGroup
import fr.perso.debitsdoubsloue.ui.charts.Sparkline
import fr.perso.debitsdoubsloue.ui.charts.XY
import fr.perso.debitsdoubsloue.ui.components.StateDot
import fr.perso.debitsdoubsloue.ui.components.StatePill
import fr.perso.debitsdoubsloue.ui.components.TrendIcon
import fr.perso.debitsdoubsloue.ui.components.WaveHeader
import fr.perso.debitsdoubsloue.ui.components.WaveLine
import fr.perso.debitsdoubsloue.ui.theme.BigNumberStyle
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.ui.theme.HeaderColors
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import kotlinx.coroutines.delay
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenStation: (String) -> Unit,
    onManage: () -> Unit,
    onSettings: () -> Unit,
    vm: HomeViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Rafraîchissement automatique au retour dans l'appli (au plus toutes les 2 minutes).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh(minIntervalMs = 120_000) }
    // Horloge pour les « il y a 12 min ».
    val now by produceState(System.currentTimeMillis() / 1000) {
        while (true) { delay(30_000); value = System.currentTimeMillis() / 1000 }
    }
    val bg = MaterialTheme.colorScheme.background
    val byGroup = state.items.groupBy { it.station.group }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = { vm.refresh() },
        modifier = Modifier.fillMaxSize().background(bg),
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "header") {
                HomeHeader(bg, state, now, onToggleCompact = { vm.setCompact(!state.compact) }, onManage, onSettings)
            }
            state.update?.let { u ->
                item(key = "update") { UpdateBanner(u) }
            }
            if (state.stations?.isEmpty() == true) {
                item(key = "empty") { EmptyState(onManage) }
            }
            state.groups.forEach { group ->
                val items = byGroup[group.name].orEmpty()
                if (items.isNotEmpty()) {
                    item(key = "h-${group.name}") { RiverHeader(group, compact = state.compact) }
                    if (state.compact) {
                        item(key = "c-${group.name}") { CompactGroup(items, now, onOpenStation) }
                    } else {
                        items(items, key = { it.station.codeStation }) { StationCard(it, now, state.refreshing, onOpenStation) }
                    }
                }
            }
            item(key = "footer") {
                Text(
                    "Données Hub'Eau (eaufrance) – temps réel brut, non validé.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).navigationBarsPadding(),
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(
    bg: Color,
    state: HomeState,
    now: Long,
    onToggleCompact: () -> Unit,
    onManage: () -> Unit,
    onSettings: () -> Unit,
) {
    val today = LocalDate.now(Time.PARIS).format(Time.longDayFmt).replaceFirstChar { it.uppercase() }
    WaveHeader(background = bg, colors = listOf(HeaderColors.Start, HeaderColors.End)) {
        Column(Modifier.statusBarsPadding().padding(start = 24.dp, end = 4.dp, top = 4.dp, bottom = 48.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onToggleCompact) {
                    Icon(
                        if (state.compact) Icons.Outlined.ViewAgenda else Icons.AutoMirrored.Outlined.ViewList,
                        contentDescription = if (state.compact) "Affichage en cartes" else "Liste compacte",
                        tint = Color.White,
                    )
                }
                IconButton(onClick = onManage) {
                    Icon(Icons.Outlined.EditLocationAlt, contentDescription = "Gérer les stations", tint = Color.White)
                }
                IconButton(onClick = onSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Réglages", tint = Color.White)
                }
            }
            Text("Mes stations", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            val sub = state.lastRefresh?.let { "$today · à jour ${Time.relative(it / 1000, now)}" } ?: today
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            AnimatedVisibility(state.error != null) {
                Row(
                    Modifier.padding(top = 10.dp, end = 16.dp)
                        .background(Color.White.copy(alpha = 0.16f), MaterialTheme.shapes.small)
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

@Composable
fun UpdateBanner(u: fr.perso.debitsdoubsloue.data.UpdateInfo) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Card(
        onClick = {
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u.apkUrl)))
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.SystemUpdate, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Nouvelle version disponible : ${u.version}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text("Toucher pour télécharger l'APK, puis l'installer.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

@Composable
private fun EmptyState(onManage: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.WaterDrop, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text("Aucune station suivie", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            "Ajoutez des stations depuis le référentiel Hub'Eau (par nom, commune ou département).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        androidx.compose.material3.Button(onClick = onManage) { Text("Ajouter une station") }
    }
}

@Composable
private fun RiverHeader(group: RiverGroup, compact: Boolean) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = if (compact) 12.dp else 18.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(group.name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            if (group.subtitle != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    group.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        WaveLine(MaterialTheme.colorScheme.secondary, Modifier.padding(top = 2.dp))
    }
}

private fun isStale(s: Snapshot, now: Long): Boolean {
    val t = (s.q ?: s.h)?.t ?: return true
    return now - t > 3 * 3600
}

@Composable
private fun StationCard(s: Snapshot, now: Long, loading: Boolean, onOpen: (String) -> Unit) {
    val st = s.station
    // Débit si disponible, sinon hauteur (station de hauteur, ou débit temporairement absent).
    val showQ = st.hasDischarge && s.q != null
    val main = if (showQ) s.q else s.h
    val lastT = (s.q ?: s.h)?.t
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .animateContentSize(),
        onClick = { onOpen(st.codeStation) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(st.shortName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            lastT == null && loading -> "Chargement…"
                            lastT == null -> "Aucune mesure en mémoire"
                            else -> "Mesure ${Time.relative(lastT, now)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isStale(s, now)) EtatColors.Basses else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    when {
                        !st.hasDischarge -> Text(
                            "Station de hauteur – pas de débit mesuré",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        s.state != null -> StatePill(s.state)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TrendIcon(s.trend, Modifier.padding(end = 6.dp))
                        Text(
                            main?.let { if (showQ) Format.discharge(it.v) else Format.height(it.v) } ?: "—",
                            style = BigNumberStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        if (showQ || (st.hasDischarge && main == null)) "m³/s" else "m",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (showQ && s.h != null) {
                        Text(
                            "H ${Format.heightWithUnit(s.h.v)}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (s.spark.size >= 2) {
                Spacer(Modifier.height(8.dp))
                Sparkline(
                    s.spark.map { XY(it.t.toDouble(), it.v) },
                    xMin = (now - 48 * 3600).toDouble(),
                    xMax = now.toDouble(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("−48 h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text("maintenant", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
private fun CompactGroup(items: List<Snapshot>, now: Long, onOpen: (String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.medium,
    ) {
        items.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            CompactRow(s, now, onOpen)
        }
    }
}

@Composable
private fun CompactRow(s: Snapshot, now: Long, onOpen: (String) -> Unit) {
    val st = s.station
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { onOpen(st.codeStation) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StateDot(s.state)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(st.shortName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val t = (s.q ?: s.h)?.t
            Text(
                t?.let { Time.relative(it, now) } ?: "—",
                style = MaterialTheme.typography.labelSmall,
                color = if (isStale(s, now)) EtatColors.Basses else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TrendIcon(s.trend, size = 18.dp)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.widthIn(min = 76.dp), contentAlignment = Alignment.CenterEnd) {
            Text(
                if (st.hasDischarge) s.q?.let { "${Format.discharge(it.v)} m³/s" } ?: "—" else "H seule",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.widthIn(min = 58.dp), contentAlignment = Alignment.CenterEnd) {
            Text(
                s.h?.let { Format.heightWithUnit(it.v) } ?: "—",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
