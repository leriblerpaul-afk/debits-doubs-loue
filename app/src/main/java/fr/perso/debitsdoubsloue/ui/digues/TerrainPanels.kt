package fr.perso.debitsdoubsloue.ui.digues

import android.content.Intent
import android.graphics.BitmapFactory
import android.speech.RecognizerIntent
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Plumbing
import androidx.compose.material.icons.outlined.Water
import androidx.compose.material.icons.outlined.ElectricalServices
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.AddRoad
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import fr.perso.debitsdoubsloue.digues.data.RefItem
import fr.perso.debitsdoubsloue.digues.terrain.Cote
import fr.perso.debitsdoubsloue.digues.terrain.Fix
import fr.perso.debitsdoubsloue.ui.theme.Charte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ------------------------------------------------------------------ petits éléments

/** Libellés courts des 7 catégories SIRS (le libellé complet reste dans la base). */
private val catShort = mapOf(
    "1" to "Érosion externe", "2" to "Érosion interne", "3" to "Structure", "4" to "Brèche",
    "5" to "Entretien, équipements", "6" to "Autre", "7" to "Dispositif de protection",
)
/** Positions proposées en premier (codes RefPosition). */
private val positionsRapides = listOf("8", "6", "3", "4", "5", "10", "11", "7")
private val cotesRapides = listOf(Cote.RIVIERE, Cote.TERRE, Cote.CRETE, Cote.DEUX)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(items: List<Pair<String, String>>, selected: String?, enabled: Boolean = true, big: Boolean = false, onPick: (String?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (code, label) ->
            val sel = code == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) Charte.Marine else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = enabled) { onPick(if (sel) null else code) }
                    .heightIn(min = if (big) 52.dp else 44.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (sel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    style = if (big) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, color = Charte.Canard, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))

/** Urgence 0-1-2-3 : gros boutons colorés, libellé SIRS en petit dessous. */
@Composable
fun UrgenceButtons(level: Int?, urgences: List<RefItem>, enabled: Boolean = true, onPick: (Int?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        (0..3).forEach { lv ->
            val code = fr.perso.debitsdoubsloue.digues.terrain.UrgenceScale.codeFor(lv, urgences)
            val col = UrgenceColors.of(code)
            val sel = level == lv
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (sel) col else col.copy(alpha = 0.25f))
                    .border(if (sel) 3.dp else 0.dp, if (sel) Color.Black else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled) { onPick(if (sel) null else lv) }
                    .semantics { contentDescription = "Urgence $lv" }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("$lv", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (lv == 3 && sel) Color.White else Color.Black)
                Text(
                    urgences.firstOrNull { it.code == code }?.libelle?.removePrefix("Désordre devant être ")?.replace("traité ", "")?.take(28) ?: "",
                    style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2,
                    color = if (lv == 3 && sel) Color.White else Color.Black, modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
    }
}

private val thumbs = LruCache<String, ImageBitmap>(80)

/** Vignette d'une photo (lecture hors du thread principal, cache mémoire). */
@Composable
fun Thumb(file: File, size: Int = 72, onClick: (() -> Unit)? = null) {
    var img by remember(file.path) { mutableStateOf(thumbs.get(file.path)) }
    LaunchedEffect(file.path) {
        if (img == null) img = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 1 })?.asImageBitmap() }.getOrNull()
        }?.also { thumbs.put(file.path, it) }
    }
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFCFD8DC)).let { if (onClick != null) it.clickable { onClick() } else it },
    ) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

// ------------------------------------------------------------------ formulaire désordre

