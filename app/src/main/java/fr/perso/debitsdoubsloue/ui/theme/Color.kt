package fr.perso.debitsdoubsloue.ui.theme

import androidx.compose.ui.graphics.Color

/** Charte du Syndicat Mixte Doubs Loue (variables globales du site smdl.fr). */
object Charte {
    val Marine = Color(0xFF084873)
    val Canard = Color(0xFF009BBD)
    val Vert = Color(0xFF95C11F)
    val Turquoise = Color(0xFF11E9BF)
    val Nuit = Color(0xFF211841)
    val Sable = Color(0xFFE5E3DF)
    val Blanc = Color(0xFFFFFFFF)
}

/** Couleurs des pastilles d'état hydrologique (cohérentes avec la charte). */
object EtatColors {
    val Critique = Color(0xFFC62828)   // sous QMNA5
    val Basses = Color(0xFFE39B17)     // basses eaux
    val Normal = Charte.Vert           // normal
    val Hautes = Charte.Canard         // hautes eaux
    val Crue = Color(0xFF6A2C91)       // au-delà de la crue biennale
}
