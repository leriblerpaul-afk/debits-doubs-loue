package fr.perso.digues.ui.digues

import fr.perso.digues.app
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.digues.ui.theme.Charte

@Composable
fun DSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

private fun tableLabel(t: String) = when (t) {
    "systeme_endiguement" -> "systèmes d'endiguement"; "digue" -> "digues"; "troncon" -> "tronçons"; "borne" -> "bornes"; else -> "objets"
}

/** Mise à jour de l'appli : Releases GitHub « digues-vX.Y.Z ». */
@Composable
private fun UpdateSection() {
    val ctx = LocalContext.current
    val checker = remember { ctx.app.updates }
    var info by remember { mutableStateOf(checker.known()) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    DSection("Appli Digues ${fr.perso.digues.BuildConfig.VERSION_NAME}") {
        info?.let { i ->
            Text("Nouvelle version disponible : ${i.version}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Button(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(i.apkUrl))) } }) { Text("Télécharger") }
        }
        msg?.let { Note(it) }
        OutlinedButton(onClick = {
            msg = "Vérification…"
            scope.launch {
                msg = when (val r = checker.check()) {
                    is fr.perso.digues.data.UpdateChecker.Result.Available -> { info = r.info; null }
                    fr.perso.digues.data.UpdateChecker.Result.UpToDate -> "L'appli est à jour."
                    is fr.perso.digues.data.UpdateChecker.Result.Error -> "Vérification impossible : ${r.message}"
                }
            }
        }) { Text("Rechercher une mise à jour") }
    }
}

@Composable
private fun Note(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiguesSettingsScreen(onBack: () -> Unit, onImport: () -> Unit, vm: DiguesToolsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val pickRefs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let(vm::importRefs) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Réglages Digues & Terrain") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            ui.busy?.let { b ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Text(b, style = MaterialTheme.typography.bodySmall); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            ui.message?.let { m ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = vm::consume) { Text("OK") }
                    }
                }
            }
            UpdateSection()
            DSection("Agent") {
                OutlinedTextField(ui.agent, vm::setAgent, label = { Text("Nom ou initiales (enregistré avec chaque saisie)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Note("Reste sur ce téléphone. Chaque objet garde aussi un identifiant anonyme de l'appareil, pour la future synchronisation.")
            }
            DSection("Saisie sur le terrain") {
                Text("Aimantation sur le tronçon le plus proche", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.0 to "Non", 15.0 to "15 m", 30.0 to "30 m", 50.0 to "50 m").forEach { (v, l) ->
                        androidx.compose.material3.FilterChip(selected = ui.snapDistance == v, onClick = { vm.setSnap(v) }, label = { Text(l) })
                    }
                }
                Note("Un point saisi à cette distance d'un tronçon y est rattaché : tronçon, PR, borne de référence et côté proposé sont calculés.")
                Text("Rattachement à l'import des désordres", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(25.0, 50.0, 100.0).forEach { v -> androidx.compose.material3.FilterChip(selected = ui.importDistance == v, onClick = { vm.setImportDistance(v) }, label = { Text("${v.toInt()} m") }) }
                }
                if (ui.perf.isNotEmpty()) {
                    Text("Réactivité mesurée sur ce téléphone (dernière fois)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                    val targets = mapOf("Bouton Point → formulaire" to 500.0, "Bouton Photo → appareil photo" to 1000.0, "Enregistrement d'un désordre" to 200.0)
                    ui.perf.toSortedMap().forEach { (k, v) ->
                        val t = targets[k]
                        Row {
                            Text(k, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Text("%.0f ms".format(v) + (t?.let { " / ${it.toInt()}" } ?: ""), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                                color = if (t != null && v > t) Color(0xFFC62828) else Charte.Vert.copy(red = 0.35f))
                        }
                    }
                }
            }
            DSection("Base affichée") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !ui.demo, onClick = { vm.setDemo(false) }, shape = SegmentedButtonDefaults.itemShape(0, 2), enabled = ui.busy == null) { Text("Données de travail") }
                    SegmentedButton(selected = ui.demo, onClick = { vm.setDemo(true) }, shape = SegmentedButtonDefaults.itemShape(1, 2), enabled = ui.busy == null) { Text("Jeu de test fictif") }
                }
                Note("Le jeu de test est une rivière inventée, sans lien avec le territoire réel : il sert à la démonstration et aux mesures. Il est rangé dans un fichier séparé et ne se mélange jamais aux données de travail.")
            }
            DSection("Données") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onImport, enabled = !ui.demo) { Text("Importer des couches") }
                    OutlinedButton(onClick = { vm.exportDb(ctx) }) { Text("Exporter (ZIP)") }
                }
                Note(
                    if (ui.demo) "Passez sur « Données de travail » pour importer vos couches."
                    else "Import : GeoPackage (.gpkg) ou shapefile (.shp + .dbf + .prj, ou .zip), en Lambert-93, CC46-50 ou WGS84. " +
                        "Export : un ZIP avec le GeoPackage (Lambert-93, codes SIRS + libellés lisibles, uuid, vue « dernière observation ») et les photos, à ouvrir dans QGIS. " +
                        "Corrigé dans QGIS, il se ré-importe : les objets existants sont mis à jour grâce à leur uuid.",
                )
            }
            if (!ui.demo) DSection("Annuler un import") {
                if (ui.imports.isEmpty()) Note("Aucun import à annuler.")
                else Note("Retire de la carte tous les objets d'un import (ils restent dans la base, marqués supprimés, comme le veut le principe « rien n'est effacé »).")
                ui.imports.forEach { r ->
                    val confirming = ui.confirmUndo?.journalId == r.journalId
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.label.removePrefix("import ").substringBefore(" ("), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${r.remaining} ${tableLabel(r.table)} · ${r.at.take(16).replace('T', ' ')} (UTC)",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!confirming) TextButton(onClick = { vm.askUndo(r) }, enabled = ui.busy == null) { Text("Annuler…") }
                        }
                        if (confirming) {
                            Card(colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(
                                        "Retirer ces ${r.remaining} ${tableLabel(r.table)} de la carte ? Les objets qui leur sont rattachés (bornes, désordres…) ne sont pas touchés.",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    Row {
                                        TextButton(onClick = { vm.askUndo(null) }) { Text("Non, garder") }
                                        Spacer(Modifier.weight(1f))
                                        Button(
                                            onClick = vm::confirmUndo,
                                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        ) { Text("Oui, annuler l'import") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            DSection("Documents (conventions, VTA, plans…)") {
                Note("Sur ce téléphone : ${fr.perso.digues.digues.docs.FileNames.size(ui.docUsage.first).ifBlank { "0 o" }} dans ${ui.docUsage.second} fichier(s).")
                Text("Place maximale pour les documents", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(250_000_000L to "250 Mo", 500_000_000L to "500 Mo", 1_000_000_000L to "1 Go", 2_000_000_000L to "2 Go", 5_000_000_000L to "5 Go").forEach { (v, l) ->
                        androidx.compose.material3.FilterChip(selected = ui.docLimit == v, onClick = { vm.setDocLimit(v) }, label = { Text(l) })
                    }
                }
                Note("Au-delà, les documents les moins récemment ouverts sont retirés du téléphone, sauf ceux épinglés. Tant que le travail en équipe (Drive partagé) n'est pas activé, aucun document n'est retiré : le téléphone en a le seul exemplaire. La liste des types de documents se modifie avec les listes de référence (export / import CSV, liste « LocalTypeDocument »).")
            }
            DSection("Sauvegardes automatiques") {
                Note("Une copie de la base de travail chaque jour, les 7 dernières sont gardées sur le téléphone (exclues des sauvegardes Google). Pensez à exporter régulièrement vers un autre support.")
                ui.backups.take(7).forEach { f -> Text("• ${f.name} (${"%.1f".format(f.length() / 1e6)} Mo)", style = MaterialTheme.typography.bodySmall) }
                if (ui.backups.isEmpty()) Note("Aucune sauvegarde pour l'instant.")
                OutlinedButton(onClick = vm::backupNow) { Text("Sauvegarder maintenant") }
            }
            DSection("Listes de référence (SIRS Digues V2)") {
                Note("${ui.refLists} listes, ${ui.refValues} valeurs (référentiel SIRS + listes propres à l'appli). Modifiables : exportez en CSV, corrigez dans un tableur, réimportez (clé = liste + code).")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.exportRefs(ctx) }) { Text("Exporter CSV") }
                    OutlinedButton(onClick = { pickRefs.launch(arrayOf("text/*", "application/octet-stream")) }) { Text("Importer CSV") }
                }
            }
            DSection("Fonds de carte hors ligne") {
                if (ui.offline.isEmpty()) Note("Aucun. Sur la carte : Couches → « Hors ligne » télécharge le fond pour la zone affichée.")
                ui.offline.forEach { o ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${o.layer.substringAfterLast('.')} : ${o.tiles} tuiles, ${"%.0f".format(o.bytes / 1e6)} Mo", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { vm.deleteOffline(o.layer) }) { Text("Supprimer") }
                    }
                }
            }
            DSection("Jeu de test et mesures de performance") {
                Note("Jeu fictif : 50 km de digues, 500 bornes, 2 000 désordres, ~3 000 observations, 5 000 photos, 30 000 parcelles.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::generateDemo, enabled = ui.busy == null) { Text(if (ui.demoExists) "Régénérer" else "Générer") }
                    Button(onClick = vm::benchmark, enabled = ui.busy == null && ui.demo) { Text("Mesurer") }
                }
                if (!ui.demo) Note("Les mesures se lancent sur le jeu de test.")
                if (ui.writeTimings.isNotEmpty()) Note("Écriture : " + ui.writeTimings.entries.joinToString(" · ") { "${it.key} ${it.value} ms" })
                ui.measures.forEach { m ->
                    val ok = m.target?.let { m.millis <= it }
                    Row {
                        Text(m.label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "%.1f ms".format(m.millis) + (m.target?.let { " / ${it.toInt()}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                            color = when (ok) { true -> Charte.Vert.copy(red = 0.35f); false -> Color(0xFFC62828); null -> MaterialTheme.colorScheme.onSurface },
                        )
                    }
                }
            }
            Spacer(Modifier.padding(16.dp))
        }
    }
}
