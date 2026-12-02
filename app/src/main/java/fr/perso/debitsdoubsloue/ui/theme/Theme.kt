package fr.perso.debitsdoubsloue.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Charte.Marine,
    onPrimary = Charte.Blanc,
    primaryContainer = Color(0xFFD3E6F4),
    onPrimaryContainer = Color(0xFF02233A),
    secondary = Charte.Canard,
    onSecondary = Charte.Blanc,
    secondaryContainer = Color(0xFFCDEFF7),
    onSecondaryContainer = Color(0xFF00313D),
    tertiary = Color(0xFF5E7D10),
    onTertiary = Charte.Blanc,
    tertiaryContainer = Color(0xFFE3F2B8),
    onTertiaryContainer = Color(0xFF1C2900),
    background = Color(0xFFF6F5F2),
    onBackground = Color(0xFF0E1B26),
    surface = Charte.Blanc,
    onSurface = Color(0xFF0E1B26),
    surfaceVariant = Charte.Sable,
    onSurfaceVariant = Color(0xFF45505A),
    surfaceContainerLowest = Charte.Blanc,
    surfaceContainerLow = Color(0xFFFBFAF8),
    surfaceContainer = Charte.Blanc,
    surfaceContainerHigh = Color(0xFFF1EFEB),
    surfaceContainerHighest = Charte.Sable,
    outline = Color(0xFF8A9198),
    outlineVariant = Charte.Sable,
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FCBEA),
    onPrimary = Color(0xFF00344A),
    primaryContainer = Charte.Marine,
    onPrimaryContainer = Color(0xFFD3E6F4),
    secondary = Charte.Turquoise,
    onSecondary = Color(0xFF00382D),
    secondaryContainer = Color(0xFF00566A),
    onSecondaryContainer = Color(0xFFCDEFF7),
    tertiary = Charte.Vert,
    onTertiary = Color(0xFF1C2900),
    tertiaryContainer = Color(0xFF3F5508),
    onTertiaryContainer = Color(0xFFE3F2B8),
    background = Charte.Nuit,
    onBackground = Color(0xFFEDEAF5),
    surface = Charte.Nuit,
    onSurface = Color(0xFFEDEAF5),
    surfaceVariant = Color(0xFF3A3160),
    onSurfaceVariant = Color(0xFFC9C3DB),
    surfaceContainerLowest = Color(0xFF1A1335),
    surfaceContainerLow = Color(0xFF282050),
    surfaceContainer = Color(0xFF2C2454),
    surfaceContainerHigh = Color(0xFF362D60),
    surfaceContainerHighest = Color(0xFF41386B),
    outline = Color(0xFF948DAA),
    outlineVariant = Color(0xFF41386B),
    error = Color(0xFFFFB4AB),
)

val DebitsShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** Couleurs du bandeau d'en-tête ondulé (identiques en clair/sombre pour l'identité). */
object HeaderColors {
    val Start = Charte.Marine
    val End = Charte.Canard
}

@Composable
fun DebitsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = DebitsTypography,
        shapes = DebitsShapes,
        content = content,
    )
}
