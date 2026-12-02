package fr.perso.debitsdoubsloue.ui.crues

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.ui.components.ReorderableList
import fr.perso.debitsdoubsloue.ui.manage.EditStationDialog
import fr.perso.debitsdoubsloue.ui.nappes.PiezoSearch
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.vigicrues.Troncon
import fr.perso.debitsdoubsloue.vigicrues.VcStation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Tronçons du bassin, proposés en premier. */
private val LOCAL = listOf("RS31", "RS32", "RS41", "RS70", "RS17", "RS18")

data class TronconUi(val t: Troncon, val expanded: Boolean = false, val stations: List<Pair<String, String>>? = null, val loading: Boolean = false)

class CruesManageViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = application.app.vigicrues
    val stations: StateFlow<List<VcStation>?> = repo.observeStations().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val followed: StateFlow<Set<String>> = repo.observeStations().map { l -> l.map { it.code }.toSet() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    private val _troncons = MutableStateFlow<List<TronconUi>>(emptyList())
    val troncons: StateFlow<List<TronconUi>> = _troncons.asStateFlow()
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()
    private val _filter = MutableStateFlow("")
    val filter: StateFlow<String> = _filter.asStateFlow()

    fun reorder(l: List<VcStation>) = viewModelScope.launch { repo.reorder(l) }
    fun remove(code: String) = viewModelScope.launch { repo.remove(code) }
    fun rename(code: String, name: String) = viewModelScope.launch { repo.rename(code, name) }

    fun loadTroncons() {
        if (_troncons.value.isNotEmpty()) return
        _status.value = "Chargement des tronçons VigiCrues…"
        viewModelScope.launch {
            val l = runCatching { repo.troncons() }.getOrDefault(emptyList())
            val sorted = l.sortedWith(compareBy<Troncon> { val i = LOCAL.indexOf(it.code); if (i < 0) 99 else i }.thenBy { it.name })
            _troncons.value = sorted.map { TronconUi(it) }
            _status.value = if (l.isEmpty()) "Chargement impossible (connexion ?)." else null
        }
    }

    fun setFilter(f: String) { _filter.value = f }

    fun toggle(code: String) {
        val cur = _troncons.value.firstOrNull { it.t.code == code } ?: return
        _troncons.update { l -> l.map { if (it.t.code == code) it.copy(expanded = !it.expanded) else it } }
        if (cur.stations == null && !cur.expanded) {
            _troncons.update { l -> l.map { if (it.t.code == code) it.copy(loading = true) else it } }
            viewModelScope.launch {
                val st = runCatching { repo.tronconStations(code) }.getOrDefault(emptyList())
                _troncons.update { l -> l.map { if (it.t.code == code) it.copy(stations = st, loading = false) else it } }
            }
        }
    }

    fun add(code: String, name: String, t: Troncon) = viewModelScope.launch { repo.add(code, name, t) }

    companion object {
        fun visible(all: List<TronconUi>, filter: String): List<TronconUi> {
            val f = PiezoSearch.norm(filter)
            return if (f.isEmpty()) all else all.filter { PiezoSearch.norm(it.t.name + " " + it.t.code).contains(f) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CruesManageScreen(onBack: () -> Unit, onAdd: () -> Unit, vm: CruesManageViewModel = viewModel()) {
    val list by vm.stations.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<VcStation?>(null) }
    var deleting by remember { mutableStateOf<VcStation?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Stations VigiCrues") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Ajouter une station") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        val l = list ?: return@Scaffold
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Stations regroupées par tronçon de vigilance. Faites glisser la poignée ≡ pour changer l'ordre.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            ReorderableList(
                items = l, itemKey = { it.code }, group = { it.tronconName }, title = { it.name },
                subtitle = { listOf(it.river, it.code).filter { s -> s.isNotBlank() }.joinToString(" · ") },
                onReorder = vm::reorder, onEdit = { editing = it }, onDelete = { deleting = it },
            )
            Spacer(Modifier.height(96.dp).navigationBarsPadding())
        }
    }
    editing?.let { s ->
        EditStationDialog(
            title = "Renommer la station", initialName = s.name, initialGroup = s.tronconName,
            groups = listOf(s.tronconName), subtitle = s.tronconName,
            onDismiss = { editing = null },
            onConfirm = { n, _ -> vm.rename(s.code, n.trim().ifEmpty { s.name }); editing = null },
        )
    }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Retirer ${s.name} ?") },
            text = { Text("La station disparaît de l'onglet Crues et ses alertes sont supprimées.") },
            confirmButton = { TextButton(onClick = { vm.remove(s.code); deleting = null }) { Text("Retirer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CruesAddScreen(onBack: () -> Unit, vm: CruesManageViewModel = viewModel()) {
    val troncons by vm.troncons.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val followed by vm.followed.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.loadTroncons() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajouter une station VigiCrues") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                value = filter, onValueChange = vm::setFilter, singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                label = { Text("Rechercher un tronçon (rivière, ville…)") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                "Choisissez un tronçon de vigilance, puis touchez + pour suivre une station. Les tronçons du Doubs et de la Loue sont en tête.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            status?.let {
                if (it.startsWith("Chargement d")) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = EtatColors.Basses, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                CruesManageViewModel.visible(troncons, filter).forEach { tu ->
                    item(key = "t-" + tu.t.code) {
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.toggle(tu.t.code) }.padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tu.t.name, style = MaterialTheme.typography.bodyLarge)
                                Text(tu.t.code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                            Icon(if (tu.expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                    }
                    if (tu.expanded) {
                        if (tu.loading) item(key = "l-" + tu.t.code) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 32.dp)) }
                        if (tu.stations?.isEmpty() == true) item(key = "e-" + tu.t.code) {
                            Text("Aucune station.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 36.dp, bottom = 8.dp))
                        }
                        items(tu.stations.orEmpty(), key = { tu.t.code + "-" + it.first }) { (code, name) ->
                            val isIn = code in followed
                            Row(Modifier.fillMaxWidth().padding(start = 36.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, style = MaterialTheme.typography.bodyMedium)
                                    Text(code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                }
                                if (isIn) {
                                    Icon(Icons.Outlined.CheckCircle, "Déjà suivie", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(12.dp))
                                } else {
                                    IconButton(onClick = { vm.add(code, name, tu.t) }) { Icon(Icons.Outlined.Add, "Suivre $name") }
                                }
                            }
                        }
                    }
                    item(key = "d-" + tu.t.code) { HorizontalDivider(Modifier.padding(horizontal = 16.dp)); Spacer(Modifier.width(0.dp)) }
                }
            }
        }
    }
}
