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
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.SegmentedButton
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PluieScreen(onOpenStation: (String) -> Unit, onSettings: () -> Unit, vm: PluieViewModel = viewModel()) {
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val stations by vm.stations.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val measurer = rememberTextMeasurer()
    val b = vm.layers.bounds
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val map = remember {
        MapState((b[0] + b[2]) / 2, (b[1] + b[3]) / 2, 8.0).apply {
            fitTop = 110 * density
            fitBottom = 200 * density
            requestFit(b[0], b[1], b[2], b[3])
        }
    }
    val base = runCatching { BaseLayer.valueOf(s.baseLayer) }.getOrDefault(BaseLayer.GRIS)
    var showLayers by remember { androidx.compose.runtime.mutableStateOf(false) }
    var showOther by remember { androidx.compose.runtime.mutableStateOf(false) }
    val shown = ui.shown
    val img = shown?.let { vm.bitmapFor(it) }

    TileMap(
        state = map,
        base = base,
        modifier = Modifier.fillMaxSize(),
        attribution = "Fond © IGN · Données Météo-France",
        onTap = { lon, lat ->
            val p = map.projector()
            val tap = p.toScreen(lon, lat)
            val st = stations.minByOrNull { val o = p.toScreen(it.lon, it.lat); hypot(o.x - tap.x, o.y - tap.y) }
                ?.takeIf { "stations" in s.layers && hypot(p.toScreen(it.lon, it.lat).x - tap.x, p.toScreen(it.lon, it.lat).y - tap.y) < 50 }
            if (st != null) onOpenStation(st.code) else vm.tap(lon, lat)
        },
        overlay = { p ->
            if (shown != null && img != null) drawRain(p, img, shown.grid)
            drawHydro(p, vm.layers, s.layers, measurer, stations)
            ui.point?.let { pt ->
                val o = p.toScreen(pt.lon, pt.lat)
                drawCircle(Color.White, 8f * density, o)
                drawCircle(fr.perso.debitsdoubsloue.ui.theme.Charte.Marine, 5f * density, o)
            }
        },
    ) {
        Column(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth()) {
            // Vigilance (jaune ou plus)
            ui.vigilance.filter { it.color >= 2 }.groupBy { it.period }.forEach { (period, list) ->
                val worst = list.maxOf { it.color }
                val col = when (worst) { 2 -> Color(0xFFF2C200); 3 -> Color(0xFFEF7D00); else -> Color(0xFFD32F2F) }
                val name = when (worst) { 2 -> "jaune"; 3 -> "orange"; else -> "rouge" }
                Card(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = col),
                ) {
                    Text(
                        "Vigilance $name $period – " + list.joinToString(" ; ") { v ->
                            (if (v.dept == "25") "Doubs" else "Jura") + (if (v.phenomena.isNotEmpty()) " : " + v.phenomena.joinToString(", ") else "")
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (worst == 2) Color.Black else Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            if (hasKey || ui.frames.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                        listOf(RainMode.INTENSITY to "Intensité", RainMode.CUMUL to "Cumul").forEachIndexed { i, (m, l) ->
                            SegmentedButton(
                                selected = ui.mode == m, onClick = { vm.setMode(m) },
                                shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, 2),
                                colors = androidx.compose.material3.SegmentedButtonDefaults.colors(inactiveContainerColor = Color.White.copy(alpha = 0.92f)),
                            ) { Text(l) }
                        }
                    }
                    androidx.compose.material3.IconButton(onClick = { showLayers = !showLayers }) {
                        Icon(Icons.Outlined.Layers, "Calques", tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.background(Color.White.copy(alpha = 0.92f), androidx.compose.foundation.shape.CircleShape).padding(6.dp))
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val chip = FilterChipDefaults.filterChipColors(containerColor = Color.White.copy(alpha = 0.92f))
                    if (ui.mode == RainMode.INTENSITY) {
                        listOf("AUTO" to "Auto", "AROME" to "AROME", "ARPEGE" to "ARPEGE").forEach { (k, l) ->
                            FilterChip(selected = ui.source == k, onClick = { vm.setSource(k) }, label = { Text(l) }, colors = chip)
                        }
                    } else {
                        CUMUL_PRESETS.forEach { c -> FilterChip(selected = ui.cumul == c, onClick = { vm.setCumul(c) }, label = { Text(c.label) }, colors = chip) }
                        FilterChip(selected = showOther, onClick = { showOther = !showOther }, label = { Text("Autre…") }, colors = chip)
                    }
                }
                if (ui.mode == RainMode.CUMUL && showOther) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val chip = FilterChipDefaults.filterChipColors(containerColor = Color.White.copy(alpha = 0.92f))
                        listOf(true to "Tombé", false to "Prévu").forEach { (past, l) ->
                            FilterChip(selected = ui.cumul.past == past, onClick = { vm.setCumul(ui.cumul.copy(past = past)) }, label = { Text(l) }, colors = chip)
                        }
                        listOf(1, 3, 6, 12, 24, 48, 72).forEach { h ->
                            FilterChip(selected = ui.cumul.hours == h, onClick = { vm.setCumul(ui.cumul.copy(hours = h)) }, label = { Text("$h h") }, colors = chip)
                        }
                    }
                }
            }
            if (showLayers || (!hasKey && ui.frames.isEmpty())) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val chip = FilterChipDefaults.filterChipColors(containerColor = Color.White.copy(alpha = 0.92f))
                    LAYER_LABELS.forEach { (k, l) -> FilterChip(selected = k in s.layers, onClick = { vm.toggleLayer(k) }, label = { Text(l) }, colors = chip) }
                    BaseLayer.entries.forEach { bl -> FilterChip(selected = base == bl, onClick = { vm.setBase(bl.name) }, label = { Text(bl.label) }, colors = chip) }
                }
            }
        }
        SmallFloatingActionButton(
            onClick = { map.requestFit(b[0], b[1], b[2], b[3]) },
            modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
            containerColor = Color.White,
        ) { Icon(Icons.Outlined.MyLocation, "Recentrer sur le bassin") }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            ui.point?.let { PointCard(it, ui, vm) }
            if (!hasKey && ui.frames.isEmpty()) WelcomeCard(onSettings, Modifier)
            else BottomPanel(ui, vm, hasKey, onSettings)
        }
    }
}

