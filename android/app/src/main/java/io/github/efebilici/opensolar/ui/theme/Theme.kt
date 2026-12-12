package io.github.efebilici.opensolar.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import io.github.efebilici.opensolar.data.ThemeMode

private val LightColors = lightColorScheme(
    primary = SolarAmberDeep,
    onPrimary = Color.White,
    primaryContainer = SolarAmberSoft,
    onPrimaryContainer = Color(0xFF3B2500),
    secondary = SolarTeal,
    onSecondary = Color(0xFF00201C),
    secondaryContainer = SolarTealSoft,
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = SolarCoral,
    onTertiary = Color(0xFF3A0B00),
    background = Cream,
    onBackground = CreamText,
    surface = CreamSurface,
    onSurface = CreamText,
    surfaceVariant = CreamSurfaceHigh,
    onSurfaceVariant = MutedLight,
    outline = CreamOutline,
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = SolarAmber,
    onPrimary = Ink,
    primaryContainer = Color(0xFF5B3A00),
    onPrimaryContainer = SolarAmberSoft,
    secondary = SolarTeal,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF00453F),
    onSecondaryContainer = SolarTealSoft,
    tertiary = SolarCoral,
    onTertiary = Ink,
    background = Ink,
    onBackground = InkText,
    surface = InkSurface,
    onSurface = InkText,
    surfaceVariant = InkSurfaceHigh,
    onSurfaceVariant = MutedDark,
    outline = InkOutline,
    error = Color(0xFFFFB4AB),
)

private val OpenSolarShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun OpenSolarTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DarkColors else LightColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    MaterialTheme(
        colorScheme = colors,
        typography = OpenSolarTypography,
        shapes = OpenSolarShapes,
        content = content,
    )
}
