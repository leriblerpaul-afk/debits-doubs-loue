package fr.perso.debitsdoubsloue.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import fr.perso.debitsdoubsloue.MainActivity
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Test de bout en bout facultatif (réseau réel vers Hub'Eau) produisant des captures d'écran.
 * Lancement : SCREENSHOTS=/chemin/dossier ./gradlew :app:testDebugUnitTest --tests '*AppScreenshotTest*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AppScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val outDir = System.getenv("SCREENSHOTS")

    companion object {
        /** Ignoré (avant même le lancement de l'appli) si SCREENSHOTS n'est pas défini. */
        @BeforeClass @JvmStatic fun guard() =
            assumeTrue("Captures désactivées (SCREENSHOTS non défini)", !System.getenv("SCREENSHOTS").isNullOrBlank())
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(outDir!!).mkdirs()
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitText(text: String, timeout: Long = 120_000) {
        try {
            rule.waitUntil(timeout) {
                rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() ||
                    rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            runCatching { shot("ECHEC_" + text.filter { it.isLetterOrDigit() }) }
            throw e
        }
    }

    @Test fun parcours() {
        // accueil « Données publiques » : tableau de bord à 4 tuiles
        waitText("Données publiques")
        rule.waitUntil(120_000) { rule.onAllNodesWithContentDescription("Chargement", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        Thread.sleep(3000); rule.waitForIdle()
        shot("00_tableau_de_bord")
        rule.onAllNodesWithContentDescription("Ouvrir Rivières").onFirst().performClick()
        waitText("Mesure ")
        Thread.sleep(3000)
        shot("01_accueil")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Champagne-sur-Loue"))
        rule.onAllNodesWithText("Champagne-sur-Loue").onFirst().performClick()
        waitText("Sur la période")
        shot("02_direct")
        rule.onAllNodesWithText("Statistiques").onFirst().performClick()
        waitText("Valeurs caractéristiques", 300_000)
        waitText("Ce débit est dépassé", 60_000)
        shot("03_stats")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = bottom * 0.45f) }
        shot("03b_stats_suite")
        repeat(1) { rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = bottom * 0.2f) } }
        shot("03c_stats_fin")
        clickText("Historique")
        waitText("Synthèse", 300_000)
        shot("04_historique")
        rule.onAllNodesWithText("Infos").onFirst().performClick()
        waitText("Localisation")
        shot("05_infos")
        rule.onAllNodesWithContentDescription("Retour").onFirst().performClick()
        waitText("Champagne-sur-Loue")
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.onAllNodesWithContentDescription("Gérer les stations").onFirst().performClick()
        waitText("Ajouter une station")
        shot("06_gerer")
        rule.onAllNodesWithText("Ajouter une station", useUnmergedTree = true).onFirst().performClick()
        waitText("Nom, commune")
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput("Ornans")
        waitText("La Loue à Ornans", 60_000)
        shot("07_recherche")
        rule.onAllNodesWithText("La Loue à Ornans").onFirst().performClick()
        waitText("Ajouter cette station", 20_000)
        rule.waitUntil(60_000) { rule.onAllNodesWithText("Vérification", substring = true).fetchSemanticsNodes().isEmpty() }
        shot("08_ajout")
        rule.onAllNodesWithText("Ajouter", useUnmergedTree = true).onLast().performClick()
        waitText("Gérer les stations")
        rule.onAllNodesWithContentDescription("Retour").onFirst().performClick()
        waitText("Mes stations", 30_000)
        rule.onAllNodesWithContentDescription("Réglages").onFirst().performClick()
        waitText("Consommation de données")
        shot("09_reglages")
        rule.onAllNodesWithContentDescription("Retour").onFirst().performClick()
        rule.waitUntil(30_000) {
            runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ornans")) }.isSuccess
        }
        shot("10a_accueil_ornans")
        rule.onAllNodesWithText("Ornans").onFirst().performClick()
        waitText("Sur la période", 60_000)
        shot("10_ornans")
        rule.onAllNodesWithText("Statistiques").onFirst().performClick()
        waitText("Hauteurs", 180_000)
        Thread.sleep(2000)
        shot("11_ornans_stats")

        // ---- Nappes
        rule.onAllNodesWithContentDescription("Retour").onFirst().performClick()
        waitText("Rivières")
        rule.onAllNodesWithText("Nappes", useUnmergedTree = true).onLast().performClick()
        // liste affichée tout de suite depuis le cache : on attend que la station existe (éventuellement hors écran)
        rule.waitUntil(120_000) {
            rule.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Arc-et-Senans")) }.isSuccess
        }
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.waitUntil(120_000) { rule.onAllNodesWithText("m sous le sol", substring = true).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(3000)
        shot("20_nappes")
        rule.waitUntil(30_000) {
            runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Arc-et-Senans")) }.isSuccess
        }
        rule.onAllNodesWithText("Arc-et-Senans").onFirst().performClick()
        waitText("Comparaison avec les années passées")
        waitText("années passées à la même date", 180_000)
        Thread.sleep(2000)
        shot("21_piezo_situation")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = bottom * 0.4f) }
        shot("22_piezo_graphique")
        rule.onAllNodesWithText("Statistiques").onFirst().performClick()
        waitText("Années les plus basses")
        shot("23_piezo_stats")
        rule.onAllNodesWithText("Chronique").onFirst().performClick()
        rule.onAllNodesWithText("Tout").onFirst().performClick()
        waitText("Sur la période")
        shot("24_piezo_chronique")
        rule.onAllNodesWithContentDescription("Retour").onFirst().performClick()
        waitText("Nappes")
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.onAllNodesWithContentDescription("Gérer les piézomètres").onFirst().performClick()
        waitText("Ajouter un piézomètre")
        rule.onAllNodesWithText("Ajouter un piézomètre", useUnmergedTree = true).onFirst().performClick()
        waitText("dans le département", 60_000)
        shot("25_piezo_ajout")


    }

    @Test fun carte() {
        System.getenv("MF_API_KEY")?.takeIf { it.isNotBlank() }?.let { fr.perso.debitsdoubsloue.meteo.SecretStore.testOverride = it }
        waitText("Pluie")
        rule.onAllNodesWithText("Pluie", useUnmergedTree = true).onLast().performClick()
        waitText(if (fr.perso.debitsdoubsloue.meteo.SecretStore.testOverride != null) "Intensité" else "Cours d'eau")
        runCatching {
            rule.waitUntil(40_000) {
                rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("tuiles affichées", substring = true))
                    .fetchSemanticsNodes().any { n ->
                        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)
                            ?.firstOrNull()?.let { Regex("Carte : (\\d+)").find(it)?.groupValues?.get(1)?.toInt() ?: 0 }?.let { it >= 6 } == true
                    }
            }
        }
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("tuiles affichées", substring = true)).fetchSemanticsNodes()
            .forEach { println("ETAT CARTE : " + it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)) }
        println("ETAT TUILES : " + fr.perso.debitsdoubsloue.ui.map.IgnTiles.debugState())
        runCatching {
            val u = fr.perso.debitsdoubsloue.ui.map.IgnTiles.url(fr.perso.debitsdoubsloue.ui.map.BaseLayer.PLAN, 9, 265, 180)
            fr.perso.debitsdoubsloue.data.remote.Network.client.newCall(okhttp3.Request.Builder().url(u).build()).execute().use { r ->
                val b = r.body?.bytes()
                println("TUILE DIRECTE : HTTP ${r.code} ${b?.size} octets, bitmap=" + b?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.width })
            }
        }.onFailure { println("TUILE DIRECTE : échec $it") }
        shot("30_pluie")
        if (fr.perso.debitsdoubsloue.meteo.SecretStore.testOverride != null) {
            runCatching { waitText("Prévision", 120_000) }
            rule.waitUntil(180_000) { rule.onAllNodesWithText("Chargement", substring = true).fetchSemanticsNodes().isEmpty() }
            Thread.sleep(2000)
            shot("32_pluie_previsions")
            rule.onAllNodesWithText("Cumul", useUnmergedTree = true).onFirst().performClick()
            rule.onAllNodesWithText("Prévu 24 h", useUnmergedTree = true).onFirst().performClick()
            runCatching { waitText("Prévu 24 h :", 120_000) }
            Thread.sleep(2000)
            shot("33_pluie_cumul_prevu")
            rule.onAllNodesWithText("Tombé 24 h", useUnmergedTree = true).onFirst().performClick()
            Thread.sleep(3000)
            shot("34_pluie_cumul_tombe")
            rule.onAllNodesWithText("Intensité", useUnmergedTree = true).onFirst().performClick()
            rule.onRoot().performTouchInput { click(center) }
            Thread.sleep(2000)
            shot("35_pluie_point")
        } else {
            rule.onAllNodesWithText("Saisir ma clé", substring = true, useUnmergedTree = true).onFirst().performClick()
            waitText("Météo-France (module Pluie)")
            shot("31_reglages_mf")
        }
    }

    /** Défile jusqu'au texte dans le conteneur vertical qui le contient (il peut y avoir des rangées horizontales). */
    /** Attend qu'un texte existe dans une liste paresseuse (il peut être hors écran, donc non composé). */
    private fun waitScroll(text: String, ms: Long = 120_000) {
        rule.waitUntil(ms) {
            rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() ||
                runCatching { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true)) }.isSuccess
        }
        scrollTo(text)
    }

    private fun scrollTo(text: String) {
        val nodes = rule.onAllNodesWithText(text, substring = true)
        if (nodes.fetchSemanticsNodes().isNotEmpty()) nodes.onFirst().performScrollTo()
        else rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true)) // liste paresseuse
    }

    /** Clic sur un texte, dans l'arbre fusionné ou, à défaut, non fusionné (boutons flottants…). */
    private fun clickText(text: String, last: Boolean = false) {
        val merged = rule.onAllNodesWithText(text)
        val nodes = if (merged.fetchSemanticsNodes().isNotEmpty()) merged else rule.onAllNodesWithText(text, useUnmergedTree = true)
        (if (last) nodes.onLast() else nodes.onFirst()).performClick()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test fun crues() {
        waitText("Crues")
        // une alerte de démonstration pour voir son rendu (ligne rouge, liste)
        kotlinx.coroutines.runBlocking {
            val app = rule.activity.application as fr.perso.debitsdoubsloue.DebitsApp
            app.vigicrues.ensureSeeded()
            app.vigicrues.saveRule(
                fr.perso.debitsdoubsloue.data.local.AlertRuleEntity(
                    station = "U251201001", stationName = "Besançon", grandeur = "H", value = 3.0, label = "Démo : quais",
                ),
            )
        }
        rule.onAllNodesWithText("Crues", useUnmergedTree = true).onLast().performClick()
        waitText("Vigilance crues")
        waitText("mesure ", 120_000)
        Thread.sleep(2000)
        shot("40_crues")
        scrollTo("Mes alertes")
        shot("41_crues_alertes")
        scrollTo("Besançon")
        rule.onAllNodesWithText("Besançon").onFirst().performClick()
        waitText("Prévision VigiCrues")
        waitText("mesurée", 120_000)
        Thread.sleep(2000)
        shot("42_crue_station")
        rule.onAllNodesWithText("Débit").onFirst().performClick()
        waitText("Débit mesuré", 120_000)
        Thread.sleep(1500)
        shot("43_crue_debit")
        scrollTo("Ajouter une alerte")
        rule.onAllNodesWithText("Ajouter une alerte").onFirst().performClick()
        waitText("Enregistrer")
        scrollTo("Enregistrer")
        shot("44_crue_alerte")
        scrollTo("Crues historiques")
        shot("45_crue_historique")
        back()
        rule.waitUntil(30_000) {
            runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Mes alertes")) }.isSuccess
        }
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.onAllNodesWithContentDescription("Gérer les stations VigiCrues").onFirst().performClick()
        waitText("Ajouter une station")
        shot("46_crues_gerer")
        rule.onAllNodesWithText("Ajouter une station", useUnmergedTree = true).onFirst().performClick()
        waitText("RS41", 60_000)
        rule.onAllNodesWithText("RS41").onFirst().performClick()
        waitText("U261", 60_000)
        Thread.sleep(1000)
        shot("47_crues_ajout")
        back()
        back()
        rule.waitUntil(30_000) { rule.onAllNodesWithContentDescription("Gérer les stations VigiCrues").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.onAllNodesWithContentDescription("Réglages").onFirst().performClick()
        scrollTo("Crues et alertes")
        shot("48_reglages_crues")
    }

    @Test fun qualite() {
        waitText("Données publiques")
        rule.onAllNodesWithContentDescription("Ouvrir Qualité de l'eau").onFirst().performScrollTo().performClick()
        waitText("Physico-chimie (")
        Thread.sleep(4000); rule.waitForIdle()
        shot("80_qualite_carte")
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput(STATION_QUALITE)
        rule.waitUntil(20_000) { rule.onAllNodesWithText(STATION_QUALITE, substring = true, ignoreCase = true).fetchSemanticsNodes().size >= 2 }
        shot("81_qualite_recherche")
        rule.onAllNodesWithText(STATION_QUALITE, substring = true, ignoreCase = true).onLast().performClick()
        // la recherche est effacée et la carte centrée sur la station sélectionnée
        waitText("Poissons 20", 10_000)
        Thread.sleep(2500); rule.waitForIdle()
        shot("82_qualite_station")
        rule.onAllNodesWithText("Physico-chimie 20", substring = true).onLast().performClick() // toucher la carte ouvre la fiche
        waitText("Synthèse par année", 120_000)
        Thread.sleep(1000); rule.waitForIdle()
        shot("83_qualite_physicochimie")
        // la carte du paramètre (pas la ligne « Nitrates » du tableau de synthèse)
        scrollTo("mg/L NO3 ·")
        rule.onAllNodesWithText("mg/L NO3 ·", substring = true).onFirst().performClick()
        Thread.sleep(800); rule.waitForIdle()
        scrollTo("Limites de classes")
        shot("84_qualite_parametre")
        clickText("Invertébrés")
        waitText("Indices par prélèvement", 120_000)
        Thread.sleep(1000); rule.waitForIdle()
        shot("85_qualite_invertebres")
        waitScroll("individus")
        shot("86_qualite_invertebres_taxons")
        clickText("Poissons")
        waitText("Pêches électriques", 120_000)
        Thread.sleep(1000); rule.waitForIdle()
        shot("87_qualite_poissons")
        waitScroll("individus")
        shot("88_qualite_especes")
    }
}

/** Station de la capture « qualité » (physico-chimie, invertébrés et poissons). */
private const val STATION_QUALITE = "Loue à Mouthier"