@Composable
fun DesordreForm(vm: TerrainViewModel, ui: TerrainUi, lists: Lists, fix: Fix?, modifier: Modifier = Modifier) {
    val d = ui.draft
    val editing = d.editing != null
    var typeQuery by remember { mutableStateOf("") }
    var allTypes by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var allPositions by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { withFrameNanos { }; vm.formShown() }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { t ->
            vm.edit { it.copy(description = (it.description.trimEnd() + " " + t).trim()) }
        }
    }
    val speechIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR").putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }
    val canSpeak = remember { speechIntent.resolveActivity(ctx.packageManager) != null }

    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                val what = when (d.kind) { "SINGULARITE" -> "singularité"; "BORNE" -> "borne"; else -> "désordre" }
                Text(
                    if (editing) "Modifier : $what" else when (d.kind) { "SINGULARITE" -> "Nouvelle singularité"; "BORNE" -> "Nouvelle borne"; else -> "Nouveau désordre" },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Charte.Marine, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = vm::cancel) { Icon(Icons.Outlined.Close, "Fermer sans enregistrer") }
            }
            // position et repérage
            val where = when (d.placement) {
                "GPS" -> "Ma position GPS" + (d.precision?.let { " (± ${it.toInt()} m)" } ?: "")
                "PHOTO" -> "Position de la photo" + (d.precision?.let { " (± ${it.toInt()} m)" } ?: "")
                "CROIX" -> "Croix sur la carte"; "APPUI" -> "Appui long sur la carte"; "LIGNE" -> "Linéaire"; else -> "Position actuelle"
            }
            Text(
                where + " · " + (d.repere?.label() ?: "aucun tronçon proche (non rattaché)"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!editing) androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                listOf("DESORDRE" to "Désordre", "SINGULARITE" to "Singularité", "BORNE" to "Borne").forEachIndexed { i, (k, l) ->
                    SegmentedButton(
                        selected = d.kind == k, onClick = { vm.setKind(k) },
                        shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, 3), modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text(l) }
                }
            }
            if (!editing) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = vm::useCross) { Text("Croix") }
                TextButton(onClick = vm::placeAtGps, enabled = fix != null) { Text("GPS") }
                if (d.kind != "BORNE") TextButton(onClick = { vm.startLine() }) { Text("Linéaire…") }
            }
        }
        HorizontalDivider()
        if (d.kind == "SINGULARITE") { SingulariteBody(vm, d, lists, Modifier.weight(1f, fill = false)) }
        else if (d.kind == "BORNE") { BorneBody(vm, d, Modifier.weight(1f, fill = false)) }
        else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Label("Catégorie")
            Choices(lists.categories.map { it.code to (catShort[it.code] ?: it.libelle) }, d.categorie, big = true) { c ->
                vm.edit { it.copy(categorie = c, type = if (c != null && lists.types.firstOrNull { t -> t.code == it.type }?.parent != c) null else it.type) }
            }
            if (d.categorie != null) {
                Label("Type")
                OutlinedTextField(typeQuery, { typeQuery = it }, singleLine = true, placeholder = { Text("Chercher : terrier, point bas…") }, modifier = Modifier.fillMaxWidth())
                val types = vm.typesFor(d.categorie, typeQuery)
                val shown = if (allTypes || typeQuery.isNotBlank()) types else types.take(6)
                Column(Modifier.padding(top = 4.dp)) {
                    shown.forEach { t ->
                        val sel = t.code == d.type
                        Text(
                            t.libelle, color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp))
                                .background(if (sel) Charte.Marine else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { vm.edit { it.copy(type = if (sel) null else t.code) } }.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    if (!allTypes && typeQuery.isBlank() && types.size > 6) TextButton(onClick = { allTypes = true }) { Text("Voir les ${types.size} types") }
                }
            }
            Label("Position")
            val pos = if (allPositions) lists.positions else lists.positions.filter { it.code in positionsRapides }.sortedBy { positionsRapides.indexOf(it.code) }
            Choices(pos.map { it.code to it.libelle }, d.position) { p -> vm.edit { it.copy(position = p) } }
            if (!allPositions) TextButton(onClick = { allPositions = true }) { Text("Autres positions…") }
            Label("Côté" + if (d.repere?.cote != null && d.cote == d.repere.cote) " (proposé d'après la position)" else "")
            Choices(lists.cotes.filter { it.code in cotesRapides }.sortedBy { cotesRapides.indexOf(it.code) }.map { it.code to it.libelle.replace("Deux côtés de la digue", "Deux côtés") }, d.cote, big = true) { c -> vm.edit { it.copy(cote = c) } }
            Label("Urgence" + if ("urgence" in d.lockedObs) " (déjà notée : nouvelle observation pour la changer)" else "")
            UrgenceButtons(d.urgence, lists.urgences, enabled = "urgence" !in d.lockedObs) { u -> vm.edit { it.copy(urgence = u) } }
            Label("Origine")
            Choices(lists.origines.map { it.code to it.libelle }, d.origine, enabled = "origine" !in d.lockedObs, big = true) { o -> vm.edit { it.copy(origine = o) } }
            Label("Description")
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(d.description, { t -> vm.edit { it.copy(description = t) } }, modifier = Modifier.weight(1f), minLines = 2)
                if (canSpeak) IconButton(onClick = { runCatching { speech.launch(speechIntent) } }) { Icon(Icons.Outlined.Mic, "Dicter la description", tint = Charte.Marine) }
            }
            Label("Photos")
            PhotoRow(vm, d)
            TextButton(onClick = { details = !details }) { Text(if (details) "Moins de détails" else "Plus de détails") }
            if (details) {
                Label("Suite à apporter")
                Choices(lists.suites.map { it.code to it.libelle }, d.suite, enabled = "suite" !in d.lockedObs) { s -> vm.edit { it.copy(suite = s) } }
                if (!editing) {
                    Label("Dimensions (m)")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(d.longueur, { t -> vm.edit { it.copy(longueur = t) } }, label = { Text("Longueur") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(d.largeur, { t -> vm.edit { it.copy(largeur = t) } }, label = { Text("Largeur") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(d.profondeur, { t -> vm.edit { it.copy(profondeur = t) } }, label = { Text("Profondeur") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                }
                Label("Source")
                Choices(lists.sources.map { it.code to it.libelle }, d.source) { s -> vm.edit { it.copy(source = s) } }
                OutlinedTextField(d.lieuDit, { t -> vm.edit { it.copy(lieuDit = t) } }, label = { Text("Lieu-dit") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                OutlinedTextField(d.dateDebut, { t -> vm.edit { it.copy(dateDebut = t) } }, label = { Text("Date de début (AAAA-MM-JJ)") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
        ui.duplicates?.let { dups -> DuplicateCard(vm, dups, d) }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
            val ready = editing || when (d.kind) { "SINGULARITE" -> d.classe != null; "BORNE" -> true; else -> d.categorie != null }
            if (!ready) Text(if (d.kind == "SINGULARITE") "Choisissez au moins la classe" else "Choisissez au moins la catégorie", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            else Spacer(Modifier.weight(1f))
            Button(
                onClick = { vm.save() }, enabled = ready && ui.duplicates == null,
                modifier = Modifier.height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Charte.Marine),
            ) { Text("Enregistrer", fontSize = 18.sp) }
        }
    }
}

/** Icônes des classes de singularité (gros boutons). */
private fun classIcon(c: String) = when (c) {
    "OuvrageFranchissement" -> Icons.Outlined.Agriculture
    "OuvrageHydrauliqueAssocie" -> Icons.Outlined.Tune
    "ReseauHydrauliqueFerme" -> Icons.Outlined.Plumbing
    "ReseauHydrauliqueCielOuvert" -> Icons.Outlined.Water
    "OuvrageTelecomEnergie" -> Icons.Outlined.ElectricalServices
    "ReseauTelecomEnergie" -> Icons.Outlined.Cable
    "EchelleLimnimetrique" -> Icons.Outlined.Straighten
    "VoieAcces", "VoieDigue", "OuvrageVoirie" -> Icons.Outlined.AddRoad
    "OuvrageParticulier" -> Icons.Outlined.HomeWork
    else -> Icons.Outlined.Category
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingulariteBody(vm: TerrainViewModel, d: Draft, lists: Lists, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        Label("Classe SIRS")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lists.classes.forEach { c ->
                val sel = d.classe == c.code
                Column(
                    Modifier.width(104.dp).clip(RoundedCornerShape(10.dp)).background(if (sel) Charte.Marine else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { vm.chooseClasse(if (sel) null else c.code) }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(classIcon(c.code), null, tint = if (sel) Color.White else Charte.Marine, modifier = Modifier.size(28.dp))
                    Text(c.libelle.substringBefore(" (").take(34), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 3,
                        color = if (sel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val types = vm.singTypes(d.classe)
        if (types.isNotEmpty()) {
            Label("Type")
            Choices(types.map { it.code to it.libelle }, d.stype) { t -> vm.chooseSType(t) }
        }
        Label("Libellé" + if (d.libelleAuto && d.editing == null) " (proposé)" else "")
        OutlinedTextField(d.libelle, { t -> vm.edit { it.copy(libelle = t, libelleAuto = false) } }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Label("Côté")
        Choices(lists.cotes.filter { it.code in cotesRapides }.sortedBy { cotesRapides.indexOf(it.code) }.map { it.code to it.libelle.replace("Deux côtés de la digue", "Deux côtés") }, d.cote, big = true) { c -> vm.edit { it.copy(cote = c) } }
        Label("Position")
        Choices(lists.positions.filter { it.code in positionsRapides }.sortedBy { positionsRapides.indexOf(it.code) }.map { it.code to it.libelle }, d.position) { p -> vm.edit { it.copy(position = p) } }
        Label("Description")
        OutlinedTextField(d.description, { t -> vm.edit { it.copy(description = t) } }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        Label("Dimensions (m)")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(d.largeur, { t -> vm.edit { it.copy(largeur = t) } }, label = { Text("Largeur") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(d.diametre, { t -> vm.edit { it.copy(diametre = t) } }, label = { Text("Diamètre") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        Label("Photos (facultatives)")
        PhotoRow(vm, d)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun BorneBody(vm: TerrainViewModel, d: Draft, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        Label("Libellé")
        OutlinedTextField(d.libelle, { t -> vm.edit { it.copy(libelle = t, libelleAuto = false) } }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Label("PR (m) — calculé, modifiable")
        OutlinedTextField(d.prText, { t -> vm.edit { it.copy(prText = t) } }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp).clickable { vm.edit { it.copy(fictive = !it.fictive) } }) {
            androidx.compose.material3.Switch(checked = d.fictive, onCheckedChange = { f -> vm.edit { it.copy(fictive = f) } })
            Spacer(Modifier.width(10.dp))
            Text("Borne fictive (repère sans borne physique)")
        }
        Text(
            "Après l'enregistrement, les bornes de référence (amont/aval + distance) des désordres et singularités du tronçon sont recalculées.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun PhotoRow(vm: TerrainViewModel, d: Draft) {
    val base = vm.repo.base.value ?: return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        d.photos.forEach { p ->
            Box {
                Thumb(base.photos.thumb(p.chemin))
                Icon(Icons.Outlined.Close, "Retirer la photo", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).background(Color(0x99000000), CircleShape).clickable { vm.removePendingPhoto(p) }.padding(2.dp).size(16.dp))
            }
        }
        OutlinedButton(onClick = { vm.openCamera(vm.ui.value.mode) }, modifier = Modifier.height(72.dp)) {
            Icon(Icons.Outlined.AddAPhoto, null); Spacer(Modifier.width(6.dp)); Text("Photo")
        }
    }
}

@Composable
private fun DuplicateCard(vm: TerrainViewModel, dups: List<Duplicate>, d: Draft) {
    val base = vm.repo.base.value ?: return
    val dup = dups.first()
    Card(Modifier.padding(horizontal = 10.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3CD))) {
        Column(Modifier.padding(12.dp)) {
            Text("Doublon probable : désordre ouvert du même type à ${dup.distance.toInt()} m.", fontWeight = FontWeight.Bold, color = Color.Black)
            Text("Nouvelle observation de ce désordre ?", color = Color.Black)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (dup.photo != null) Thumb(base.photos.thumb(dup.photo), 96) else Box(Modifier.size(96.dp).background(Color(0xFFE0E0E0)), contentAlignment = Alignment.Center) { Text("sans photo", style = MaterialTheme.typography.labelSmall) }
                    Text("avant", style = MaterialTheme.typography.labelSmall, color = Color.Black)
                }
                d.photos.firstOrNull()?.let { p ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { Thumb(base.photos.thumb(p.chemin), 96); Text("maintenant", style = MaterialTheme.typography.labelSmall, color = Color.Black) }
                }
            }
            Row {
                TextButton(onClick = { vm.dismissDuplicates(); vm.save(force = true) }) { Text("Non, nouveau désordre") }
                Spacer(Modifier.weight(1f))
                Button(onClick = { vm.saveAsObservation(dup) }) { Text("Oui, observation") }
            }
        }
    }
}

// ------------------------------------------------------------------ nouvelle observation

@Composable
fun ObservationForm(vm: TerrainViewModel, ui: TerrainUi, lists: Lists, modifier: Modifier = Modifier) {
    val d = ui.draft
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text("Nouvelle observation", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Charte.Marine, modifier = Modifier.weight(1f))
                IconButton(onClick = vm::cancel) { Icon(Icons.Outlined.Close, "Fermer sans enregistrer") }
            }
            Text("Date : aujourd'hui · observateur : ${vm.repo.agent.ifBlank { "(nom à régler dans les réglages Digues)" }}", style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Label("Urgence")
            UrgenceButtons(d.urgence, lists.urgences) { u -> vm.edit { it.copy(urgence = u) } }
            Label("Évolution")
            Choices(lists.evolutions.map { it.code to it.libelle }, d.evolution, big = true) { e -> vm.edit { it.copy(evolution = e) } }
            Label("Suite à apporter")
            Choices(lists.suites.map { it.code to it.libelle }, d.suite) { s -> vm.edit { it.copy(suite = s) } }
            Label("Description")
            OutlinedTextField(d.description, { t -> vm.edit { it.copy(description = t) } }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Label("Photos")
            PhotoRow(vm, d)
        }
        Row(Modifier.padding(14.dp).navigationBarsPadding()) {
            Spacer(Modifier.weight(1f))
            Button(onClick = vm::saveObservation, modifier = Modifier.height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Charte.Marine)) { Text("Enregistrer", fontSize = 18.sp) }
        }
    }
}

// ------------------------------------------------------------------ fiche désordre

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesordreSheetCard(vm: TerrainViewModel, s: DesordreSheet, ui: TerrainUi, lists: Lists, modifier: Modifier = Modifier, onDocs: (() -> Unit)? = null) {
    val base = vm.repo.base.value ?: return
    val isDes = s.table == "desordre"
    Card(modifier.padding(8.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp).heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(s.categorie, style = MaterialTheme.typography.labelMedium, color = Charte.Canard)
                    Text(s.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = vm::closeSheet) { Icon(Icons.Outlined.Close, "Fermer la fiche") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isDes) Badge(s.statutLabel, if (s.statut == "CLOS") Color(0xFF616161) else Charte.Vert.copy(red = 0.35f))
                if (s.missing.isNotEmpty()) Badge("À compléter : " + s.missing.joinToString(", "), Color(0xFFE65100))
                if (s.aVerifier != null) Badge("À vérifier", Color(0xFFC62828))
            }
            s.repere?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) } ?: Text("Non rattaché à un tronçon", style = MaterialTheme.typography.bodySmall, color = Color(0xFFC62828))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                if (isDes) Button(onClick = vm::startObservation) { Text("+ Observation") }
                OutlinedButton(onClick = vm::startEdit) { Text("Modifier") }
                OutlinedButton(onClick = vm::startMove) { Text("Déplacer") }
                if (s.table != "borne") OutlinedButton(onClick = vm::openCameraForSheet) { Icon(Icons.Outlined.AddAPhoto, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Photo") }
                if (isDes) OutlinedButton(onClick = vm::toggleStatusEdit) { Text("Statut") }
                OutlinedButton(onClick = vm::showHistory) { Text("Historique") }
                onDocs?.let { OutlinedButton(onClick = it) { Text("Documents") } }
                if (vm.canDelete()) OutlinedButton(onClick = { vm.askDelete(true) }) { Text("Supprimer") }
            }
            if (ui.statusEdit) {
                var dateFin by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(10.dp)) {
                        Choices(lists.statuts.map { it.code to it.libelle }, s.statut) { st -> if (st != null && st != "CLOS") vm.setStatus(st, null) }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                            OutlinedTextField(dateFin, { dateFin = it }, label = { Text("Date de fin") }, singleLine = true, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { vm.setStatus("CLOS", dateFin) }, enabled = dateFin.isNotBlank()) { Text("Clore") }
                        }
                    }
                }
            }
            if (ui.confirmDelete) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(10.dp)) {
                    Text("Supprimer cet objet ? Il restera dans la base, marqué supprimé, et la suppression sera tracée.", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { vm.askDelete(false) }) { Text("Non") }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = vm::delete, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Oui, supprimer") }
                    }
                }
            }
            s.rows.forEach { r ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text(r.label, Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(r.value, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!isDes && s.photos.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                s.photos.forEach { p -> Thumb(base.photos.thumb(p.chemin), 84) { vm.showPhoto(p) } }
            }
            if (isDes) Text("Observations (${s.observations.size})", style = MaterialTheme.typography.titleSmall, color = Charte.Marine, modifier = Modifier.padding(top = 8.dp))
            // frise chronologique : la plus récente en haut, photos côte à côte
            s.observations.forEach { o ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(UrgenceColors.of(fr.perso.debitsdoubsloue.digues.terrain.UrgenceScale.codeFor(o.level ?: -1, lists.urgences)).takeIf { o.level != null } ?: Color(0xFFE0E0E0)), contentAlignment = Alignment.Center) {
                        Text(o.level?.toString() ?: "–", fontWeight = FontWeight.Bold, color = if (o.level == 3) Color.White else Color.Black)
                    }
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(o.date, style = MaterialTheme.typography.labelLarge)
                        if (o.label.isNotBlank()) Text(o.label, style = MaterialTheme.typography.bodySmall)
                        if (o.photos.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            o.photos.forEach { p -> Thumb(base.photos.thumb(p.chemin), 84) { vm.showPhoto(p) } }
                        }
                    }
                }
            }
            s.history?.let { h ->
                Text("Historique", style = MaterialTheme.typography.titleSmall, color = Charte.Marine, modifier = Modifier.padding(top = 8.dp))
                h.forEach { l ->
                    Text(
                        "${l.at.take(16).replace('T', ' ')} · ${l.operation}" + (if (l.by.isNotBlank()) " · ${l.by}" else "") + (l.detail?.let { "\n   $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
    ui.photo?.let { p -> PhotoViewer(vm, p, lists, base.photos.file(p.chemin)) }
}

/** Photo en grand : légende, côté, orientation modifiables ; retirer (suppression logique). */
@Composable
private fun PhotoViewer(vm: TerrainViewModel, p: PhotoRef, lists: Lists, file: File) {
    var legende by remember(p.uuid) { mutableStateOf(p.legende ?: "") }
    var cote by remember(p.uuid) { mutableStateOf(p.cote) }
    var orientation by remember(p.uuid) { mutableStateOf(p.orientation) }
    var confirm by remember(p.uuid) { mutableStateOf(false) }
    Card(Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp), colors = CardDefaults.cardColors(containerColor = Color.Black)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Photo", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.showPhoto(null) }) { Icon(Icons.Outlined.Close, "Fermer la photo", tint = Color.White) }
            }
            Box(Modifier.fillMaxWidth().height(320.dp)) { Thumb(file, 360) }
            Card(Modifier.padding(top = 8.dp)) {
                Column(Modifier.padding(10.dp)) {
                    OutlinedTextField(legende, { legende = it }, label = { Text("Légende") }, modifier = Modifier.fillMaxWidth())
                    Label("Côté")
                    Choices(lists.cotes.filter { it.code in cotesRapides }.map { it.code to it.libelle.replace("Deux côtés de la digue", "Deux côtés") }, cote) { cote = it }
                    Label("Orientation")
                    Choices(lists.orientations.filter { it.code != "99" }.map { it.code to it.libelle }, orientation) { orientation = it }
                    Row(Modifier.padding(top = 8.dp)) {
                        if (!confirm) TextButton(onClick = { confirm = true }) { Text("Retirer la photo", color = MaterialTheme.colorScheme.error) }
                        else TextButton(onClick = { vm.removePhoto(p) }) { Text("Confirmer le retrait", color = MaterialTheme.colorScheme.error) }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = { vm.updatePhoto(p, legende, cote, orientation) }) { Text("Enregistrer") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Badge(t: String, c: Color) =
    Text(t, color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c).padding(horizontal = 8.dp, vertical = 3.dp))

// ------------------------------------------------------------------ appareil photo (CameraX)

@Composable
fun CameraOverlay(onShot: (File) -> Unit, onClose: () -> Unit, onStreaming: () -> Unit) {
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(ctx).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }
    DisposableEffect(owner) {
        runCatching { controller.bindToLifecycle(owner) }
        onDispose { runCatching { controller.unbind() } }
    }
    var busy by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PreviewView(c).apply {
                    this.controller = controller
                    previewStreamState.observe(owner) { st -> if (st == PreviewView.StreamState.STREAMING) onStreaming() }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).padding(16.dp).background(Color(0x88000000), CircleShape)) {
            Icon(Icons.Outlined.Close, "Fermer l'appareil photo", tint = Color.White)
        }
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp).size(84.dp).clip(CircleShape).background(if (busy) Color.Gray else Color.White)
                .border(4.dp, Charte.Turquoise, CircleShape)
                .clickable(enabled = !busy) {
                    busy = true
                    val f = File(ctx.cacheDir, "prise_${System.nanoTime()}.jpg")
                    controller.takePicture(
                        androidx.camera.core.ImageCapture.OutputFileOptions.Builder(f).build(), ContextCompat.getMainExecutor(ctx),
                        object : androidx.camera.core.ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(r: androidx.camera.core.ImageCapture.OutputFileResults) { busy = false; onShot(f) }
                            override fun onError(e: androidx.camera.core.ImageCaptureException) { busy = false }
                        },
                    )
                }
                .semantics { contentDescription = "Prendre la photo" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.PhotoCamera, null, tint = Charte.Marine, modifier = Modifier.size(36.dp)) }
    }
}

// ------------------------------------------------------------------ à compléter

@Composable
fun ToCompletePanel(vm: TerrainViewModel, items: List<fr.perso.debitsdoubsloue.digues.terrain.ToComplete>, onGo: (Double, Double, String) -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.padding(top = 6.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.96f))) {
        Column(Modifier.padding(10.dp).heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("À compléter (${items.size})", style = MaterialTheme.typography.titleSmall, color = Charte.Marine, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.showToComplete(false) }) { Icon(Icons.Outlined.Close, "Fermer la liste", tint = Color.Black) }
            }
            if (items.isEmpty()) Text("Tout est complet.", color = Color.Black)
            items.take(200).forEach { t ->
                Column(Modifier.fillMaxWidth().clickable { val ll = vm.toLonLat(t.x, t.y); onGo(ll[0], ll[1], t.uuid) }.padding(vertical = 6.dp)) {
                    Text(t.label, color = Color.Black, style = MaterialTheme.typography.bodyMedium)
                    Text("Manque : " + t.missing.joinToString(", "), color = Color(0xFFE65100), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
