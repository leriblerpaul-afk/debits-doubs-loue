package fr.perso.debitsdoubsloue.ui.manage

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.data.model.StationDef

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageScreen(onBack: () -> Unit, onAdd: () -> Unit, vm: ManageViewModel = viewModel()) {
    val stations by vm.stations.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<StationDef?>(null) }
    var deleting by remember { mutableStateOf<StationDef?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gérer les stations") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Outlined.Add, null) },
                text = { Text("Ajouter une station") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = stations ?: return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Faites glisser la poignée ≡ pour changer l'ordre (sur l'accueil, les cours d'eau suivent l'ordre de leur première station).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            ReorderableList(
                stations = list,
                onReorder = vm::reorder,
                onEdit = { editing = it },
                onDelete = { deleting = it },
            )
            Spacer(Modifier.height(96.dp).navigationBarsPadding())
        }
    }

    editing?.let { st ->
        EditStationDialog(
            title = "Modifier la station",
            initialName = st.shortName,
            initialGroup = st.group,
            groups = stations.orEmpty().map { it.group }.distinct(),
            subtitle = st.label,
            onDismiss = { editing = null },
            onConfirm = { name, group ->
                vm.update(st.copy(shortName = name.trim().ifEmpty { st.shortName }, group = group.trim().ifEmpty { st.group }))
                editing = null
            },
        )
    }
    deleting?.let { st ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Retirer ${st.shortName} ?") },
            text = { Text("La station disparaît de l'accueil. Son archive locale, ses chroniques et ses statistiques en mémoire sont effacées (vous pourrez la rajouter plus tard).") },
            confirmButton = { TextButton(onClick = { vm.remove(st.codeStation); deleting = null }) { Text("Retirer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
    }
}

/** Liste réordonnable par glisser-déposer (poignée), avec actions d'accessibilité Monter/Descendre. */
@Composable
private fun ReorderableList(
    stations: List<StationDef>,
    onReorder: (List<StationDef>) -> Unit,
    onEdit: (StationDef) -> Unit,
    onDelete: (StationDef) -> Unit,
) {
    var items by remember(stations) { mutableStateOf(stations) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<String, Int>() }

    fun move(from: Int, to: Int) {
        if (to !in items.indices || from == to) return
        items = items.toMutableList().apply { add(to, removeAt(from)) }
    }

    Column(Modifier.padding(horizontal = 12.dp)) {
        items.forEachIndexed { index, st ->
            key(st.codeStation) {
                val isDragging = dragging == st.codeStation
                val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "elev")
                val showGroup = index == 0 || items[index - 1].group != st.group
                Column(
                    Modifier
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) offset else 0f }
                        .onSizeChanged { heights[st.codeStation] = it.height },
                ) {
                    if (showGroup) {
                        Text(
                            st.group,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
                        )
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction("Monter") {
                                        val i = items.indexOf(st); move(i, i - 1); onReorder(items); true
                                    },
                                    CustomAccessibilityAction("Descendre") {
                                        val i = items.indexOf(st); move(i, i + 1); onReorder(items); true
                                    },
                                )
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.DragHandle,
                                contentDescription = "Déplacer ${st.shortName}",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier
                                    .size(44.dp)
                                    .padding(10.dp)
                                    .pointerInput(st.codeStation) {
                                        detectDragGestures(
                                            onDragStart = { dragging = st.codeStation; offset = 0f },
                                            onDragEnd = { dragging = null; offset = 0f; onReorder(items) },
                                            onDragCancel = { dragging = null; offset = 0f; onReorder(items) },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                offset += amount.y
                                                val i = items.indexOfFirst { it.codeStation == st.codeStation }
                                                if (offset > 0 && i < items.lastIndex) {
                                                    val h = heights[items[i + 1].codeStation] ?: 0
                                                    if (h > 0 && offset > h / 2f) { move(i, i + 1); offset -= h }
                                                } else if (offset < 0 && i > 0) {
                                                    val h = heights[items[i - 1].codeStation] ?: 0
                                                    if (h > 0 && -offset > h / 2f) { move(i, i - 1); offset += h }
                                                }
                                            },
                                        )
                                    },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(st.shortName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    st.label + if (!st.hasDischarge) " · hauteur seule" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onEdit(st) }) { Icon(Icons.Outlined.Edit, "Modifier ${st.shortName}") }
                            IconButton(onClick = { onDelete(st) }) {
                                Icon(Icons.Outlined.DeleteOutline, "Retirer ${st.shortName}", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Saisie du nom court et du groupe (cours d'eau), avec les groupes existants en raccourci. */
@Composable
fun EditStationDialog(
    title: String,
    initialName: String,
    initialGroup: String,
    groups: List<String>,
    subtitle: String?,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
    confirmLabel: String = "Enregistrer",
    confirmEnabled: Boolean = true,
    extra: @Composable () -> Unit = {},
) {
    // (Utilisé pour la modification d'une station existante.)
    var name by remember { mutableStateOf(initialName) }
    var group by remember { mutableStateOf(initialGroup) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                extra()
                StationFields(name, { name = it }, group, { group = it }, groups)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name, group) }, enabled = confirmEnabled) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Champs nom court + groupe, avec les groupes existants en raccourci. */
@Composable
fun StationFields(
    name: String,
    onName: (String) -> Unit,
    group: String,
    onGroup: (String) -> Unit,
    groups: List<String>,
) {
    androidx.compose.material3.OutlinedTextField(
        value = name, onValueChange = onName, singleLine = true,
        label = { Text("Nom court (affiché sur l'accueil)") },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    androidx.compose.material3.OutlinedTextField(
        value = group, onValueChange = onGroup, singleLine = true,
        label = { Text("Groupe (cours d'eau)") },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    if (groups.isNotEmpty()) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) {
            groups.forEach { g ->
                androidx.compose.material3.FilterChip(selected = g == group, onClick = { onGroup(g) }, label = { Text(g) })
            }
        }
    }
}
