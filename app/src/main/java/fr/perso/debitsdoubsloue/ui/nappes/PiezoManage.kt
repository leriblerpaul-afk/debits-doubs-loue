package fr.perso.debitsdoubsloue.ui.nappes

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.model.PiezoDef
import fr.perso.debitsdoubsloue.data.model.PiezoNaming
import fr.perso.debitsdoubsloue.data.remote.PiezoStationDto
import fr.perso.debitsdoubsloue.ui.components.ReorderableList
import fr.perso.debitsdoubsloue.ui.manage.EditStationDialog
import fr.perso.debitsdoubsloue.ui.manage.StationFields
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.time.LocalDate

data class PiezoSearch(
    val departement: String = "25",
    val filter: String = "",
    val activeOnly: Boolean = true,
    val all: List<PiezoStationDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
) {
    val results: List<PiezoStationDto>
        get() {
            val limit = LocalDate.now().minusDays(90).toString()
            val f = norm(filter)
            return all.asSequence()
                .filter { !activeOnly || (it.dateFin ?: "") >= limit }
                .filter { f.isEmpty() || norm(listOfNotNull(it.commune, it.nappe, it.codeBss, it.bssId, it.libelle).joinToString(" ")).contains(f) }
                .sortedWith(compareByDescending<PiezoStationDto> { (it.dateFin ?: "") >= limit }.thenBy { it.commune ?: "" })
                .toList()
        }

    companion object {
        fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").trim()
    }
}

data class PiezoCandidate(val dto: PiezoStationDto, val shortName: String, val group: String)

class PiezoManageViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = application.app.piezoRepository
    val piezos: StateFlow<List<PiezoDef>?> = repo.observePiezos().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val _search = MutableStateFlow(PiezoSearch())
    val search: StateFlow<PiezoSearch> = _search.asStateFlow()
    private val _candidate = MutableStateFlow<PiezoCandidate?>(null)
    val candidate: StateFlow<PiezoCandidate?> = _candidate.asStateFlow()

    fun reorder(l: List<PiezoDef>) = viewModelScope.launch { repo.reorder(l) }
    fun remove(id: String) = viewModelScope.launch { repo.remove(id) }
    fun update(d: PiezoDef) = viewModelScope.launch { repo.update(d) }

    fun loadDepartment(dep: String) {
        val d = dep.trim().uppercase()
        if (d.isEmpty()) return
        _search.update { it.copy(departement = d, loading = true, error = null, all = emptyList()) }
        viewModelScope.launch {
            runCatching { repo.department(d) }
                .onSuccess { l -> _search.update { it.copy(all = l, loading = false, error = if (l.isEmpty()) "Aucun piézomètre dans ce département." else null) } }
                .onFailure { _search.update { it.copy(loading = false, error = "Chargement impossible (connexion ?).") } }
        }
    }

    fun setFilter(f: String) = _search.update { it.copy(filter = f) }
    fun setActiveOnly(v: Boolean) = _search.update { it.copy(activeOnly = v) }

    fun pick(d: PiezoStationDto) {
        _candidate.value = PiezoCandidate(d, PiezoNaming.shortName(d.commune, d.codeBss), PiezoNaming.group(d.nappe, d.nomDepartement ?: d.departement))
    }
    fun edit(name: String, group: String) = _candidate.update { it?.copy(shortName = name, group = group) }
    fun cancel() { _candidate.value = null }

    fun confirm(onDone: () -> Unit) {
        val c = _candidate.value ?: return
        val d = c.dto
        val def = PiezoDef(
            bssId = d.bssId, codeBss = d.codeBss, commune = d.commune ?: d.codeBss, departement = d.departement,
            nappe = d.nappe, shortName = c.shortName.trim().ifEmpty { d.commune ?: d.codeBss },
            group = c.group.trim().ifEmpty { "Autres" }, altitude = d.altitude?.toDoubleOrNull(),
            latitude = d.latitude, longitude = d.longitude,
        )
        viewModelScope.launch { repo.add(def); _candidate.value = null; onDone() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PiezoManageScreen(onBack: () -> Unit, onAdd: () -> Unit, vm: PiezoManageViewModel = viewModel()) {
    val list by vm.piezos.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<PiezoDef?>(null) }
    var deleting by remember { mutableStateOf<PiezoDef?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gérer les piézomètres") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Ajouter un piézomètre") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        val l = list ?: return@Scaffold
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Faites glisser la poignée ≡ pour changer l'ordre ; les groupes (nappes) suivent l'ordre de leur premier piézomètre.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            ReorderableList(
                items = l, itemKey = { it.bssId }, group = { it.group }, title = { it.shortName },
                subtitle = { "${it.commune}${it.departement?.let { d -> " ($d)" } ?: ""} · ${it.codeBss}" },
                onReorder = vm::reorder, onEdit = { editing = it }, onDelete = { deleting = it },
            )
            Spacer(Modifier.height(96.dp).navigationBarsPadding())
        }
    }
    editing?.let { p ->
        EditStationDialog(
            title = "Modifier le piézomètre", initialName = p.shortName, initialGroup = p.group,
            groups = list.orEmpty().map { it.group }.distinct(), subtitle = p.nappe,
            onDismiss = { editing = null },
            onConfirm = { n, g -> vm.update(p.copy(shortName = n.trim().ifEmpty { p.shortName }, group = g.trim().ifEmpty { p.group })); editing = null },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Retirer ${p.shortName} ?") },
            text = { Text("Le piézomètre disparaît de la liste ; son historique et ses seuils enregistrés sont effacés du téléphone.") },
            confirmButton = { TextButton(onClick = { vm.remove(p.bssId); deleting = null }) { Text("Retirer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
    }
}

private val DEPARTEMENTS = listOf("25", "39", "70", "90", "21", "71", "01", "68")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PiezoAddScreen(onBack: () -> Unit, vm: PiezoManageViewModel = viewModel()) {
    val s by vm.search.collectAsStateWithLifecycle()
    val list by vm.piezos.collectAsStateWithLifecycle()
    val cand by vm.candidate.collectAsStateWithLifecycle()
    val followed = list.orEmpty().map { it.bssId }.toSet()
    val focus = LocalFocusManager.current
    var otherDep by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (s.all.isEmpty()) vm.loadDepartment(s.departement) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajouter un piézomètre") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            val c = cand
            if (c != null) {
                Card(
                    Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                        Text("Ajouter ce piézomètre", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        Text("${c.dto.commune ?: ""} · ${c.dto.codeBss}", style = MaterialTheme.typography.bodyLarge)
                        c.dto.nappe?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(
                            "Mêmes écrans que les autres : situation par rapport aux années passées, chronique, statistiques.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        StationFields(c.shortName, { vm.edit(it, c.group) }, c.group, { vm.edit(c.shortName, it) }, (list.orEmpty().map { it.group } + c.group).distinct())
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                            TextButton(onClick = vm::cancel) { Text("Annuler") }
                            Button(onClick = { vm.confirm(onBack) }) { Text("Ajouter") }
                        }
                    }
                }
                return@Column
            }
            Text("Département", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(DEPARTEMENTS) { d -> FilterChip(selected = s.departement == d, onClick = { vm.loadDepartment(d) }, label = { Text(d) }) }
                item {
                    OutlinedTextField(
                        value = otherDep, onValueChange = { v -> otherDep = v.take(3); if (otherDep.length >= 2) vm.loadDepartment(otherDep) },
                        singleLine = true, placeholder = { Text("autre") }, modifier = Modifier.width(96.dp),
                    )
                }
            }
            OutlinedTextField(
                value = s.filter, onValueChange = vm::setFilter, singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                placeholder = { Text("Filtrer : commune, nappe, code BSS") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("En service uniquement", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = s.activeOnly, onCheckedChange = vm::setActiveOnly)
            }
            if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            s.error?.let { Text(it, color = EtatColors.Basses, modifier = Modifier.padding(20.dp)) }
            val results = s.results
            if (!s.loading && s.all.isNotEmpty()) {
                Text(
                    "${results.size} piézomètre(s) sur ${s.all.size} dans le département",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                items(results, key = { it.bssId }) { r ->
                    val already = r.bssId in followed
                    val active = (r.dateFin ?: "") >= LocalDate.now().minusDays(90).toString()
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = !already, role = Role.Button) { focus.clearFocus(); vm.pick(r) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.commune ?: r.codeBss, style = MaterialTheme.typography.titleSmall)
                            r.nappe?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                            Text(
                                "${r.codeBss} · ${r.dateDebut?.take(4) ?: "?"} → ${if (active) "aujourd'hui" else r.dateFin?.take(4) ?: "?"}" +
                                    (r.nbMesures?.let { " · $it mesures" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                            )
                        }
                        if (already) { Spacer(Modifier.width(8.dp)); Icon(Icons.Outlined.CheckCircle, "Déjà suivi", tint = MaterialTheme.colorScheme.secondary) }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
