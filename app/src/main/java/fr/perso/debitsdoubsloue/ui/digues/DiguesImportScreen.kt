package fr.perso.debitsdoubsloue.ui.digues

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.digues.io.Target

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiguesImportScreen(onBack: () -> Unit, vm: DiguesToolsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) vm.pick(uris) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Importer des couches") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            ui.busy?.let { Column(Modifier.padding(16.dp)) { Text(it); LinearProgressIndicator(Modifier.fillMaxWidth()) } }
            ui.message?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            DSection("1. Choisir les fichiers") {
                Text(
                    "Un GeoPackage (.gpkg), ou un shapefile : sélectionnez ensemble le .shp, le .dbf, le .prj (et le .cpg s'il existe), ou un .zip qui les contient. " +
                        "Ordre conseillé : systèmes d'endiguement, puis digues, tronçons et enfin bornes (pour le rattachement automatique).",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { pick.launch(arrayOf("*/*")) }, enabled = ui.busy == null) { Text("Choisir…") }
            }
            if (ui.layers.isNotEmpty()) DSection("2. Couche à importer") {
                ui.layers.forEach { l ->
                    Row(Modifier.fillMaxWidth().clickable { vm.chooseLayer(l) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = ui.layer === l, onClick = { vm.chooseLayer(l) })
                        Column {
                            Text(l.name, fontWeight = FontWeight.SemiBold)
                            val kind = when { l.isPoint -> "points"; l.isLine -> "lignes"; l.isPolygon -> "polygones"; else -> "?" }
                            Text("${l.features.size} $kind · ${l.fields.size} champs · " + (l.epsg?.let { "EPSG:$it" } ?: "projection inconnue"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            val l = ui.layer; val m = ui.mapping
            if (l != null && m != null) DSection("3. Correspondance des champs") {
                Text("Type d'objet", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth()) {
                    Target.entries.forEach { t -> FilterChip(selected = m.target == t, onClick = { vm.setTarget(t) }, label = { Text(t.label.substringBefore(' ').removeSuffix("s")) }, modifier = Modifier.padding(end = 4.dp)) }
                }
                if (m.target == Target.DESORDRE || m.target == Target.SINGULARITE) {
                    val names = if (m.target == Target.DESORDRE) fr.perso.debitsdoubsloue.digues.io.DesordreImport.fieldNames else fr.perso.debitsdoubsloue.digues.io.SingulariteImport.fieldNames
                    val labels = if (m.target == Target.DESORDRE) fr.perso.debitsdoubsloue.digues.io.DesordreImport.fieldLabels else fr.perso.debitsdoubsloue.digues.io.SingulariteImport.fieldLabels
                    Text(
                        "Correspondance automatique d'après les noms de colonnes. Les colonnes « …_libelle » (relecture QGIS) sont ignorées ; " +
                            "les autres colonnes non prévues sont gardées dans la description (« clé : valeur »). Codes SIRS vérifiés : une valeur inconnue est laissée vide et signalée.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    names.forEach { k ->
                        FieldPicker(labels[k] ?: k, l.fields, m.fields[k]) { vm.setMapping(m.copy(fields = m.fields + (k to it))) }
                    }
                    Text("Rattachement : tronçon indiqué, sinon le plus proche à moins de ${ui.importDistance.toInt()} m (réglable dans les réglages Digues).", style = MaterialTheme.typography.bodySmall)
                    ImportButton(ui, vm, "Importer ${l.features.size} ${if (m.target == Target.DESORDRE) "désordres" else "singularités"}")
                    return@DSection
                }
                FieldPicker("Nom (libellé)", l.fields, m.libelle) { vm.setMapping(m.copy(libelle = it)) }
                FieldPicker("Identifiant d'origine", l.fields, m.code) { vm.setMapping(m.copy(code = it)) }
                if (m.target != Target.SYSTEME) {
                    val parent = when (m.target) { Target.DIGUE -> "Système d'endiguement (nom ou id)"; Target.TRONCON -> "Digue (nom ou id)"; else -> "Tronçon (nom ou id) — sinon le plus proche" }
                    FieldPicker(parent, l.fields, m.parent) { vm.setMapping(m.copy(parent = it)) }
                }
                if (m.target == Target.BORNE) FieldPicker("PR (m) — sinon calculé", l.fields, m.pr) { vm.setMapping(m.copy(pr = it)) }
                FieldPicker("Commentaire", l.fields, m.commentaire) { vm.setMapping(m.copy(commentaire = it)) }
                Text("Les autres champs ne sont pas repris ; la géométrie est convertie en Lambert-93.", style = MaterialTheme.typography.bodySmall)
                ImportButton(ui, vm, "Importer ${l.features.size} objets")
            }
            ui.result?.let { r ->
                r.warningTitle()?.let { title -> ImportWarnings(title, r.warnings, r.warningCount) }
                DSection("Résultat") {
                    Text("${r.imported} objets importés, ${r.linked} rattachés." + if (r.updated + r.unchanged > 0) " Mise à jour par uuid : ${r.summary()}." else "")
                    if (!r.hasWarnings) Text("Aucun avertissement.", style = MaterialTheme.typography.bodySmall)
                    Text("En cas d'erreur, l'import peut être annulé dans les réglages Digues (« Annuler un import »).", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onBack) { Text("Voir sur la carte") }
                }
            }
            Spacer(Modifier.padding(16.dp))
        }
    }
}

/** Bouton d'import ; pour un fichier avec uuid, résumé « modifiés / nouveaux / supprimés » à confirmer d'abord. */
@Composable
private fun ImportButton(ui: ToolsUi, vm: DiguesToolsViewModel, label: String) {
    val hasUuid = ui.layer?.fields?.any { it.equals("uuid", true) } == true
    val p = ui.preview
    if (p == null) {
        if (hasUuid) Text("Ce fichier contient une colonne « uuid » : les objets déjà présents seront mis à jour, pas recréés.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = vm::runImport, enabled = ui.busy == null) { Text(if (hasUuid) "Comparer avec la base…" else label) }
        return
    }
    androidx.compose.material3.Card(
        Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Avant d'appliquer : ${p.summary()}", fontWeight = FontWeight.Bold)
            if (p.hasWarnings) Text("${p.warningCount} avertissement(s) : ils seront détaillés après l'import.", style = MaterialTheme.typography.bodySmall)
            Row {
                androidx.compose.material3.TextButton(onClick = vm::cancelPreview) { Text("Annuler") }
                Spacer(Modifier.weight(1f))
                Button(onClick = vm::runImport, enabled = ui.busy == null) { Text("Appliquer") }
            }
        }
    }
}

/** Bandeau d'avertissements bien visible (couleur d'erreur, icône, liste complète). */
@Composable
private fun ImportWarnings(title: String, warnings: List<String>, total: Int) {
    androidx.compose.material3.Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(androidx.compose.material.icons.Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(top = 4.dp)) }
            if (total > warnings.size) Text("… et ${total - warnings.size} autres du même genre.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
private fun FieldPicker(label: String, fields: List<String>, value: String?, onChange: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(150.dp), style = MaterialTheme.typography.bodySmall)
        Box {
            OutlinedButton(onClick = { open = true }) { Text(value ?: "(aucun)") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("(aucun)") }, onClick = { onChange(null); open = false })
                fields.forEach { f -> DropdownMenuItem(text = { Text(f) }, onClick = { onChange(f); open = false }) }
            }
        }
    }
}
