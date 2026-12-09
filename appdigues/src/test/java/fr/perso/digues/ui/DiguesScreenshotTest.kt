package fr.perso.digues.ui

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
import fr.perso.digues.MainActivity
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
 * Test de bout en bout facultatif (fond IGN réel, données fictives) produisant des captures d'écran.
 * Lancement : SCREENSHOTS=/chemin/dossier ./gradlew :appdigues:testDebugUnitTest --tests "*DiguesScreenshotTest*"
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DiguesScreenshotTest {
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

    @Test fun digues() {
        waitText("Digues & Terrain")
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.CAMERA,
        )
        kotlinx.coroutines.runBlocking {
            val app = rule.activity.application as fr.perso.digues.DiguesApp
            app.digues.generateDemo { }
        }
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
        val app = rule.activity.application as fr.perso.digues.DiguesApp
        val gen = fr.perso.digues.digues.bench.Generator
        val p = gen.river(9750.0); val q = gen.river(9751.0)
        val dx = q[0] - p[0]; val dy = q[1] - p[1]; val l = kotlin.math.hypot(dx, dy)
        val gx = p[0] - dy / l * 174; val gy = p[1] + dx / l * 174
        val ll = fr.perso.digues.digues.geo.Crs.lambert93.unproject(gx, gy)
        app.digues.position.set(fr.perso.digues.digues.terrain.Fix(ll[0], ll[1], 4.0, System.currentTimeMillis()))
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
                        "mime" to "application/pdf"), listOf(fr.perso.digues.digues.docs.DocLink(link.first, link.second)))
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
