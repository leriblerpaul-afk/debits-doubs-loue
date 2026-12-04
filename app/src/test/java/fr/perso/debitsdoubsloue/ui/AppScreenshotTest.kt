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
        waitText("Arc-et-Senans", 120_000)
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
        waitText("Mes alertes")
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

    @Test fun digues() {
        waitText("Digues")
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.CAMERA,
        )
        kotlinx.coroutines.runBlocking {
            val app = rule.activity.application as fr.perso.debitsdoubsloue.DebitsApp
            app.digues.generateDemo { }
        }
        rule.onAllNodesWithText("Digues", useUnmergedTree = true).onLast().performClick()
        waitText("tronçons ·", 120_000)
        waitText("FICTIF")
        Thread.sleep(4000)
        shot("50_digues_ensemble")
        rule.onAllNodesWithContentDescription("Rechercher").onFirst().performClick()
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput("RG 1 T2")
        waitText("Tronçon", 30_000)
        rule.onAllNodesWithText("RG 1 T2").onLast().performClick()
        Thread.sleep(4000); rule.waitForIdle()
        shot("51_digues_troncon")
        rule.onAllNodesWithContentDescription("Rechercher").onFirst().performClick()
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput("ZA4910")
        waitText("Parcelle", 30_000)
        rule.onAllNodesWithText("Parcelle").onFirst().performClick()
        Thread.sleep(5000); rule.waitForIdle()
        shot("52_digues_parcelles")
        rule.onRoot().performTouchInput { click(center) }
        Thread.sleep(1500); rule.waitForIdle()
        shot("53_digues_fiche")
        rule.onAllNodesWithContentDescription("Couches").onFirst().performClick()
        waitText("Urgence des désordres")
        shot("54_digues_couches")
        rule.onAllNodesWithContentDescription("Couches").onFirst().performClick()
        rule.onAllNodesWithContentDescription("Fermer la fiche").fetchSemanticsNodes().takeIf { it.isNotEmpty() }?.let {
            rule.onAllNodesWithContentDescription("Fermer la fiche").onFirst().performClick()
        }
        // ---- saisie d'un désordre au GPS (position fictive, 6 m côté rivière de la digue RG)
        val app = rule.activity.application as fr.perso.debitsdoubsloue.DebitsApp
        val gen = fr.perso.debitsdoubsloue.digues.bench.Generator
        val p = gen.river(9750.0); val q = gen.river(9751.0)
        val dx = q[0] - p[0]; val dy = q[1] - p[1]; val l = kotlin.math.hypot(dx, dy)
        val gx = p[0] - dy / l * 174; val gy = p[1] + dx / l * 174
        val ll = fr.perso.debitsdoubsloue.digues.geo.Crs.lambert93.unproject(gx, gy)
        app.digues.position.set(fr.perso.debitsdoubsloue.digues.terrain.Fix(ll[0], ll[1], 4.0, System.currentTimeMillis()))
        Thread.sleep(500); rule.waitForIdle()
        clickText("Point", last = true)
        waitText("Nouveau désordre")
        Thread.sleep(1000)
        shot("60_saisie_formulaire")
        clickText("Structure")
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput("point bas")
        waitText("Point bas")
        clickText("Point bas", last = true)
        clickText("Crête")
        rule.onAllNodesWithContentDescription("Urgence 2").onFirst().performScrollTo().performClick()
        // origine laissée vide : le désordre apparaîtra dans « À compléter »
        rule.waitForIdle()
        shot("61_saisie_rempli")
        clickText("Enregistrer", last = true)
        rule.waitUntil(20_000) {
            rule.onAllNodesWithText("Désordre enregistré").fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithText("Doublon probable", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        if (rule.onAllNodesWithText("Doublon probable", substring = true).fetchSemanticsNodes().isNotEmpty()) {
            shot("62_saisie_doublon")
            rule.onAllNodesWithText("Non, nouveau désordre").onFirst().performClick()
            waitText("Désordre enregistré", 20_000)
        }
        Thread.sleep(800); rule.waitForIdle()
        shot("63_saisie_enregistre")
        clickText("À compléter")
        waitText("Manque", 30_000)
        shot("64_a_completer")
        rule.onAllNodesWithText("Manque", substring = true).onFirst().performClick()
        waitText("+ Observation", 30_000)
        Thread.sleep(1500); rule.waitForIdle()
        shot("65_fiche_desordre")
        clickText("+ Observation")
        waitText("Nouvelle observation")
        rule.onAllNodesWithContentDescription("Urgence 3").onFirst().performClick()
        clickText("Aggravé")
        shot("66_nouvelle_observation")
        clickText("Enregistrer", last = true)
        waitText("Observations (2)", 30_000)
        Thread.sleep(500); rule.waitForIdle()
        shot("67_frise_observations")
        clickText("Historique")
        waitText("nouvelle observation", 30_000)
        rule.onAllNodesWithText("Historique").onLast().performScrollTo()
        shot("68_historique")
        rule.onAllNodesWithContentDescription("Fermer la fiche").onFirst().performClick()
        rule.waitForIdle()
        // ---- v2.2 : singularité puis borne au même endroit
        clickText("Point", last = true)
        waitText("Nouveau désordre")
        clickText("Singularité")
        waitText("Classe SIRS")
        clickText("Ouvrage hydraulique associé")
        waitText("Clapet")
        rule.onAllNodesWithText("Clapet").onFirst().performScrollTo().performClick()
        rule.waitUntil(20_000) { rule.onAllNodesWithText("Clapet RG", substring = true).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(800); rule.waitForIdle()
        shot("70_singularite_formulaire")
        clickText("Enregistrer", last = true)
        waitText("Singularité enregistrée", 20_000)
        clickText("Point", last = true)
        waitText("Nouveau désordre")
        clickText("Borne")
        waitText("Borne fictive")
        Thread.sleep(800); rule.waitForIdle()
        shot("71_borne_formulaire")
        clickText("Enregistrer", last = true)
        waitText("Borne enregistrée", 20_000)
        Thread.sleep(800); rule.waitForIdle()
        shot("72_carte_apres_saisies")
        // ---- v2.4 : documents d'ouvrage (fichiers fictifs)
        kotlinx.coroutines.runBlocking {
            app.digues.read { b ->
                val t = b.db.query("troncon", listOf("libelle"), "libelle=?", arrayOf("RG 1 T4")).first().uuid
                val d = b.db.query("troncon", listOf("digue_id"), "uuid=?", arrayOf(t)).first().str("digue_id")!!
                listOf(
                    Triple("Convention de passage fictive", "CONVENTION", "digue" to d), Triple("VTA 2024 fictive", "VTA", "troncon" to t),
                    Triple("Plan topographique fictif", "PLAN", "troncon" to t),
                ).forEachIndexed { i, (titre, type, link) ->
                    val st = b.documents.store("%PDF-1.4 fictif $i".byteInputStream(), "pdf")
                    b.documents.add(mapOf("titre" to titre, "type" to type, "date" to "202${i + 2}-0${i + 3}-15", "chemin" to st.chemin, "taille" to (st.taille * 40_000),
                        "mime" to "application/pdf"), listOf(fr.perso.debitsdoubsloue.digues.docs.DocLink(link.first, link.second)))
                }
            }
        }
        rule.onAllNodesWithContentDescription("Documents").onFirst().performClick()
        waitText("Tous les documents")
        waitText("VTA 2024 fictive")
        shot("73_documents")
        val pdf = java.io.File(rule.activity.cacheDir, "VTA_2025_digue_fictive.pdf").apply { writeText("%PDF-1.4 fictif") }
        app.digues.incoming.value = listOf(android.net.Uri.fromFile(pdf))
        waitText("Ajouter un document")
        Thread.sleep(500); rule.waitForIdle()
        shot("74_ajout_document")
        clickText("Enregistrer", last = true)
        waitText("Document ajouté", 20_000)
        shot("75_document_ajoute")
        back()
        waitText("Digues & Terrain")
        rule.onAllNodesWithContentDescription("Réglages Digues").onFirst().performClick()
        waitText("Base affichée")
        shot("55_digues_reglages")
        scrollTo("Mesurer")
        rule.onAllNodesWithText("Mesurer").onFirst().performClick()
        waitText("Enregistrement d'un désordre", 180_000)
        scrollTo("Enregistrement d'un désordre")
        shot("56_digues_mesures")
        scrollTo("Importer des couches")
        rule.onAllNodesWithText("Base affichée").onFirst().performScrollTo()
        // le bouton est inactif tant qu'une opération est en cours : on réessaie jusqu'à ce que l'import soit possible
        rule.waitUntil(120_000) {
            runCatching { rule.onAllNodesWithText("Données de travail").onFirst().performClick() }
            rule.waitForIdle(); Thread.sleep(500)
            rule.onAllNodesWithText("Importer des couches").fetchSemanticsNodes().any { n ->
                n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Disabled) { null } == null
            }
        }
        Thread.sleep(1000)
        rule.onAllNodesWithText("Importer des couches").onFirst().performClick()
        waitText("Choisir les fichiers")
        shot("57_digues_import")
        back(); back()
        waitText("Aucune donnée", 60_000)
        Thread.sleep(2000)
        shot("58_digues_vide")
    }
}
