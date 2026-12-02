package fr.perso.debitsdoubsloue.ui.station

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.ui.components.StatePill
import fr.perso.debitsdoubsloue.ui.components.TrendIcon
import fr.perso.debitsdoubsloue.ui.components.WaveHeader
import fr.perso.debitsdoubsloue.ui.theme.BigNumberStyle
import fr.perso.debitsdoubsloue.ui.theme.HeaderColors
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time

private val TABS = listOf("Direct", "Historique", "Statistiques", "Infos")

@Composable
fun StationScreen(onBack: () -> Unit, vm: StationViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val bg = MaterialTheme.colorScheme.background
    LaunchedEffect(tab) {
        if (tab == 1) vm.openHistory()
        if (tab == 2) vm.loadStats()
    }
    Column(Modifier.fillMaxSize().background(bg)) {
        StationHeader(vm, bg, onBack)
        PrimaryScrollableTabRow(
            selectedTabIndex = tab,
            containerColor = bg,
            edgePadding = 12.dp,
        ) {
            TABS.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, style = MaterialTheme.typography.titleSmall) })
            }
        }
        when (tab) {
            0 -> DirectTab(vm)
            1 -> HistoryTab(vm)
            2 -> StatsTab(vm)
            else -> InfoTab(vm)
        }
    }
}

@Composable
private fun StationHeader(vm: StationViewModel, bg: Color, onBack: () -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val info by vm.info.collectAsStateWithLifecycle()
    val st = vm.station
    WaveHeader(background = bg, colors = listOf(HeaderColors.Start, HeaderColors.End), waveHeight = 22.dp) {
        Column(Modifier.statusBarsPadding().padding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 34.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(st.shortName, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val commune = info?.commune?.let { Format.placeName(it) }
                    val dep = info?.departement
                    Text(
                        listOfNotNull(st.group, commune?.let { c -> if (dep != null) "$c ($dep)" else c }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(Modifier.padding(start = 16.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
                val s = snap
                if (st.hasDischarge) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s?.q?.let { Format.discharge(it.v) } ?: "—", style = BigNumberStyle, color = Color.White)
                            Spacer(Modifier.width(4.dp))
                            Text("m³/s", style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                    Spacer(Modifier.width(18.dp))
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            s?.h?.let { Format.height(it.v) } ?: "—",
                            style = if (st.hasDischarge) MaterialTheme.typography.headlineSmall else BigNumberStyle,
                            color = Color.White,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("m", style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.85f))
                    }
                }
                Spacer(Modifier.weight(1f))
                if (s?.trend != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        TrendIconOnDark(s.trend)
                        Text(s.trend.label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
            Row(Modifier.padding(start = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val t = (snap?.q ?: snap?.h)?.t
                Text(
                    (t?.let { "Mesure ${Time.relative(it)} · " } ?: "") + "temps réel brut",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.weight(1f),
                )
                snap?.state?.let {
                    StatePill(it, Modifier.background(Color.White.copy(alpha = 0.9f), MaterialTheme.shapes.extraLarge))
                }
            }
            if (!st.hasDischarge) {
                Text(
                    "Station de hauteur – pas de débit mesuré",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TrendIconOnDark(trend: fr.perso.debitsdoubsloue.data.Trend) {
    TrendIcon(trend, size = 28.dp, tint = Color.White)
}
