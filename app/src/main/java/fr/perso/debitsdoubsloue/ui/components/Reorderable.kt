package fr.perso.debitsdoubsloue.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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

/** Liste réordonnable par glisser-déposer (poignée), avec actions d'accessibilité Monter/Descendre. */
@Composable
fun <T> ReorderableList(
    items: List<T>,
    itemKey: (T) -> String,
    group: (T) -> String,
    title: (T) -> String,
    subtitle: (T) -> String,
    onReorder: (List<T>) -> Unit,
    onEdit: (T) -> Unit,
    onDelete: (T) -> Unit,
) {
    val source = items
    @Suppress("NAME_SHADOWING")
    var items by remember(source) { mutableStateOf(source) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<String, Int>() }

    fun move(from: Int, to: Int) {
        if (to !in items.indices || from == to) return
        items = items.toMutableList().apply { add(to, removeAt(from)) }
    }

    Column(Modifier.padding(horizontal = 12.dp)) {
        items.forEachIndexed { index, st ->
            key(itemKey(st)) {
                val isDragging = dragging == itemKey(st)
                val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "elev")
                val showGroup = index == 0 || group(items[index - 1]) != group(st)
                Column(
                    Modifier
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) offset else 0f }
                        .onSizeChanged { heights[itemKey(st)] = it.height },
                ) {
                    if (showGroup) {
                        Text(
                            group(st),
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
                                contentDescription = "Déplacer ${title(st)}",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier
                                    .size(44.dp)
                                    .padding(10.dp)
                                    .pointerInput(itemKey(st)) {
                                        detectDragGestures(
                                            onDragStart = { dragging = itemKey(st); offset = 0f },
                                            onDragEnd = { dragging = null; offset = 0f; onReorder(items) },
                                            onDragCancel = { dragging = null; offset = 0f; onReorder(items) },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                offset += amount.y
                                                val i = items.indexOfFirst { itemKey(it) == itemKey(st) }
                                                if (offset > 0 && i < items.lastIndex) {
                                                    val h = heights[itemKey(items[i + 1])] ?: 0
                                                    if (h > 0 && offset > h / 2f) { move(i, i + 1); offset -= h }
                                                } else if (offset < 0 && i > 0) {
                                                    val h = heights[itemKey(items[i - 1])] ?: 0
                                                    if (h > 0 && -offset > h / 2f) { move(i, i - 1); offset += h }
                                                }
                                            },
                                        )
                                    },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(title(st), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    subtitle(st),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onEdit(st) }) { Icon(Icons.Outlined.Edit, "Modifier ${title(st)}") }
                            IconButton(onClick = { onDelete(st) }) {
                                Icon(Icons.Outlined.DeleteOutline, "Retirer ${title(st)}", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

