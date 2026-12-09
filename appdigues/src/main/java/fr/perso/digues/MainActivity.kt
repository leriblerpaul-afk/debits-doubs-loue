package fr.perso.digues

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import fr.perso.digues.ui.digues.DiguesImportScreen
import fr.perso.digues.ui.digues.DiguesScreen
import fr.perso.digues.ui.digues.DiguesSettingsScreen
import fr.perso.digues.ui.digues.DocumentViewerScreen
import fr.perso.digues.ui.digues.DocumentsScreen
import fr.perso.digues.ui.theme.DiguesTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Fichiers reçus par partage (ACTION_SEND / SEND_MULTIPLE) : documents d'ouvrage. */
    private val sharedUris = MutableStateFlow<List<Uri>>(emptyList())
    /** Données envoyées par l'ancienne appli « Débits Doubs-Loue » (action [ACTION_TRANSFER]). */
    private val transfer = MutableStateFlow<Intent?>(null)

    private fun readIntent(i: Intent?) {
        i ?: return
        if (i.action == ACTION_TRANSFER) { transfer.value = i; return }
        val uris = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) sharedUris.value = uris
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) readIntent(intent)
        setContent {
            DiguesTheme {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val shared by sharedUris.collectAsStateWithLifecycle()
                LaunchedEffect(shared) {
                    if (shared.isNotEmpty()) {
                        app.digues.incoming.value = shared
                        sharedUris.value = emptyList()
                        nav.navigate("docs") { launchSingleTop = true }
                    }
                }
                LaunchedEffect(Unit) { runCatching { app.updates.checkIfDue() } }
                TransferDialog(scope)
                NavHost(nav, startDestination = "carte", modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                    composable("carte") {
                        DiguesScreen(
                            onSettings = { nav.navigate("settings") },
                            onImport = { nav.navigate("import") },
                            onDocuments = { t, u -> nav.navigate(if (t != null && u != null) "docs/$t/$u" else "docs") },
                        )
                    }
                    composable("docs") { DocumentsScreen(onBack = { nav.popBackStack() }, onOpen = { d -> nav.navigate("doc/${d.uuid}") }) }
                    composable("docs/{table}/{uuid}") { DocumentsScreen(onBack = { nav.popBackStack() }, onOpen = { d -> nav.navigate("doc/${d.uuid}") }) }
                    composable("doc/{uuid}") { e -> DocumentViewerScreen(e.arguments?.getString("uuid") ?: "", onBack = { nav.popBackStack() }) }
                    composable("settings") { DiguesSettingsScreen(onBack = { nav.popBackStack() }, onImport = { nav.navigate("import") }) }
                    composable("import") { DiguesImportScreen(onBack = { nav.popBackStack() }) }
                }
            }
        }
    }

    /** Confirmation puis reprise des données transférées depuis l'ancienne appli. */
    @androidx.compose.runtime.Composable
    private fun TransferDialog(scope: kotlinx.coroutines.CoroutineScope) {
        val pending by transfer.collectAsStateWithLifecycle()
        val i = pending ?: return
        var replace by remember(i) { mutableStateOf<Boolean?>(null) }
        var result by remember(i) { mutableStateOf<String?>(null) }
        var busy by remember(i) { mutableStateOf(false) }
        LaunchedEffect(i) { replace = app.digues.hasWorkData() }
        val uri = IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java) ?: i.data
        fun close() { transfer.value = null }
        AlertDialog(
            onDismissRequest = { if (!busy) close() },
            title = { Text("Reprendre les données Digues") },
            text = {
                Text(
                    result ?: when {
                        busy -> "Copie en cours…"
                        replace == true -> "Cette appli contient déjà des données. Elles seront remplacées par celles de « Débits Doubs-Loue » (la base actuelle est d'abord copiée dans les sauvegardes)."
                        else -> "Les digues, désordres, photos et documents saisis dans « Débits Doubs-Loue » vont être copiés dans cette appli."
                    },
                )
            },
            confirmButton = {
                if (result != null) TextButton(onClick = ::close) { Text("OK") }
                else TextButton(enabled = !busy && uri != null && replace != null, onClick = {
                    busy = true
                    scope.launch {
                        result = runCatching {
                            val n = contentResolver.openInputStream(uri!!)!!.use {
                                app.digues.restoreTransfer(it, i.getStringExtra(EXTRA_DEVICE_ID), i.getStringExtra(EXTRA_AGENT))
                            }
                            "$n fichiers repris. Vous pouvez maintenant supprimer ces données de « Débits Doubs-Loue » (Réglages)."
                        }.getOrElse { "Échec de la reprise : ${it.message}" }
                        busy = false
                    }
                }) { Text("Copier") }
            },
            dismissButton = { if (result == null && !busy) TextButton(onClick = ::close) { Text("Annuler") } },
        )
    }

    companion object {
        /** Action envoyée par « Débits Doubs-Loue » pour transférer l'ancien dossier Digues (ZIP). */
        const val ACTION_TRANSFER = "fr.perso.digues.action.TRANSFER"
        const val EXTRA_DEVICE_ID = "fr.perso.digues.extra.DEVICE_ID"
        const val EXTRA_AGENT = "fr.perso.digues.extra.AGENT"
    }
}
