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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.onFirst
import fr.perso.debitsdoubsloue.MainActivity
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

    private fun waitText(text: String, timeout: Long = 120_000) =
        rule.waitUntil(timeout) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun parcours() {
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
        repeat(2) { rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = bottom * 0.2f) } }
        shot("03b_stats_suite")
        repeat(3) { rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = bottom * 0.2f) } }
        shot("03c_stats_fin")
        rule.onAllNodesWithText("Historique").onFirst().performClick()
        waitText("Synthèse", 300_000)
        shot("04_historique")
        rule.onAllNodesWithText("Infos").onFirst().performClick()
        waitText("Localisation")
        shot("05_infos")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitText("Mes stations")
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.onAllNodesWithContentDescription("Liste compacte").onFirst().performClick()
        Thread.sleep(1000)
        shot("06_compact")
    }
}
