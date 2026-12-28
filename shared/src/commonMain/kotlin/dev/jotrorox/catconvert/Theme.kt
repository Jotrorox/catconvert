package dev.jotrorox.catconvert

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The desktop app's palette (apps/desktop/src/styles.css on main).
private val LightColors = lightColorScheme(
    primary = Color(0xFFC93B63),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFBD3DD),
    onPrimaryContainer = Color(0xFFA62A50),
    background = Color(0xFFFFF6F3),
    onBackground = Color(0xFF3B2226),
    surface = Color(0xFFFFF6F3),
    onSurface = Color(0xFF3B2226),
    onSurfaceVariant = Color(0xFF7D6064),
    outlineVariant = Color(0xFFF2DADC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFEE7A9B),
    onPrimary = Color(0xFF2A0F19),
    primaryContainer = Color(0xFF4F2433),
    onPrimaryContainer = Color(0xFFF8A7BE),
    background = Color(0xFF1C1216),
    onBackground = Color(0xFFF7E8EB),
    surface = Color(0xFF1C1216),
    onSurface = Color(0xFFF7E8EB),
    onSurfaceVariant = Color(0xFFB99CA3),
    outlineVariant = Color(0xFF3D2A31),
)

@Composable
fun CatConvertTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
