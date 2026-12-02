package fr.perso.debitsdoubsloue.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingFlat
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.perso.debitsdoubsloue.data.Trend
import fr.perso.debitsdoubsloue.stats.FlowState
import fr.perso.debitsdoubsloue.ui.theme.EtatColors

fun FlowState.color(): Color = when (this) {
    FlowState.BELOW_QMNA5 -> EtatColors.Critique
    FlowState.LOW -> EtatColors.Basses
    FlowState.NORMAL -> EtatColors.Normal
    FlowState.HIGH -> EtatColors.Hautes
    FlowState.FLOOD -> EtatColors.Crue
}

@Composable
fun StatePill(state: FlowState, modifier: Modifier = Modifier) {
    val c = state.color()
    Row(
        modifier
            .background(c.copy(alpha = 0.16f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(c, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(state.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun StateDot(state: FlowState?, size: Dp = 10.dp) {
    Box(Modifier.size(size).background(state?.color() ?: Color.Transparent, CircleShape))
}

@Composable
fun TrendIcon(trend: Trend?, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color? = null) {
    if (trend == null) return
    val (icon, defaultTint) = when (trend) {
        Trend.UP -> Icons.AutoMirrored.Outlined.TrendingUp to MaterialTheme.colorScheme.secondary
        Trend.DOWN -> Icons.AutoMirrored.Outlined.TrendingDown to EtatColors.Basses
        Trend.STABLE -> Icons.AutoMirrored.Outlined.TrendingFlat to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Icon(icon, contentDescription = "Tendance ${trend.label}", tint = tint ?: defaultTint, modifier = modifier.size(size))
}