@Composable
private fun BottomPanel(ui: PluieUi, vm: PluieViewModel, hasKey: Boolean, onSettings: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            RainLegend(cumul = ui.mode == RainMode.CUMUL)
            if (ui.mode == RainMode.INTENSITY) {
                val f = ui.frames.getOrNull(ui.index)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    androidx.compose.material3.FilledIconButton(onClick = vm::togglePlay, enabled = ui.frames.size > 1) {
                        Icon(if (ui.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (ui.playing) "Pause" else "Lecture")
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(
                            f?.let { frameLabel(it) } ?: if (ui.busy) "Chargement…" else "Aucune image",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            f?.let { if (it.past) "Radar observé" else "Prévision ${it.source}" } ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = { vm.setSpeed(when (ui.speed) { 1f -> 2f; 2f -> 0.5f; else -> 1f }) },
                        label = { Text("× ${if (ui.speed == 0.5f) "0,5" else ui.speed.toInt().toString()}") },
                    )
                }
                if (ui.frames.size > 1) {
                    androidx.compose.material3.Slider(
                        value = ui.index.toFloat(),
                        onValueChange = { vm.setIndex(it.toInt()) },
                        valueRange = 0f..(ui.frames.size - 1).toFloat(),
                        modifier = Modifier.height(28.dp),
                    )
                }
                SourceStrip(ui.frames, ui.nowIndex, (0 until ui.loaded.coerceAtMost(ui.frames.size)).toSet())
                Row(Modifier.fillMaxWidth()) {
                    Text("−6 h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                    Text("maintenant ▲", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text("+4 j", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            } else {
                Text(
                    ui.cumulLabel ?: if (ui.busy) "Calcul du cumul…" else "",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (ui.busy || (ui.loaded < ui.frames.size && ui.frames.isNotEmpty())) {
                Text(
                    "Chargement ${ui.loaded}/${ui.frames.size} images…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            ui.message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
            if (!hasKey) {
                androidx.compose.material3.TextButton(onClick = onSettings) { Text("Ajouter la clé Météo-France pour les prévisions") }
            }
            Text(
                ui.runs.ifEmpty { "Données Météo-France" } + " · " + vm.resolutionText(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

private fun frameLabel(f: fr.perso.debitsdoubsloue.meteo.Frame): String {
    val t = fr.perso.debitsdoubsloue.util.Time
    val z = t.paris(f.end.epochSecond)
    val day = z.format(java.time.format.DateTimeFormatter.ofPattern("EEE HH:mm", java.util.Locale.FRANCE))
    val d = (f.end.epochSecond - System.currentTimeMillis() / 1000) / 60
    val rel = if (d >= 0) "+${d / 60} h ${"%02d".format(d % 60)}" else "−${-d / 60} h ${"%02d".format(-d % 60)}"
    return "$day · $rel (pas ${if (f.durationMin < 60) "${f.durationMin} min" else "${f.durationMin / 60} h"})"
}

@Composable
private fun PointCard(p: PointInfo, ui: PluieUi, vm: PluieViewModel) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Au point ${"%.3f".format(java.util.Locale.FRANCE, p.lat)} N, ${"%.3f".format(java.util.Locale.FRANCE, p.lon)} E : " +
                        (p.value?.let { "%.1f".format(java.util.Locale.FRANCE, it) + if (ui.mode == RainMode.CUMUL) " mm" else " mm/h" } ?: "—"),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.TextButton(onClick = vm::closePoint) { Text("Fermer") }
            }
            PointBars(p.bars, ui.nowIndex, ui.index)
            Text(
                listOfNotNull(
                    p.observed?.let { "Observé 6 h : ${"%.1f".format(java.util.Locale.FRANCE, it)} mm" },
                    p.forecast?.let { "Prévu 48 h : ${"%.1f".format(java.util.Locale.FRANCE, it)} mm" },
                ).joinToString(" · ").ifEmpty { "Images en cours de chargement…" },
                style = MaterialTheme.typography.bodySmall,
            )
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
