package cn.norlive.focus.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WarmLightColors = lightColorScheme(
    primary = Color(0xFFB73F2D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFBE2DC),
    onPrimaryContainer = Color(0xFF5D1D13),
    secondary = Color(0xFF6B5D54),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDE7DF),
    onSecondaryContainer = Color(0xFF332A24),
    background = Color(0xFFF5F3EE),
    onBackground = Color(0xFF22282B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF22282B),
    surfaceVariant = Color(0xFFECE8E0),
    onSurfaceVariant = Color(0xFF5B6267),
    outline = Color(0xFFDCD6CC),
    error = Color(0xFFC9423B)
)

private val GraphiteDarkColors = darkColorScheme(
    primary = Color(0xFFFF9984),
    onPrimary = Color(0xFF280B07),
    primaryContainer = Color(0xFF4C231D),
    onPrimaryContainer = Color(0xFFFFD9D2),
    secondary = Color(0xFFB5ABA2),
    onSecondary = Color(0xFF221E1B),
    secondaryContainer = Color(0xFF2D2F35),
    onSecondaryContainer = Color(0xFFE5DFD9),
    background = Color(0xFF16171A),
    onBackground = Color(0xFFECEAE6),
    surface = Color(0xFF212429),
    onSurface = Color(0xFFECEAE6),
    surfaceVariant = Color(0xFF2A2D33),
    onSurfaceVariant = Color(0xFFA29E98),
    outline = Color(0xFF3A3D44),
    error = Color(0xFFEF6A62)
)

@Composable
fun FocusTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) GraphiteDarkColors else WarmLightColors,
        content = content
    )
}
