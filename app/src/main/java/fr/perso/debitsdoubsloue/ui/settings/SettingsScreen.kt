package fr.perso.debitsdoubsloue.ui.settings

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.perso.debitsdoubsloue.BuildConfig
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.data.Settings
import fr.perso.debitsdoubsloue.data.ThemeMode
import fr.perso.debitsdoubsloue.data.UpdateChecker
import fr.perso.debitsdoubsloue.ui.components.SectionCard
import fr.perso.debitsdoubsloue.work.Workers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    val settings: StateFlow<Settings> = app.prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private fun reschedule() = viewModelScope.launch {
        runCatching { Workers.schedule(getApplication(), app.prefs.current()) }
    }

    fun setTheme(t: ThemeMode) = viewModelScope.launch { app.prefs.setTheme(t) }
    fun setAlerts(v: Boolean) = viewModelScope.launch { app.prefs.setAlertsEnabled(v); reschedule() }
    fun setVigiLevel(v: Int) = viewModelScope.launch { app.prefs.setVigiNotifyLevel(v) }
    fun setWifiOnly(v: Boolean) = viewModelScope.launch { app.prefs.setWifiOnly(v); reschedule() }
    fun setArchive(h: Int) = viewModelScope.launch { app.prefs.setArchiveHours(h); reschedule() }

    fun recomputeStats() = viewModelScope.launch {
        Workers.computeStatsNow(getApplication(), app.prefs.current(), force = true)
        _message.value = if (app.prefs.current().wifiOnly)
            "Recalcul programmé : il se fera dès que le téléphone sera en Wi-Fi."
        else "Recalcul lancé en arrière-plan."
    }

    fun clearCache() = viewModelScope.launch {
        app.repository.clearElabCache()
        _message.value = "Chroniques et statistiques effacées. Elles seront retéléchargées au besoin."
    }

    fun checkUpdate() = viewModelScope.launch {
        _message.value = "Recherche d'une mise à jour…"
        _message.value = when (val r = app.updates.check()) {
            is UpdateChecker.Result.Available -> "Version ${r.info.version} disponible : voir la bannière sur l'accueil."
            UpdateChecker.Result.UpToDate -> "Vous avez la dernière version (${BuildConfig.VERSION_NAME})."
            is UpdateChecker.Result.Error -> "Vérification impossible : ${r.message}"
        }
    }

    fun dismissMessage() { _message.value = null }

    // ---- Météo-France
    val hasKey = app.secrets.hasKey
    private val _tests = MutableStateFlow<List<Pair<String, fr.perso.debitsdoubsloue.meteo.MeteoFranceClient.ApiStatus>>?>(null)
    val tests: StateFlow<List<Pair<String, fr.perso.debitsdoubsloue.meteo.MeteoFranceClient.ApiStatus>>?> = _tests.asStateFlow()
    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    fun saveKey(k: String) {
        if (k.isBlank()) return
        runCatching { app.secrets.save(k) }
            .onSuccess { _message.value = "Clé enregistrée (chiffrée sur le téléphone)."; testKey() }
            .onFailure { _message.value = "Impossible d'enregistrer la clé sur cet appareil." }
    }
    fun clearKey() { app.secrets.clear(); _tests.value = null; _message.value = "Clé supprimée." }
    fun testKey() = viewModelScope.launch {
        _testing.value = true
        _tests.value = runCatching { app.meteoFrance.testConnection() }.getOrNull()
        _testing.value = false
    }
    fun setOpacity(v: Float) = viewModelScope.launch { app.prefs.setRainOpacity(v) }
    fun setSource(v: String) = viewModelScope.launch { app.prefs.setRainSource(v) }
    fun setPrefetchWifi(v: Boolean) = viewModelScope.launch { app.prefs.setRainPrefetchWifiOnly(v); reschedule() }
    fun setCacheDays(v: Int) = viewModelScope.launch { app.prefs.setRainCacheDays(v) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Réglages") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            message?.let {
                SectionCard(null) {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = vm::dismissMessage, modifier = Modifier.align(Alignment.End)) { Text("OK") }
                }
            }

            DiguesTransferSection()
            MeteoFranceSection(vm, s)

            SectionCard("Apparence") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { i, t ->
                        SegmentedButton(
                            selected = s.theme == t,
                            onClick = { vm.setTheme(t) },
                            shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                        ) { Text(t.label) }
                    }
                }
            }

            SectionCard("Crues et alertes") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Alertes actives", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Le téléphone vérifie toutes les 15 minutes (≈ 1 à 5 Ko) vos seuils et la vigilance VigiCrues des tronçons suivis. " +
                                "Android peut espacer les contrôles en mode économie d'énergie.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = s.alertsEnabled, onCheckedChange = vm::setAlerts)
                }
                Spacer(Modifier.height(10.dp))
                Text("Me prévenir d'un changement de vigilance", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    listOf(2 to "Dès le jaune", 3 to "Orange et rouge", 0 to "Jamais").forEach { (l, t) ->
                        FilterChip(selected = s.vigiNotifyLevel == l, enabled = s.alertsEnabled, onClick = { vm.setVigiLevel(l) }, label = { Text(t) })
                    }
                }
            }

            SectionCard("Consommation de données") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Gros téléchargements en Wi-Fi uniquement", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Les chroniques complètes (jusqu'à un siècle de données) nécessaires aux statistiques automatiques " +
                                "attendent le Wi-Fi. Sur données mobiles, elles ne sont téléchargées que si vous ouvrez " +
                                "Historique ou Statistiques d'une station.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = s.wifiOnly, onCheckedChange = vm::setWifiOnly)
                }
                Spacer(Modifier.height(12.dp))
                Text("Archivage automatique des mesures", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Récupère les nouvelles mesures en arrière-plan pour construire l'archive au-delà des 30 jours de Hub'Eau " +
                        "(quelques Ko par station à chaque passage).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    listOf(1 to "1 h", 3 to "3 h", 6 to "6 h", 0 to "Désactivé").forEach { (h, l) ->
                        FilterChip(selected = s.archiveHours == h, onClick = { vm.setArchive(h) }, label = { Text(l) })
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Ordres de grandeur (données compressées) : ouverture de l'appli ≈ 20 à 60 Ko pour 10 stations " +
                        "(seules les nouvelles mesures sont téléchargées) ; chronique complète d'une station ≈ 100 à 300 Ko, " +
                        "d'un piézomètre ≈ 50 à 100 Ko, une seule fois ; recalcul mensuel : quelques Ko.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard("Statistiques et cache") {
                OutlinedButton(onClick = vm::recomputeStats, modifier = Modifier.fillMaxWidth()) {
                    Text("Recalculer les statistiques de toutes les stations")
                }
                OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text("Vider le cache des chroniques")
                }
                Text(
                    "L'archive locale des mesures temps réel et les valeurs officielles saisies sont conservées.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            SectionCard("Application") {
                Text("Débits Doubs-Loue · version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Application personnelle non officielle. Données : Hub'Eau (eaufrance).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = vm::checkUpdate) { Text("Rechercher une mise à jour") }
                }
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.GITHUB_REPO}/releases")),
                        )
                    }
                }) { Text("Toutes les versions (GitHub)") }
            }
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Vider le cache ?") },
            text = { Text("Les chroniques téléchargées et les statistiques calculées seront effacées, puis retéléchargées au besoin.") },
            confirmButton = { TextButton(onClick = { vm.clearCache(); confirmClear = false }) { Text("Vider") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Annuler") } },
        )
    }
}

