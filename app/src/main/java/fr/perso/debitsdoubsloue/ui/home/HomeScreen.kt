package fr.perso.debitsdoubsloue.ui.home

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.perso.debitsdoubsloue.BuildConfig
import fr.perso.debitsdoubsloue.data.model.DefaultStations
import fr.perso.debitsdoubsloue.data.model.RiverGroup
import fr.perso.debitsdoubsloue.data.model.StationDef
import fr.perso.debitsdoubsloue.ui.components.WaveHeader
import fr.perso.debitsdoubsloue.ui.components.WaveLine
import fr.perso.debitsdoubsloue.ui.theme.BigNumberStyle
import fr.perso.debitsdoubsloue.ui.theme.HeaderColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen() {
    val bg = MaterialTheme.colorScheme.background
    val byGroup = DefaultStations.stations.groupBy { it.group }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(bg),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item { HomeHeader(bg) }
        DefaultStations.groups.forEach { group ->
            val stations = byGroup[group.name].orEmpty()
            if (stations.isNotEmpty()) {
                item(key = "h-${group.name}") { RiverHeader(group) }
                items(stations, key = { it.codeStation }) { StationCardPreview(it) }
            }
        }
        item { Spacer(Modifier.navigationBarsPadding()) }
    }
}

@Composable
private fun HomeHeader(bg: Color) {
    val today = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRANCE))
    WaveHeader(background = bg, colors = listOf(HeaderColors.Start, HeaderColors.End)) {
        Column(
            Modifier
                .statusBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 52.dp),
        ) {
            Text("Mes stations", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            Text(
                today.replaceFirstChar { it.uppercase() } + " · v" + BuildConfig.VERSION_NAME,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun RiverHeader(group: RiverGroup) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp)) {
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

@Composable
private fun StationCardPreview(station: StationDef) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (station.hasDischarge) Icons.Outlined.WaterDrop else Icons.Outlined.Straighten,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    station.shortName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (station.hasDischarge) "Données en direct : version 0.2"
                    else "Station de hauteur – pas de débit mesuré",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                Text("—", style = BigNumberStyle, color = MaterialTheme.colorScheme.primary)
                Text(
                    if (station.hasDischarge) "m³/s" else "m",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Spacer(Modifier.height(0.dp))
}
