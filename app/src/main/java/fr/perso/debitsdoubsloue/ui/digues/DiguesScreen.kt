package fr.perso.debitsdoubsloue.ui.digues

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.digues.map.DLayer
import fr.perso.debitsdoubsloue.ui.map.BaseLayer
import fr.perso.debitsdoubsloue.ui.map.MapState
import fr.perso.debitsdoubsloue.ui.map.TileMap
import fr.perso.debitsdoubsloue.ui.theme.Charte

private val panel = Color.White.copy(alpha = 0.94f)

@Composable
fun DiguesScreen(onSettings: () -> Unit, onImport: () -> Unit, vm: DiguesViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    val dark = isSystemInDarkTheme()
    val map = remember { MapState(6.0, 47.1, 9.0).apply { fitTop = 120 * density; fitBottom = 60 * density } }
    var fitted by remember { mutableStateOf<DoubleArray?>(null) }
    LaunchedEffect(ui.extent) {
        val e = ui.extent ?: return@LaunchedEffect
        if (fitted?.contentEquals(e) != true) { fitted = e; map.requestFit(e[0], e[1], e[2], e[3]) }
    }
    // vue modifiée → objets visibles recalculés hors du thread principal (avec délai de fin de geste)
    LaunchedEffect(map) {
        snapshotFlow { listOf(map.lon, map.lat, map.zoom, map.size.width.toDouble(), map.size.height.toDouble()) }.collect {
            if (map.size.width == 0) return@collect
            val p = map.projector()
            val (w, n) = p.toLonLat(androidx.compose.ui.geometry.Offset(0f, 0f))
            val (e, s) = p.toLonLat(androidx.compose.ui.geometry.Offset(map.size.width.toFloat(), map.size.height.toFloat()))
            vm.onCamera(w, s, e, n, map.zoom)
        }
    }
    var showLayers by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var offlineAsk by remember { mutableStateOf(false) }

    TileMap(
        state = map,
        base = ui.base,
        modifier = Modifier.fillMaxSize(),
        attribution = "Fond © IGN" + if (ui.demo) " · données fictives" else "",
        onTap = { lon, lat ->
            val p = map.projector()
            val o = p.toScreen(lon, lat)
            vm.select(hitTest(p, ui.scene, o.x, o.y, 22 * density))
            showLayers = false
        },
        overlay = { p -> drawDigues(p, ui.scene, ui.selected, measurer, dark && ui.base == BaseLayer.PHOTO) },
    ) {
        Column(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (search) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it; vm.search(it) },
                        modifier = Modifier.weight(1f).background(panel, RoundedCornerShape(8.dp)),
                        singleLine = true, placeholder = { Text("Digue, tronçon, borne, parcelle…") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.search(query) }),
                        trailingIcon = { IconButton(onClick = { search = false; query = ""; vm.clearHits() }) { Icon(Icons.Outlined.Close, "Fermer la recherche") } },
                    )
                } else {
                    Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text("Digues & Terrain", style = MaterialTheme.typography.titleMedium, color = Charte.Marine, fontWeight = FontWeight.Bold)
                            val c = ui.counts
                            Text(
                                if (ui.loading) "Ouverture…" else "${c[DLayer.TRONCON] ?: 0} tronçons · ${c[DLayer.DESORDRE] ?: 0} désordres · ${c[DLayer.BORNE] ?: 0} bornes",
                                style = MaterialTheme.typography.labelMedium, color = Color(0xFF37474F),
                            )
                        }
                    }
                    RoundButton(Icons.Outlined.Search, "Rechercher") { search = true }
                }
                RoundButton(Icons.Outlined.Layers, "Couches") { showLayers = !showLayers }
                RoundButton(Icons.Outlined.Settings, "Réglages Digues") { onSettings() }
            }
            if (ui.demo) {
                Text(
                    "Jeu de test FICTIF (démonstration et mesures)",
                    style = MaterialTheme.typography.labelMedium, color = Color.Black,
                    modifier = Modifier.padding(top = 4.dp).background(Color(0xFFFFD54F), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (search && ui.hits.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.padding(top = 4.dp).heightIn(max = 280.dp)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        ui.hits.forEach { h ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    map.zoom = if (h.layer == DLayer.TRONCON || h.layer == DLayer.DIGUE) 14.5 else 17.0
                                    map.lon = h.lon; map.lat = h.lat
                                    search = false; query = ""; vm.clearHits()
                                }.padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(h.label.ifBlank { "(sans nom)" }, style = MaterialTheme.typography.bodyMedium, color = Color.Black)
                                Text(h.sub, style = MaterialTheme.typography.labelSmall, color = Color(0xFF546E7A))
                            }
                        }
                    }
                }
            }
            if (showLayers) LayersPanel(ui, vm, onFit = { ui.extent?.let { e -> map.fit(e[0], e[1], e[2], e[3]) } }, onOffline = { offlineAsk = true; showLayers = false })
            ui.download?.let { d ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.padding(top = 6.dp).fillMaxWidth()) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d, style = MaterialTheme.typography.bodySmall, color = Color.Black)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                        TextButton(onClick = vm::cancelDownload) { Text("Arrêter") }
                    }
                }
            }
            if (offlineAsk) {
                val p = map.projector()
                val (w, n) = p.toLonLat(androidx.compose.ui.geometry.Offset(0f, 0f))
                val (e, s) = p.toLonLat(androidx.compose.ui.geometry.Offset(map.size.width.toFloat(), map.size.height.toFloat()))
                var zMax by remember { mutableIntStateOf(16) }
                val (n1, bytes) = vm.estimate(w, s, e, n, zMax)
                Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.padding(top = 6.dp).fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Fond « ${ui.base.label} » hors ligne pour la zone affichée", style = MaterialTheme.typography.titleSmall, color = Color.Black)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(15, 16, 17, 18).forEach { zz -> FilterChip(selected = zMax == zz, onClick = { zMax = zz }, label = { Text("jusqu'au $zz") }) }
                        }
                        Text(
                            "$n1 tuiles, environ ${"%.0f".format(bytes / 1e6)} Mo." + if (n1 > fr.perso.debitsdoubsloue.digues.map.OfflineTiles.MAX_TILES) " Trop grand : zoomez ou baissez le niveau." else " Wi-Fi conseillé.",
                            style = MaterialTheme.typography.bodySmall, color = Color.Black,
                        )
                        Row {
                            TextButton(onClick = { offlineAsk = false }) { Text("Annuler") }
                            Spacer(Modifier.weight(1f))
                            Button(enabled = n1 <= fr.perso.debitsdoubsloue.digues.map.OfflineTiles.MAX_TILES, onClick = { offlineAsk = false; vm.download(w, s, e, n, zMax) }) { Text("Télécharger") }
                        }
                    }
                }
            }
            ui.message?.let { m ->
                Card(colors = CardDefaults.cardColors(containerColor = Charte.Marine), modifier = Modifier.padding(top = 6.dp).fillMaxWidth().clickable { vm.consumeMessage() }) {
                    Text(m, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }
        }
        if (ui.empty) {
            Card(Modifier.align(Alignment.Center).padding(24.dp), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Aucune donnée pour l'instant", style = MaterialTheme.typography.titleMedium, color = Charte.Marine)
                    Text(
                        "Importez vos systèmes d'endiguement, digues, tronçons et bornes (GeoPackage ou shapefile, depuis QGIS), " +
                            "ou générez le jeu de démonstration fictif dans les réglages.",
                        style = MaterialTheme.typography.bodySmall, color = Color.Black,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onImport) { Text("Importer") }
                        OutlinedButton(onClick = onSettings) { Text("Réglages") }
                    }
                }
            }
        }
        ui.fiche?.let { f -> FicheCard(f, onClose = { vm.select(null) }, modifier = Modifier.align(Alignment.BottomCenter)) }
        if (map.zoom < 12 && !ui.empty && (ui.counts[DLayer.DESORDRE] ?: 0) > 0 && ui.fiche == null) {
            Text(
                "Zoomez pour voir les désordres",
                style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).background(Charte.Marine.copy(alpha = 0.85f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, desc, tint = Charte.Marine, modifier = Modifier.background(panel, CircleShape).padding(7.dp))
    }
}

