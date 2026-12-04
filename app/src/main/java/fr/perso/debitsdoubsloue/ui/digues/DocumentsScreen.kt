package fr.perso.debitsdoubsloue.ui.digues

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.digues.docs.DocInfo
import fr.perso.debitsdoubsloue.digues.docs.FileNames
import fr.perso.debitsdoubsloue.ui.theme.Charte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

private fun Context.findActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.findActivity(); else -> null }

/** Ouvre un fichier dans l'appli Android adaptée (formats autres que PDF et images). */
fun openExternally(ctx: Context, file: File, mime: String?) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: FileNames.mimeOf(file.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(i, "Ouvrir avec").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentsScreen(onBack: () -> Unit, onOpen: (DocInfo) -> Unit, vm: DocumentsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.startAdd(it) } }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.uri?.let { u ->
                vm.startAdd(u, "Numérisation_${LocalDate.now()}.pdf")
            }
        }
    }
    fun startScan() {
        val act = ctx.findActivity() ?: return
        val opts = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(opts).getStartScanIntent(act)
            .addOnSuccessListener { s -> scan.launch(IntentSenderRequest.Builder(s).build()) }
            .addOnFailureListener { /* scanner indisponible (services Google absents) : on reste sur l'ajout de fichier */ }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(ui.title, maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                OutlinedTextField(
                    ui.query, vm::setQuery, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    placeholder = { Text("Titre, type, date, mots-clés…") },
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = ui.typeFilter == null, onClick = { vm.setType(null) }, label = { Text("Tous") })
                    ui.types.forEach { t -> FilterChip(selected = ui.typeFilter == t.code, onClick = { vm.setType(if (ui.typeFilter == t.code) null else t.code) }, label = { Text(t.libelle) }) }
                }
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pick.launch(arrayOf("*/*")) }) { Icon(Icons.Outlined.UploadFile, null); Spacer(Modifier.width(6.dp)); Text("Fichier") }
                    OutlinedButton(onClick = ::startScan) { Icon(Icons.Outlined.DocumentScanner, null); Spacer(Modifier.width(6.dp)); Text("Numériser") }
                }
                if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(12.dp))
                if (!ui.loading && ui.docs.isEmpty()) Text(
                    if (ui.target != null) "Aucun document pour cet objet. Ajoutez une convention, une VTA, un plan… (fichier ou numérisation)." else "Aucun document trouvé.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp),
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(ui.docs, key = { it.uuid + (it.inheritedFrom ?: "") }) { d ->
                        DocRow(d, vm.typeLabel(d.type), d.uuid in ui.pinned, onPin = { vm.togglePin(d.uuid) }) {
                            if (d.isPdf || d.isImage) onOpen(d)
                            else d.chemin?.let { c -> vm.repo.base.value?.documents?.file(c)?.takeIf { it.exists() }?.let { f -> openExternally(ctx, f, d.mime) } }
                        }
                    }
                }
            }
            ui.form?.let { f -> DocFormCard(vm, f, ui, Modifier.align(Alignment.BottomCenter)) }
            ui.message?.let { m ->
                Card(Modifier.align(Alignment.BottomCenter).padding(16.dp).clickable { vm.consume() }, colors = CardDefaults.cardColors(containerColor = Charte.Marine)) {
                    Text(m, color = Color.White, modifier = Modifier.padding(14.dp))
                }
            }
        }
    }
}

