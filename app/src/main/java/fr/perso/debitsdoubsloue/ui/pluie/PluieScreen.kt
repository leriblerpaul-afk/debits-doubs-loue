package fr.perso.debitsdoubsloue.ui.pluie

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.meteo.MeteoArea
import fr.perso.debitsdoubsloue.ui.map.BaseLayer
import fr.perso.debitsdoubsloue.ui.map.MapState
import fr.perso.debitsdoubsloue.ui.map.TileMap
import kotlin.math.hypot

private val LAYER_LABELS = listOf("rivers" to "Cours d'eau", "basins" to "Bassins", "stations" to "Stations", "towns" to "Communes")

@Composable
fun PluieScreen(onOpenStation: (String) -> Unit, onSettings: () -> Unit, vm: PluieViewModel = viewModel()) {
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val stations by vm.stations.collectAsStateWithLifecycle()
    val measurer = rememberTextMeasurer()
    val b = vm.layers.bounds
    val map = remember { MapState((b[0] + b[2]) / 2, (b[1] + b[3]) / 2, 7.5) }
    var fitted by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(map.size) { if (map.size.width > 0 && !fitted) { map.fit(b[0], b[1], b[2], b[3]); fitted = true } }
    val base = runCatching { BaseLayer.valueOf(s.baseLayer) }.getOrDefault(BaseLayer.GRIS)

    TileMap(
        state = map,
        base = base,
        modifier = Modifier.fillMaxSize(),
        attribution = "Fond © IGN · Données Météo-France",
        onTap = { lon, lat ->
            val p = map.projector()
            val tap = p.toScreen(lon, lat)
            stations.minByOrNull { val o = p.toScreen(it.lon, it.lat); hypot(o.x - tap.x, o.y - tap.y) }
                ?.takeIf { val o = p.toScreen(it.lon, it.lat); hypot(o.x - tap.x, o.y - tap.y) < 60 }
                ?.let { onOpenStation(it.code) }
        },
        overlay = { p -> drawHydro(p, vm.layers, s.layers, measurer, stations) },
    ) {
        Column(Modifier.statusBarsPadding().padding(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LAYER_LABELS.forEach { (k, l) ->
                    FilterChip(
                        selected = k in s.layers, onClick = { vm.toggleLayer(k) }, label = { Text(l) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.White.copy(alpha = 0.9f)),
                    )
                }
                BaseLayer.entries.forEach { bl ->
                    FilterChip(
                        selected = base == bl, onClick = { vm.setBase(bl.name) }, label = { Text(bl.label) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.White.copy(alpha = 0.9f)),
                    )
                }
            }
        }
        SmallFloatingActionButton(
            onClick = { map.fit(b[0], b[1], b[2], b[3]) },
            modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
            containerColor = Color.White,
        ) { Icon(Icons.Outlined.MyLocation, "Recentrer sur le bassin") }

        if (!hasKey) {
            WelcomeCard(onSettings, Modifier.align(Alignment.BottomCenter))
        } else {
            Card(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)),
            ) {
                Text(
                    "Clé Météo-France enregistrée. Emprise : tout le bassin du Doubs (${MeteoArea.WEST}–${MeteoArea.EAST} E, ${MeteoArea.SOUTH}–${MeteoArea.NORTH} N).",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun WelcomeCard(onSettings: () -> Unit, modifier: Modifier) {
    Card(
        modifier.fillMaxWidth().padding(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState())) {
            Text("Pluie : radar et prévisions", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                "Pour afficher la pluie (AROME, AROME-PI, ARPEGE) et la vigilance, l'appli a besoin de votre clé gratuite Météo-France.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(8.dp))
            HelpSteps()
            Button(onClick = onSettings, modifier = Modifier.padding(top = 10.dp)) {
                Icon(Icons.Outlined.Key, null); Text("  Saisir ma clé")
            }
        }
    }
}

/** Les 4 étapes pour obtenir la clé (aussi affichées dans les Réglages). */
@Composable
fun HelpSteps() {
    listOf(
        "1. Créez un compte gratuit sur portail-api.meteofrance.fr (confirmez l'e-mail).",
        "2. Dans « API », abonnez-vous à : AROME, AROME-PI, ARPEGE, Données Publiques Radar et Données Publiques Vigilance.",
        "3. Dans « Mes API », choisissez l'une d'elles, « Générer token », type « API Key », durée 1 an (31536000 s), puis copiez la clé.",
        "4. Collez-la dans Réglages › Météo-France, puis « Tester la connexion ».",
    ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
}
