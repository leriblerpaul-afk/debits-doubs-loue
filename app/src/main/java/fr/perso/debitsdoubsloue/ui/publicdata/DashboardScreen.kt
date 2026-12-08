package fr.perso.debitsdoubsloue.ui.publicdata

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Water
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.ui.crues.VigiColors
import fr.perso.debitsdoubsloue.ui.theme.Charte

/** Accueil « Données publiques » : 4 grandes tuiles avec un résumé en direct. */
@Composable
fun DashboardScreen(onOpen: (String) -> Unit, onSettings: () -> Unit, vm: DashboardViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Données publiques", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("Doubs et Loue · Hub'Eau, VigiCrues, Météo-France", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = vm::refresh) { Icon(Icons.Outlined.Refresh, "Actualiser le tableau de bord") }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Réglages") }
        }
        Spacer(Modifier.size(8.dp))
        s.update?.let { fr.perso.debitsdoubsloue.ui.home.UpdateBanner(it) }
        DashTile("Rivières", Icons.Outlined.Water, Charte.Canard, s.rivers) { onOpen("home") }
        DashTile("Nappes", Icons.Outlined.Layers, Charte.Vert, s.nappes) { onOpen("nappes") }
        DashTile("Crues", Icons.Outlined.Warning, s.crues?.let { VigiColors.of(it.level) } ?: Charte.Marine, s.crues, vigi = true) { onOpen("crues") }
        DashTile("Pluie", Icons.Outlined.Umbrella, Charte.Marine, s.pluie) { onOpen("pluie") }
        DashTile("Qualité de l'eau", Icons.Outlined.Science, Charte.Vert, s.qualite) { onOpen("qualite") }
        // temps des dernières mises à jour réseau (toutes les rubriques sont préchargées au lancement)
        val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as fr.perso.debitsdoubsloue.DebitsApp
        val updated by app.live.updated.collectAsStateWithLifecycle()
        val busy by app.live.busy.collectAsStateWithLifecycle()
        val names = mapOf("RIVERS" to "rivières", "NAPPES" to "nappes", "CRUES" to "crues", "RADAR" to "radar")
        val parts = fr.perso.debitsdoubsloue.data.LiveRefresh.Domain.entries.mapNotNull { d ->
            val n = names.getValue(d.name)
            when {
                d in busy -> "$n…"
                updated[d] != null -> app.live.durations[d]?.let { "$n ${"%.1f".format(it / 1000.0).replace('.', ',')} s" }
                else -> null
            }
        }
        if (parts.isNotEmpty()) Text(
            "Mise à jour : " + parts.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
        )
    }
}

@Composable
private fun DashTile(title: String, icon: ImageVector, accent: Color, tile: Tile?, vigi: Boolean = false, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).heightIn(min = 120.dp).clickable(onClick = onClick).semantics { contentDescription = "Ouvrir $title" },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).background(accent.copy(alpha = if (vigi) 1f else 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (vigi) VigiColors.on(tile?.level ?: 1) else accent, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                if (tile == null) CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = "Chargement" }, strokeWidth = 2.dp)
                else {
                    Text(tile.headline, style = MaterialTheme.typography.titleMedium, color = if (!vigi && tile.level >= 2) Color(0xFFC62828) else MaterialTheme.colorScheme.onSurface)
                    Text(tile.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
