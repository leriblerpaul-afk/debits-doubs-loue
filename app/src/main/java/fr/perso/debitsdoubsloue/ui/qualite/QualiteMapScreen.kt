package fr.perso.debitsdoubsloue.ui.qualite

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.meteo.HydroLayers
import fr.perso.debitsdoubsloue.qualite.QStation
import fr.perso.debitsdoubsloue.ui.map.BaseLayer
import fr.perso.debitsdoubsloue.ui.map.MapState
import fr.perso.debitsdoubsloue.ui.map.TileMap
import fr.perso.debitsdoubsloue.ui.pluie.drawHydro
import fr.perso.debitsdoubsloue.ui.theme.Charte
import kotlin.math.hypot

private val panel = Color.White.copy(alpha = 0.95f)

/** Couleur d'un réseau (pastilles de la carte et badges). */
fun reseauColor(r: Reseau) = when (r) { Reseau.PC -> Charte.Canard; Reseau.BIO -> Color(0xFF5E8C0A); Reseau.FISH -> Charte.Marine; Reseau.TOUS -> Charte.Nuit }

/** Carte des stations de suivi de la qualité (physico-chimie, invertébrés, poissons) du bassin du Doubs. */
@Composable
fun QualiteMapScreen(onOpen: (String) -> Unit, vm: QualiteMapViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val layers = remember { HydroLayers.load(ctx) }
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    val map = remember {
        val b = layers.bounds
        MapState((b[0] + b[2]) / 2, (b[1] + b[3]) / 2, 8.0).apply { fitTop = 120 * density; fitBottom = 40 * density; requestFit(b[0], b[1], b[2], b[3]) }
    }
    val shown = ui.shown
    TileMap(
        state = map, base = BaseLayer.GRIS, modifier = Modifier.fillMaxSize(),
        attribution = "Fond © IGN · Données Hub'Eau (Naïades, hydrobiologie, ASPE)",
        onTap = { lon, lat ->
            val p = map.projector(); val t = p.toScreen(lon, lat)
            val s = shown.minByOrNull { val o = p.toScreen(it.lon, it.lat); hypot(o.x - t.x, o.y - t.y) }
            vm.select(s?.takeIf { val o = p.toScreen(it.lon, it.lat); hypot(o.x - t.x, o.y - t.y) < 28 * density })
        },
        overlay = { p ->
            drawHydro(p, layers, setOf("basins", "rivers"), measurer, emptyList())
            val r = (if (p.zoom < 10) 4.5f else 6.5f) * density
            for (s in shown) {
                val o = p.toScreen(s.lon, s.lat)
                if (o.x < -20 || o.y < -20 || o.x > size.width + 20 || o.y > size.height + 20) continue
                val col = when (ui.reseau) {
                    Reseau.TOUS -> when { s.pc != null && (s.bio != null || s.fish != null) -> Charte.Nuit; s.pc != null -> Charte.Canard; s.bio != null -> reseauColor(Reseau.BIO); else -> Charte.Marine }
                    else -> reseauColor(ui.reseau)
                }
                drawCircle(Color.White, r + 1.8f * density, o); drawCircle(col, r, o)
            }
            ui.selected?.let { s ->
                val o = p.toScreen(s.lon, s.lat)
                drawCircle(Charte.Turquoise, r + 6 * density, o, style = Stroke(3f * density))
            }
            if (p.zoom >= 11.5) {
                val st = TextStyle(fontSize = 10.sp, color = Charte.Nuit, fontWeight = FontWeight.SemiBold)
                val placed = ArrayList<androidx.compose.ui.geometry.Rect>()
                for (s in shown) {
                    val o = p.toScreen(s.lon, s.lat)
                    if (o.x < 0 || o.y < 0 || o.x > size.width || o.y > size.height) continue
                    val m = measurer.measure(s.nom.take(30), st)
                    val rect = androidx.compose.ui.geometry.Rect(Offset(o.x + 8 * density, o.y - m.size.height / 2f), androidx.compose.ui.geometry.Size(m.size.width.toFloat(), m.size.height.toFloat()))
                    if (placed.any { it.overlaps(rect) }) continue
                    placed += rect
                    drawRect(Color.White.copy(alpha = 0.75f), rect.topLeft, rect.size)
                    drawText(m, topLeft = rect.topLeft)
                }
            }
        },
    ) {
        Column(Modifier.padding(8.dp).fillMaxWidth()) {
            OutlinedTextField(
                ui.query, vm::search, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Station, cours d'eau, commune…") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (ui.query.isNotEmpty()) IconButton(onClick = { vm.search("") }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = panel, unfocusedContainerColor = panel, focusedTextColor = Color.Black, unfocusedTextColor = Color.Black),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Reseau.entries.forEach { r ->
                    val n = when (r) { Reseau.TOUS -> ui.all.size; Reseau.PC -> ui.all.count { it.pc != null }; Reseau.BIO -> ui.all.count { it.bio != null }; Reseau.FISH -> ui.all.count { it.fish != null } }
                    FilterChip(
                        selected = ui.reseau == r, onClick = { vm.setReseau(r) }, label = { Text("${r.label} ($n)") },
                        leadingIcon = if (r != Reseau.TOUS) ({ Box(Modifier.size(10.dp).background(reseauColor(r), CircleShape)) }) else null,
                        colors = FilterChipDefaults.filterChipColors(containerColor = panel, selectedContainerColor = Charte.Marine, selectedLabelColor = Color.White),
                    )
                }
            }
            if (ui.hits.isNotEmpty()) Card(Modifier.padding(top = 4.dp).heightIn(max = 300.dp), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ui.hits.forEach { s ->
                        Column(Modifier.fillMaxWidth().clickable {
                            map.lon = s.lon; map.lat = s.lat; if (map.zoom < 12) map.zoom = 12.0
                            vm.select(s); vm.search("")
                        }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(s.nom, color = Color.Black, style = MaterialTheme.typography.bodyMedium)
                            Text(listOfNotNull(s.r, s.cm).joinToString(" · "), color = Color(0xFF546E7A), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        ui.selected?.let { s -> StationCard(s, Modifier.align(Alignment.BottomCenter), onClose = { vm.select(null) }) { onOpen(s.c) } }
    }
}

@Composable
private fun StationCard(s: QStation, modifier: Modifier, onClose: () -> Unit, onOpen: () -> Unit) {
    Card(
        modifier.padding(10.dp).fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(6.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(s.nom, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(listOfNotNull(s.r, s.cm, "station ${s.c}").joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fermer") }
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                s.pc?.let { Badge("Physico-chimie $it", reseauColor(Reseau.PC)) }
                s.bio?.let { Badge("Invertébrés $it", reseauColor(Reseau.BIO)) }
                s.fish?.let { Badge("Poissons $it", reseauColor(Reseau.FISH)) }
                Spacer(Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Voir la fiche", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun Badge(t: String, c: Color) = Text(
    t, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.background(c, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
)
