package fr.perso.debitsdoubsloue.ui.manage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.ui.theme.EtatColors
import fr.perso.debitsdoubsloue.util.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddStationScreen(onBack: () -> Unit, vm: ManageViewModel = viewModel()) {
    val search by vm.search.collectAsStateWithLifecycle()
    val stations by vm.stations.collectAsStateWithLifecycle()
    val candidate by vm.candidate.collectAsStateWithLifecycle()
    val followed = stations.orEmpty().map { it.codeStation }.toSet()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajouter une station") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = search.query,
                onValueChange = vm::setQuery,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                placeholder = { Text("Nom, commune ou n° de département") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
            )
            Text(
                "Exemples : « Ornans », « Lison », « Dole », « 39 » (toutes les stations du Jura).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            if (search.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            search.error?.let {
                Text(it, color = EtatColors.Basses, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            }
            val c = candidate
            if (c != null) {
                AddPanel(
                    c = c,
                    groups = (stations.orEmpty().map { it.group } + c.group).distinct(),
                    onEdit = vm::editCandidate,
                    onCancel = vm::cancelCandidate,
                    onConfirm = { vm.confirmCandidate(onDone = onBack) },
                )
                return@Column
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                items(search.results, key = { it.codeStation }) { r ->
                    val already = r.codeStation in followed
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !already, role = Role.Button) {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                vm.pick(r)
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.libelle ?: r.codeStation, style = MaterialTheme.typography.titleSmall)
                            val place = listOfNotNull(
                                r.coursEau,
                                r.commune?.let { c -> Format.placeName(c) + (r.departement?.let { " ($it)" } ?: "") },
                            ).joinToString(" · ")
                            Text(place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(r.codeStation, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                if (r.enService == false) {
                                    Text("station fermée", style = MaterialTheme.typography.labelSmall, color = EtatColors.Basses)
                                }
                            }
                        }
                        if (already) {
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Outlined.CheckCircle, "Déjà suivie", tint = MaterialTheme.colorScheme.secondary)
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }

}

@Composable
private fun AddPanel(
    c: Candidate,
    groups: List<String>,
    onEdit: (String, String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("Ajouter cette station", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(c.dto.libelle ?: c.dto.codeStation, style = MaterialTheme.typography.bodyLarge)
            Text(
                when (c.hasDischarge) {
                    null -> "Vérification des mesures disponibles…"
                    true -> "✓ Hauteur et débit : mêmes infos que les autres stations (direct, historique, statistiques)."
                    false -> "Station de hauteur : pas de débit mesuré (hauteurs et statistiques de hauteur uniquement)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (c.hasDischarge == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (c.hasDischarge == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            StationFields(c.shortName, { onEdit(it, c.group) }, c.group, { onEdit(c.shortName, it) }, groups)
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                androidx.compose.material3.TextButton(onClick = onCancel) { Text("Annuler") }
                androidx.compose.material3.Button(onClick = onConfirm, enabled = c.hasDischarge != null) { Text("Ajouter") }
            }
        }
    }
}
