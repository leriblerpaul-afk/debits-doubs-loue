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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.AddLocationAlt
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
fun DiguesScreen(
    onSettings: () -> Unit, onImport: () -> Unit, onDocuments: (String?, String?) -> Unit = { _, _ -> },
    vm: DiguesViewModel = viewModel(), terrain: TerrainViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tui by terrain.ui.collectAsStateWithLifecycle()
    val lists by terrain.lists.collectAsStateWithLifecycle()
    val fix by terrain.fix.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun granted(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var hasLoc by remember { mutableStateOf(granted(android.Manifest.permission.ACCESS_FINE_LOCATION)) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val perms = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { r ->
        hasLoc = granted(android.Manifest.permission.ACCESS_FINE_LOCATION)
        if (r.values.any { it }) pending?.invoke()
        pending = null
    }
    /** Lance [action] après avoir demandé les autorisations manquantes (position, et appareil photo si besoin). */
    fun withPerms(camera: Boolean, action: () -> Unit) {
        val need = buildList {
            if (!granted(android.Manifest.permission.ACCESS_FINE_LOCATION)) { add(android.Manifest.permission.ACCESS_FINE_LOCATION); add(android.Manifest.permission.ACCESS_COARSE_LOCATION) }
            if (camera && !granted(android.Manifest.permission.CAMERA)) add(android.Manifest.permission.CAMERA)
        }
        if (need.isEmpty()) action() else { pending = action; perms.launch(need.toTypedArray()) }
    }
    // GPS et boussole actifs tant que l'onglet est affiché
    androidx.compose.runtime.DisposableEffect(hasLoc) {
        if (hasLoc) terrain.repo.position.start()
        onDispose { if (hasLoc) terrain.repo.position.stop() }
    }
    LaunchedEffect(fix) { terrain.onFix(fix) }
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    val dark = isSystemInDarkTheme()
    val map = remember { MapState(6.0, 47.1, 9.0).apply { fitTop = 120 * density; fitBottom = 60 * density } }
    // le point en cours de saisie reste visible au-dessus du formulaire (dans le tiers haut de la carte)
    LaunchedEffect(tui.draft.geom, tui.mode) {
        val g = tui.draft.geom
        if (tui.mode != Mode.FORM || g == null || map.size.height == 0) return@LaunchedEffect
        val c = g.bbox
        val ll = terrain.toLonLat((c.minX + c.maxX) / 2, (c.minY + c.maxY) / 2)
        if (map.zoom < 16.5) map.zoom = 17.5
        val z = map.zoom
        val py = fr.perso.debitsdoubsloue.ui.map.WebMercator.worldY(ll[1], z)
        val wanted = map.size.height * 0.15 // position voulue du point depuis le haut
        map.lon = ll[0]
        map.lat = fr.perso.debitsdoubsloue.ui.map.WebMercator.lat(py + map.size.height / 2.0 - wanted, z)
    }
    // cadrage demandé par le modèle (ouverture, bascule de base, après un import)
    LaunchedEffect(ui.fit?.first) {
        val e = ui.fit?.second ?: return@LaunchedEffect
        map.requestFit(e[0], e[1], e[2], e[3])
    }
    // vue modifiée → objets visibles recalculés hors du thread principal (avec délai de fin de geste)
    LaunchedEffect(map) {
        snapshotFlow { listOf(map.lon, map.lat, map.zoom, map.size.width.toDouble(), map.size.height.toDouble()) }.collect {
            if (map.size.width == 0) return@collect
            val p = map.projector()
            val (w, n) = p.toLonLat(androidx.compose.ui.geometry.Offset(0f, 0f))
            val (e, s) = p.toLonLat(androidx.compose.ui.geometry.Offset(map.size.width.toFloat(), map.size.height.toFloat()))
            vm.onCamera(w, s, e, n, map.zoom)
            terrain.center = doubleArrayOf(map.lon, map.lat)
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
            if (tui.mode == Mode.NONE) {
                val p = map.projector()
                val o = p.toScreen(lon, lat)
                val f = hitTest(p, ui.scene, o.x, o.y, 22 * density)
                when (f?.layer) {
                    DLayer.DESORDRE -> { vm.highlight(f); terrain.openSheet(f.uuid) }
                    DLayer.SINGULARITE, DLayer.BORNE -> { vm.highlight(f); terrain.openObjectSheet(f.layer.table, f.uuid) }
                    else -> { terrain.closeSheet(); vm.select(f) }
                }
                showLayers = false
            }
        },
        onLongPress = { lon, lat -> if (tui.mode == Mode.NONE || tui.mode == Mode.FORM) { terrain.closeSheet(); vm.select(null); withPerms(false) { terrain.longPress(lon, lat) } } },
        overlay = { p ->
            drawDigues(p, ui.scene, ui.selected, measurer, dark && ui.base == BaseLayer.PHOTO)
            drawTerrain(
                p, tui.draft.geom.takeIf { tui.mode == Mode.FORM || tui.mode == Mode.CROSS }, tui.draft.repere?.let { it.x to it.y },
                tui.linePoints, fix?.let { Triple(it.lon, it.lat, it.accuracy) },
            )
        },
    ) {
        if (tui.mode == Mode.CAMERA) {
            CameraOverlay(
                onShot = { f -> terrain.photoTaken(f, terrain.fix.value, terrain.repo.position.azimuth) },
                onClose = terrain::closeCamera, onStreaming = terrain::cameraOpened,
            )
            return@TileMap
        }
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
                RoundButton(Icons.Outlined.Description, "Documents") { onDocuments(null, null) }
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
            if (!ui.empty && tui.mode == Mode.NONE) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.AssistChip(
                    onClick = { terrain.showToComplete(tui.toComplete == null) }, label = { Text("À compléter") },
                    colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = panel),
                )
                if (ui.onlyVerify) androidx.compose.material3.AssistChip(
                    onClick = { vm.setOnlyVerify(false) }, label = { Text("Filtre : à vérifier ✕") },
                    colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = Color(0xFFFFCDD2)),
                )
            }
            tui.toComplete?.let { items ->
                ToCompletePanel(terrain, items, onGo = { lon, lat, uuid -> map.lon = lon; map.lat = lat; if (map.zoom < 17) map.zoom = 17.0; terrain.showToComplete(false); terrain.openSheet(uuid) })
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
        ui.fiche?.let { f ->
            if (tui.mode == Mode.NONE) {
                val ae = ui.attrEdit
                if (ae != null) AttrEditCard(ae, vm, Modifier.align(Alignment.BottomCenter))
                else FicheCard(f, onClose = { vm.select(null) }, modifier = Modifier.align(Alignment.BottomCenter),
                    onEdit = if (f.layer in listOf(DLayer.SYSTEME, DLayer.DIGUE, DLayer.TRONCON)) ({ vm.startAttrEdit() }) else null,
                    onDocs = if (f.layer in listOf(DLayer.SYSTEME, DLayer.DIGUE, DLayer.TRONCON)) ({ onDocuments(f.layer.table, f.uuid) }) else null)
            }
        }
        TerrainLayer(terrain, tui, lists, fix, map, ui, onDocuments = onDocuments, onFabPhoto = { withPerms(true) { terrain.openCamera(Mode.NONE) } }, onFabPoint = { withPerms(false) { terrain.startPoint(map.lon, map.lat) } }, onDeselect = { vm.highlight(null) })
        if (map.zoom < 12 && !ui.empty && (ui.counts[DLayer.DESORDRE] ?: 0) > 0 && ui.fiche == null && tui.mode == Mode.NONE && tui.sheet == null) {
            Text(
                "Zoomez pour voir les désordres",
                style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).background(Charte.Marine.copy(alpha = 0.85f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/** Saisie de terrain : boutons 📷 / 📍, croix, linéaire, formulaires, fiche désordre, message « Annuler ». */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TerrainLayer(
    terrain: TerrainViewModel, tui: TerrainUi, lists: Lists, fix: fr.perso.debitsdoubsloue.digues.terrain.Fix?, map: MapState, ui: DiguesUi,
    onDocuments: (String?, String?) -> Unit,
    onFabPhoto: () -> Unit, onFabPoint: () -> Unit, onDeselect: () -> Unit,
) {
    val bar = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)
    when (tui.mode) {
        Mode.CROSS, Mode.MOVE, Mode.LINE -> {
            // croix au centre : on déplace la carte dessous
            Box(Modifier.align(Alignment.Center).size(44.dp).semantics { contentDescription = "Croix de visée" }) {
                Box(Modifier.align(Alignment.Center).size(width = 44.dp, height = 3.dp).background(Color.Black))
                Box(Modifier.align(Alignment.Center).size(width = 3.dp, height = 44.dp).background(Color.Black))
                Box(Modifier.align(Alignment.Center).size(10.dp).background(Charte.Turquoise, CircleShape))
            }
            Card(bar, colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(10.dp)) {
                    when (tui.mode) {
                        Mode.LINE -> {
                            Text("Linéaire en cours : ${terrain.lineLength().toInt()} m (${tui.linePoints.size / 2} points). Marchez jusqu'à la fin, ou ajoutez des points avec la croix.", color = Color.Black, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = terrain::cancel) { Text("Annuler") }
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(onClick = { terrain.addLinePoint(map.lon, map.lat) }) { Text("Point ici") }
                                Button(onClick = { terrain.endLine(map.lon, map.lat) }, modifier = Modifier.height(52.dp)) { Text("Fin") }
                            }
                        }
                        else -> {
                            Text(if (tui.mode == Mode.MOVE) "Déplacer : placez la croix sur le nouvel emplacement." else "Placez la croix sur l'emplacement du désordre.", color = Color.Black, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = terrain::cancel) { Text("Annuler") }
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(onClick = terrain::placeAtGps, enabled = fix != null) { Text("Ma position GPS") }
                                Button(onClick = { terrain.placeAtCross(map.lon, map.lat) }, modifier = Modifier.height(52.dp)) { Text("Placer ici") }
                            }
                        }
                    }
                }
            }
        }
        Mode.FORM -> DesordreForm(terrain, tui, lists, fix, Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.72f))
        Mode.OBSERVATION -> ObservationForm(terrain, tui, lists, Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.72f))
        Mode.NONE -> {
            tui.sheet?.let { s -> DesordreSheetCard(terrain, s, tui, lists, Modifier.align(Alignment.BottomCenter), onDocs = if (s.table != "borne") ({ onDocuments(s.table, s.uuid) }) else null) }
            if (tui.sheet == null && ui.fiche == null && !ui.empty) Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End,
            ) {
                androidx.compose.material3.ExtendedFloatingActionButton(
                    onClick = onFabPhoto, containerColor = Charte.Marine, contentColor = Color.White, modifier = Modifier.height(64.dp),
                    icon = { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(30.dp)) }, text = { Text("Photo", fontSize = 18.sp) },
                )
                androidx.compose.material3.ExtendedFloatingActionButton(
                    onClick = onFabPoint, containerColor = Charte.Canard, contentColor = Color.White, modifier = Modifier.height(64.dp),
                    icon = { Icon(Icons.Outlined.AddLocationAlt, null, Modifier.size(30.dp)) }, text = { Text("Point", fontSize = 18.sp) },
                )
            }
        }
        Mode.CAMERA -> Unit
    }
    tui.saved?.let {
        Card(Modifier.align(Alignment.BottomStart).padding(12.dp), colors = CardDefaults.cardColors(containerColor = Charte.Nuit)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp)) {
                Text("Désordre enregistré", color = Color.White)
                TextButton(onClick = terrain::undoSaved) { Text("ANNULER", color = Charte.Turquoise, fontWeight = FontWeight.Bold) }
            }
        }
    }
    tui.message?.let { m ->
        Card(Modifier.align(Alignment.Center).padding(24.dp).clickable { terrain.consumeMessage() }, colors = CardDefaults.cardColors(containerColor = Charte.Marine)) {
            Text(m, color = Color.White, modifier = Modifier.padding(14.dp))
        }
        LaunchedEffect(m) { kotlinx.coroutines.delay(4000); terrain.consumeMessage() }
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
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.setShowClosed(!ui.showClosed) }) {
                Checkbox(checked = ui.showClosed, onCheckedChange = { vm.setShowClosed(it) })
                Text("Afficher les désordres clos", color = Color.Black)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.setOnlyVerify(!ui.onlyVerify) }) {
                Checkbox(checked = ui.onlyVerify, onCheckedChange = { vm.setOnlyVerify(it) })
                Text("Seulement les désordres « À vérifier »", color = Color.Black)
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

/** Attributs d'un système, d'une digue ou d'un tronçon (la géométrie se modifie dans QGIS puis se ré-importe). */
@Composable
private fun AttrEditCard(ae: AttrEdit, vm: DiguesViewModel, modifier: Modifier) {
    Card(modifier.padding(8.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp).heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Modifier : ${ae.layer.one}", style = MaterialTheme.typography.titleMedium, color = Charte.Marine, fontWeight = FontWeight.Bold)
            OutlinedTextField(ae.libelle, { t -> vm.editAttr { it.copy(libelle = t) } }, label = { Text("Libellé") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(ae.commentaire, { t -> vm.editAttr { it.copy(commentaire = t) } }, label = { Text("Commentaire") }, modifier = Modifier.fillMaxWidth())
            if (ae.layer == DLayer.TRONCON) {
                listOf(Triple("Type de tronçon", ae.typeTroncon, "RefTypeTroncon"), Triple("Typologie", ae.typologie, "RefTypologieTroncon"), Triple("Rive", ae.rive, "RefRive")).forEach { (label, value, liste) ->
                    Text(label, style = MaterialTheme.typography.labelLarge, color = Charte.Canard)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (ae.lists[liste] ?: emptyList()).forEach { r ->
                            FilterChip(selected = value == r.code, onClick = {
                                vm.editAttr { a -> val v = if (value == r.code) null else r.code; when (liste) { "RefTypeTroncon" -> a.copy(typeTroncon = v); "RefTypologieTroncon" -> a.copy(typologie = v); else -> a.copy(rive = v) } }
                            }, label = { Text(r.libelle) })
                        }
                    }
                }
                Text("La rive sert à proposer le côté (Rivière / Terre) lors des saisies.", style = MaterialTheme.typography.bodySmall)
            }
            Text("La géométrie se modifie dans QGIS (export ZIP), puis se ré-importe : l'objet est mis à jour grâce à son uuid.", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = vm::cancelAttrEdit) { Text("Annuler") }
                Spacer(Modifier.weight(1f))
                Button(onClick = vm::saveAttrEdit) { Text("Enregistrer") }
            }
        }
    }
}

@Composable
private fun FicheCard(f: Fiche, onClose: () -> Unit, modifier: Modifier, onEdit: (() -> Unit)? = null, onDocs: (() -> Unit)? = null) {
    Card(modifier.padding(8.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.layer.one, style = MaterialTheme.typography.labelMedium, color = Charte.Canard)
                    Text(f.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fermer la fiche") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                onEdit?.let { OutlinedButton(onClick = it) { Text("Modifier les attributs") } }
                onDocs?.let { OutlinedButton(onClick = it) { Icon(Icons.Outlined.Description, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Documents") } }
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