/** Anciennes données du volet Digues (versions 2.x) : envoi vers l'appli « Digues », puis suppression. */
@Composable
private fun DiguesTransferSection() {
    val ctx = LocalContext.current
    var present by remember { mutableStateOf(fr.perso.debitsdoubsloue.data.DiguesTransfer.exists(ctx)) }
    if (!present) return
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    SectionCard("Données Digues (ancienne version)") {
        Text(
            "Le volet Digues a maintenant sa propre appli, « Digues ». Vos digues, désordres, photos et documents " +
                "(%.1f Mo) sont encore dans cette appli : envoyez-les vers « Digues », vérifiez-les, puis supprimez-les d'ici."
                    .format(java.util.Locale.FRANCE, fr.perso.debitsdoubsloue.data.DiguesTransfer.sizeMb(ctx)),
            style = MaterialTheme.typography.bodyMedium,
        )
        info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp)) }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    info = runCatching { fr.perso.debitsdoubsloue.data.DiguesTransfer.send(ctx) }.getOrElse { "Échec : ${it.message}" }
                        ?: "Envoyé : confirmez la copie dans l'appli « Digues »."
                    busy = false
                }
            }) { Text("Envoyer vers Digues") }
            if (!confirm) OutlinedButton(enabled = !busy, onClick = { confirm = true }) { Text("Supprimer") }
            else Button(
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                onClick = { scope.launch { fr.perso.debitsdoubsloue.data.DiguesTransfer.delete(ctx); present = false } },
            ) { Text("Confirmer") }
        }
        if (confirm) Text("La suppression est définitive : vérifiez d'abord que tout est bien dans l'appli « Digues ».", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun MeteoFranceSection(vm: SettingsViewModel, s: Settings) {
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val tests by vm.tests.collectAsStateWithLifecycle()
    val testing by vm.testing.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf("") }
    var showHelp by remember { mutableStateOf(!hasKey) }
    val context = LocalContext.current
    SectionCard("Météo-France (module Pluie)") {
        Text(
            if (hasKey) "✓ Clé enregistrée, chiffrée sur ce téléphone." else "Aucune clé : le module Pluie reste inactif.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (hasKey) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.material3.OutlinedTextField(
            value = key, onValueChange = { key = it.trim() }, singleLine = true,
            label = { Text(if (hasKey) "Remplacer la clé (API Key ou Application ID)" else "Coller la clé (API Key ou Application ID)") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            Button(onClick = { vm.saveKey(key); key = "" }, enabled = key.length > 10) { Text("Enregistrer") }
            OutlinedButton(onClick = { vm.testKey() }, enabled = hasKey && !testing) { Text(if (testing) "Test…" else "Tester la connexion") }
        }
        tests?.let { list ->
            list.forEach { (api, st) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(api, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        (if (st == fr.perso.debitsdoubsloue.meteo.MeteoFranceClient.ApiStatus.OK) "✓ " else "✗ ") + st.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (st == fr.perso.debitsdoubsloue.meteo.MeteoFranceClient.ApiStatus.OK) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        if (hasKey) TextButton(onClick = vm::clearKey) { Text("Supprimer la clé") }
        TextButton(onClick = { showHelp = !showHelp }) { Text(if (showHelp) "Masquer l'aide" else "Comment obtenir ma clé ?") }
        if (showHelp) {
            fr.perso.debitsdoubsloue.ui.pluie.HelpSteps()
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://portail-api.meteofrance.fr/"))) }
            }) { Text("Ouvrir le portail Météo-France") }
        }
        Spacer(Modifier.height(8.dp))
        Text("Transparence de la pluie : ${(s.rainOpacity * 100).toInt()} %", style = MaterialTheme.typography.titleSmall)
        androidx.compose.material3.Slider(value = s.rainOpacity, onValueChange = vm::setOpacity, valueRange = 0.3f..1f)
        Text("Source par défaut pour le futur", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("AUTO" to "Auto", "AROME" to "AROME", "ARPEGE" to "ARPEGE").forEach { (k, l) ->
                FilterChip(selected = s.rainSource == k, onClick = { vm.setSource(k) }, label = { Text(l) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Text("Préchargement des prévisions en Wi-Fi uniquement", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = s.rainPrefetchWifiOnly, onCheckedChange = vm::setPrefetchWifi)
        }
        Text("Durée du cache des cartes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 3, 7).forEach { d -> FilterChip(selected = s.rainCacheDays == d, onClick = { vm.setCacheDays(d) }, label = { Text("$d j") }) }
        }
        Text(
            "La clé n'est jamais envoyée ailleurs qu'à Météo-France, ni écrite dans le code ou les journaux.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
