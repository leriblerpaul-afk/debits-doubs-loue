package fr.perso.debitsdoubsloue.ui.nappes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import fr.perso.debitsdoubsloue.stats.NappeClass
import fr.perso.debitsdoubsloue.ui.theme.Charte

/** Palette des bulletins de situation des nappes (du rouge « très bas » au bleu foncé « très haut »). */
object NappeColors {
    val classes = listOf(
        Color(0xFFD7301F), // très bas
        Color(0xFFF28C28), // bas
        Color(0xFFF6CF3A), // modérément bas
        Charte.Vert,       // autour de la normale
        Color(0xFF7CCBEB), // modérément haut
        Color(0xFF2E86C1), // haut
        Color(0xFF1B4F8A), // très haut
    )
    fun of(c: NappeClass): Color = classes[c.ordinal]
}

@Composable
fun NappePill(c: NappeClass, modifier: Modifier = Modifier) {
    val col = NappeColors.of(c)
    Row(
        modifier.background(col.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(col, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(c.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Légende compacte des 7 classes. */
@Composable
fun NappeLegend(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.FlowRow(
        modifier,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
    ) {
        NappeClass.entries.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Box(Modifier.size(10.dp).background(NappeColors.of(c), RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(4.dp))
                Text(c.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