@Composable
private fun LayersPanel(ui: DiguesUi, vm: DiguesViewModel, onFit: () -> Unit, onOffline: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.padding(top = 6.dp).fillMaxWidth()) {
        Column(Modifier.padding(10.dp).heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            Text("Fond de carte", style = MaterialTheme.typography.titleSmall, color = Charte.Marine)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BaseLayer.entries.forEach { b -> FilterChip(selected = ui.base == b, onClick = { vm.setBase(b) }, label = { Text(b.label) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onOffline) { Icon(Icons.Outlined.CloudDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Hors ligne") }
                OutlinedButton(onClick = onFit) { Icon(Icons.Outlined.CropFree, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Tout voir") }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Couches", style = MaterialTheme.typography.titleSmall, color = Charte.Marine)
            DLayer.entries.reversed().forEach { l ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.toggle(l) }) {
                    Checkbox(checked = l in ui.visible, onCheckedChange = { vm.toggle(l) })
                    Text(l.label, Modifier.weight(1f), color = Color.Black)
                    Text(
                        "${ui.counts[l] ?: 0}" + if (l.minZoom > 9) " · zoom ≥ ${l.minZoom.toInt()}" else "",
                        style = MaterialTheme.typography.labelSmall, color = Color(0xFF546E7A),
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Urgence des désordres (dernière observation)", style = MaterialTheme.typography.titleSmall, color = Charte.Marine)
            UrgenceColors.legend.forEach { (code, label) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Box(Modifier.size(14.dp).background(Color.Black, CircleShape).padding(1.5.dp).background(UrgenceColors.of(code), CircleShape))
                    Text("  $label", style = MaterialTheme.typography.bodySmall, color = Color.Black)
                }
            }
            Text(
                "Affichage : ${ui.scene.total} objets à l'écran, calculés en ${ui.scene.millis} ms.",
                style = MaterialTheme.typography.labelSmall, color = Color(0xFF546E7A), modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun FicheCard(f: Fiche, onClose: () -> Unit, modifier: Modifier) {
    Card(modifier.padding(8.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.layer.one, style = MaterialTheme.typography.labelMedium, color = Charte.Canard)
                    Text(f.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fermer la fiche") }
            }
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                f.rows.forEach { r ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text(r.label, Modifier.width(130.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(r.value, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
