package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = CommandNavy,
    onPrimary = Color.White,
    primaryContainer = CommandNavyContainer,
    onPrimaryContainer = OnCommandNavyContainer,
    secondary = OperationalTeal,
    onSecondary = Color.White,
    secondaryContainer = OperationalTealContainer,
    onSecondaryContainer = OnOperationalTealContainer,
    tertiary = SignalAmber,
    onTertiary = Color.White,
    tertiaryContainer = SignalAmberContainer,
    onTertiaryContainer = OnSignalAmberContainer,
    error = AlertCrimson,
    onError = Color.White,
    errorContainer = AlertCrimsonContainer,
    onErrorContainer = OnAlertCrimsonContainer,
    background = AlabasterCanvas,
    onBackground = SlateInk,
    surface = CrispWhite,
    onSurface = SlateInk,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = SlateMuted,
    outline = HairlineBorder,
    outlineVariant = Color(0xFFE2E8F0)
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimaryBlue,
    onPrimary = DarkOnPrimaryBlue,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkTeal,
    onSecondary = DarkOnTeal,
    secondaryContainer = DarkTealContainer,
    onSecondaryContainer = DarkOnTealContainer,
    tertiary = DarkAmber,
    onTertiary = DarkOnAmber,
    tertiaryContainer = DarkAmberContainer,
    onTertiaryContainer = DarkOnAmberContainer,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = TacticalObsidian,
    onBackground = IceInk,
    surface = DeepSlateSurface,
    onSurface = IceInk,
    surfaceVariant = DeepSlateVariant,
    onSurfaceVariant = IceMuted,
    outline = DarkHairline,
    outlineVariant = Color(0xFF1E2A40)
)

val DutyDeployShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun DutyDeployTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DutyDeployTypography,
        shapes = DutyDeployShapes,
        content = content
    )
}