@Composable
private fun DocRow(d: DocInfo, typeLabel: String, pinned: Boolean, onPin: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp).alpha(if (d.inheritedFrom != null) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            when { d.isPdf -> Icons.Outlined.PictureAsPdf; d.isImage -> Icons.Outlined.Image; else -> Icons.Outlined.Description }, null,
            tint = Charte.Marine, modifier = Modifier.size(34.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(d.titre, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2)
            Text(
                listOfNotNull(typeLabel, d.date, FileNames.size(d.taille).ifBlank { null }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = if (d.type == null || d.type == "A_CLASSER") Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            d.inheritedFrom?.let { Text("Hérité de : $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Icon(
            if (d.local) Icons.Outlined.OfflinePin else Icons.Outlined.CloudOff,
            if (d.local) "Disponible hors ligne" else "À télécharger", tint = if (d.local) Charte.Vert.copy(red = 0.35f) else Color.Gray, modifier = Modifier.size(20.dp),
        )
        IconButton(onClick = onPin) { Icon(Icons.Outlined.PushPin, if (pinned) "Désépingler" else "Épingler (garder sur le téléphone)", tint = if (pinned) Charte.Canard else Color.LightGray) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DocFormCard(vm: DocumentsViewModel, f: DocForm, ui: DocsUi, modifier: Modifier) {
    Card(modifier.fillMaxWidth().padding(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(8.dp)) {
        Column(Modifier.padding(14.dp).heightIn(max = 600.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ajouter un document", style = MaterialTheme.typography.titleMedium, color = Charte.Marine, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = vm::cancelForm) { Icon(Icons.Outlined.Close, "Annuler l'ajout") }
            }
            Text(f.fileName + (f.size?.let { " · " + FileNames.size(it) } ?: ""), style = MaterialTheme.typography.bodySmall)
            Text("Type", style = MaterialTheme.typography.labelLarge, color = Charte.Canard)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ui.types.forEach { t -> FilterChip(selected = f.type == t.code, onClick = { vm.editForm { it.copy(type = t.code) } }, label = { Text(t.libelle) }) }
            }
            OutlinedTextField(f.titre, { t -> vm.editForm { it.copy(titre = t) } }, label = { Text("Titre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.date, { t -> vm.editForm { it.copy(date = t) } }, label = { Text("Date (AAAA-MM-JJ)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.motsCles, { t -> vm.editForm { it.copy(motsCles = t) } }, label = { Text("Mots-clés") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Rattaché à", style = MaterialTheme.typography.labelLarge, color = Charte.Canard)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                f.links.forEach { (l, label) -> InputChip(selected = true, onClick = { vm.removeLink(l) }, label = { Text(label) }, trailingIcon = { Icon(Icons.Outlined.Close, "Retirer", Modifier.size(16.dp)) }) }
            }
            OutlinedTextField(f.objQuery, vm::searchObjects, label = { Text("Ajouter un ouvrage (nom)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            f.objHits.forEach { (l, name, kind) ->
                Text("$kind · $name", modifier = Modifier.fillMaxWidth().clickable { vm.addLink(l, "$kind · $name") }.padding(vertical = 6.dp))
            }
        }
            // boutons toujours visibles, sous la partie qui défile
            Row(Modifier.padding(top = 6.dp)) {
                TextButton(onClick = vm::cancelForm) { Text("Annuler") }
                Spacer(Modifier.weight(1f))
                Button(onClick = vm::saveForm, enabled = !ui.busy) { Text(if (ui.busy) "Copie…" else "Enregistrer") }
            }
        }
    }
}

// ------------------------------------------------------------------ lecteur

/** Lecteur intégré : PDF page par page (PdfRenderer), images avec zoom ; autres formats → appli Android adaptée. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(uuid: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val repo = ctx.app.digues
    var doc by remember { mutableStateOf<DocInfo?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var missing by remember { mutableStateOf(false) }
    LaunchedEffect(uuid) {
        doc = repo.read { it.documents.get(uuid) }
        file = repo.openDocument(uuid)
        missing = file == null
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc?.titre ?: "Document", maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                actions = { file?.let { f -> TextButton(onClick = { openExternally(ctx, f, doc?.mime) }) { Text("Ouvrir avec…") } } },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val f = file; val d = doc
            when {
                missing -> Text("Ce document n'est pas sur le téléphone.", Modifier.padding(16.dp))
                f == null || d == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
                d.isPdf -> PdfViewer(f)
                d.isImage -> ZoomImage(f)
                else -> Column(Modifier.padding(16.dp)) {
                    Text("Ce format s'ouvre dans une autre application.")
                    Button(onClick = { openExternally(ctx, f, d.mime) }) { Text("Ouvrir avec…") }
                }
            }
        }
    }
}

@Composable
private fun PdfViewer(file: File) {
    val renderer = remember(file) { runCatching { PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull() }
    DisposableEffect(renderer) { onDispose { runCatching { renderer?.close() } } }
    if (renderer == null) { Text("PDF illisible.", Modifier.padding(16.dp)); return }
    val lock = remember { Mutex() } // PdfRenderer : une seule page ouverte à la fois
    val cache = remember { LruCache<String, Bitmap>(6) }
    val count = renderer.pageCount
    val sizes = remember(renderer) { (0 until count).map { i -> renderer.openPage(i).use { it.width to it.height } } }
    var zoom by remember { mutableFloatStateOf(1f) }
    var goTo by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(Color(0xFF616161))) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Page ${list.firstVisibleItemIndex + 1} / $count", Modifier.weight(1f))
            OutlinedTextField(goTo, { goTo = it.filter(Char::isDigit) }, singleLine = true, placeholder = { Text("n°") }, modifier = Modifier.width(80.dp))
            TextButton(onClick = { goTo.toIntOrNull()?.let { p -> scope.launch { list.scrollToItem((p - 1).coerceIn(0, count - 1)) } } }) { Text("Aller") }
            TextButton(onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) }) { Text("−") }
            Text("${(zoom * 100).toInt()} %")
            TextButton(onClick = { zoom = (zoom + 0.5f).coerceAtMost(3f) }) { Text("+") }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
            val pageWidth = maxWidth * zoom
            Box(Modifier.horizontalScroll(rememberScrollState())) {
                LazyColumn(state = list, modifier = Modifier.width(pageWidth), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(count) { i ->
                        val (pw, ph) = sizes[i]
                        val target = (widthPx * zoom).toInt().coerceAtMost(2400)
                        val key = "$i@$target"
                        var bmp by remember(key) { mutableStateOf(cache.get(key)) }
                        LaunchedEffect(key) {
                            if (bmp == null) bmp = withContext(Dispatchers.IO) {
                                lock.withLock {
                                    runCatching {
                                        renderer.openPage(i).use { p ->
                                            val b = Bitmap.createBitmap(target, (target.toFloat() * ph / pw).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                            b.eraseColor(android.graphics.Color.WHITE)
                                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b
                                        }
                                    }.getOrNull()
                                }
                            }?.also { cache.put(key, it) }
                        }
                        Box(Modifier.fillMaxWidth().aspectRatio(pw.toFloat() / ph).background(Color.White)) {
                            bmp?.let { Image(it.asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomImage(file: File) {
    var bmp by remember(file) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file) {
        bmp = withContext(Dispatchers.IO) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 2400) s *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var ox by remember { mutableFloatStateOf(0f) }
    var oy by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
        detectTransformGestures { _, pan, z, _ -> scale = (scale * z).coerceIn(1f, 6f); ox += pan.x; oy += pan.y }
    }) {
        bmp?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = ox, translationY = oy), contentScale = ContentScale.Fit)
        }
    }
}
