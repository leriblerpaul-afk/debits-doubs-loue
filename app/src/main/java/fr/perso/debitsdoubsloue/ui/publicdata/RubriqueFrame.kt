package fr.perso.debitsdoubsloue.ui.publicdata

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight

/** Rubriques de l'onglet « Données publiques » (route → libellé). */
val RUBRIQUES = listOf("home" to "Rivières", "nappes" to "Nappes", "crues" to "Crues", "pluie" to "Pluie")

/** Barre d'onglets en haut d'une rubrique : on passe de l'une à l'autre sans revenir à l'accueil. */
@Composable
fun RubriqueFrame(current: String, onSelect: (String) -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            PrimaryTabRow(
                selectedTabIndex = RUBRIQUES.indexOfFirst { it.first == current }.coerceAtLeast(0),
                modifier = Modifier.statusBarsPadding(),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                RUBRIQUES.forEach { (r, label) ->
                    Tab(selected = r == current, onClick = { if (r != current) onSelect(r) }, text = {
                        Text(label, fontWeight = if (r == current) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    })
                }
            }
        }
        // les écrans gardent leur propre gestion de la barre d'état : elle est déjà prise par les onglets
        Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) { content() }
    }
}

/** Mémoire de navigation : dernier onglet du bas et dernière rubrique ouverte. */
class NavMemory(context: Context) {
    private val sp = context.getSharedPreferences("navigation", Context.MODE_PRIVATE)
    var lastTab: String
        get() = sp.getString("tab", "public") ?: "public"
        set(v) { sp.edit().putString("tab", v).apply() }
    var lastRubrique: String?
        get() = sp.getString("rubrique", null)
        set(v) { sp.edit().putString("rubrique", v).apply() }

    /** À appeler à chaque changement d'écran. */
    fun onRoute(route: String?) {
        when {
            route == "digues" -> lastTab = "digues"
            route == "public" -> { lastTab = "public"; lastRubrique = null }
            RUBRIQUES.any { it.first == route } -> { lastTab = "public"; lastRubrique = route }
        }
    }
}
