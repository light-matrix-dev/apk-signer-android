package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.local.AppThemeMode

@Immutable
data class LightSignSemanticColors(
    val isDark: Boolean,
    val emerald: Color,
    val emeraldBg: Color,
    val amber: Color,
    val amberBg: Color,
    val red: Color,
    val redBg: Color,
    val navBarSurface: Color
)

private val LightSemanticColors = LightSignSemanticColors(
    isDark = false,
    emerald = LightStatusEmerald,
    emeraldBg = LightStatusEmeraldBg,
    amber = LightStatusAmber,
    amberBg = LightStatusAmberBg,
    red = LightStatusRed,
    redBg = LightStatusRedBg,
    navBarSurface = PureWhiteSurface
)

private val DarkSemanticColors = LightSignSemanticColors(
    isDark = true,
    emerald = DarkStatusEmerald,
    emeraldBg = DarkStatusEmeraldBg,
    amber = DarkStatusAmber,
    amberBg = DarkStatusAmberBg,
    red = DarkStatusRed,
    redBg = DarkStatusRedBg,
    navBarSurface = DarkRoseNavBar
)

val LocalLightSignColors = staticCompositionLocalOf { LightSemanticColors }

private val LightSignPinkColorScheme = lightColorScheme(
    primary = RosePink,
    onPrimary = Color.White,
    primaryContainer = SakuraTint,
    onPrimaryContainer = RosePinkDeep,
    secondary = RoseSecondary,
    onSecondary = Color.White,
    secondaryContainer = RoseSecondaryContainer,
    onSecondaryContainer = RoseOnSecondaryContainer,
    tertiary = LightStatusEmerald,
    onTertiary = Color.White,
    tertiaryContainer = LightStatusEmeraldBg,
    onTertiaryContainer = LightStatusEmerald,
    background = SoftPinkBg,
    onBackground = PlumTextPrimary,
    surface = PureWhiteSurface,
    onSurface = PlumTextPrimary,
    surfaceVariant = BlushSurfaceVariant,
    onSurfaceVariant = PlumTextSecondary,
    surfaceContainerLowest = PureWhiteSurface,
    surfaceContainerLow = SoftPinkBg,
    surfaceContainer = BlushSurfaceVariant,
    surfaceContainerHigh = SakuraSurfaceHigh,
    outline = SoftPinkOutline,
    outlineVariant = SubtlePinkOutline,
    error = LightStatusRed,
    onError = Color.White,
    errorContainer = LightStatusRedBg,
    onErrorContainer = LightStatusRed
)

private val LightSignDarkPinkColorScheme = darkColorScheme(
    primary = DarkSakuraPrimary,
    onPrimary = DarkOnSakuraPrimary,
    primaryContainer = DarkSakuraPrimaryContainer,
    onPrimaryContainer = DarkOnSakuraPrimaryContainer,
    secondary = DarkMutedRoseSecondary,
    onSecondary = DarkOnRoseSecondary,
    secondaryContainer = DarkRoseSecondaryContainer,
    onSecondaryContainer = DarkOnRoseSecondaryContainer,
    tertiary = DarkStatusEmerald,
    onTertiary = DarkVelvetPlumBg,
    tertiaryContainer = DarkStatusEmeraldBg,
    onTertiaryContainer = DarkStatusEmerald,
    background = DarkVelvetPlumBg,
    onBackground = DarkBlushTextPrimary,
    surface = DarkRoseCharcoalSurface,
    onSurface = DarkBlushTextPrimary,
    surfaceVariant = DarkRoseSurfaceVariant,
    onSurfaceVariant = DarkRoseGreyTextSecondary,
    surfaceContainerLowest = DarkRoseNavBar,
    surfaceContainerLow = DarkVelvetPlumBg,
    surfaceContainer = DarkRoseSurfaceVariant,
    surfaceContainerHigh = DarkRoseSurfaceHigh,
    outline = DarkMutedPinkBorder,
    outlineVariant = DarkSubtlePinkBorder,
    error = DarkStatusRed,
    onError = DarkVelvetPlumBg,
    errorContainer = DarkStatusRedBg,
    onErrorContainer = DarkStatusRed
)

private val LightSignShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun LightSignTheme(
    themeMode: AppThemeMode = AppThemeMode.FOLLOW_SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val colorScheme = if (isDark) LightSignDarkPinkColorScheme else LightSignPinkColorScheme
    val semanticColors = if (isDark) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalLightSignColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LightSignTypography,
            shapes = LightSignShapes,
            content = content
        )
    }
}
