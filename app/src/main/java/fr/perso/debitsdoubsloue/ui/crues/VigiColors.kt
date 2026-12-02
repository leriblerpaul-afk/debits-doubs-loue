package fr.perso.debitsdoubsloue.ui.crues

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.perso.debitsdoubsloue.ui.theme.Charte
import fr.perso.debitsdoubsloue.vigicrues.VigiLevel

object VigiColors {
    val Jaune = Color(0xFFF2CF1D)
    val Orange = Color(0xFFF08A00)
    val Rouge = Color(0xFFD32F2F)
    fun of(level: Int): Color = when (level) { 2 -> Jaune; 3 -> Orange; 4 -> Rouge; else -> Charte.Vert }
    fun on(level: Int): Color = if (level >= 3) Color.White else Charte.Nuit
}

@Composable
fun VigiDot(level: Int, size: Dp = 12.dp) {
    Box(Modifier.size(size).background(VigiColors.of(level), CircleShape))
}

@Composable
fun VigiPill(level: Int, modifier: Modifier = Modifier) {
    Text(
        "Vigilance ${VigiLevel.label(level)}",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = VigiColors.on(level),
        modifier = modifier.background(VigiColors.of(level), MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
