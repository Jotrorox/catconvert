package dev.jotrorox.catconvert

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.grandstander
import dev.jotrorox.catconvert.resources.mali_bold
import dev.jotrorox.catconvert.resources.mali_regular
import dev.jotrorox.catconvert.resources.mali_semibold
import org.jetbrains.compose.resources.Font

// The desktop app's look (apps/desktop/src/styles.css on main), so that CatConvert is the same everywhere. Material
// only carries the colors and text styles; the controls are in Controls.kt. Cards are surfaceContainer, the fields
// on them surfaceContainerLowest, and lines surfaceContainerHighest.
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
    surfaceContainerLowest = Color(0xFFFFF6F3),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFF2DADC),
    outline = Color(0xFF7D6064),
    outlineVariant = Color(0xFFE7E1E2),
    inverseSurface = Color(0xFF3B2226),
    inverseOnSurface = Color(0xFFFFFFFF),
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
    surfaceContainerLowest = Color(0xFF1C1216),
    surfaceContainer = Color(0xFF2A1B21),
    surfaceContainerHighest = Color(0xFF3D2A31),
    outline = Color(0xFFB99CA3),
    outlineVariant = Color(0xFF42303A),
    inverseSurface = Color(0xFF3D2932),
    inverseOnSurface = Color(0xFFFBEEF1),
)

@Composable
private fun typography(): Typography {
    val display = FontFamily(
        Font(
            resource = Res.font.grandstander,
            weight = FontWeight.ExtraBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(800)),
        ),
    )
    val body = FontFamily(
        Font(Res.font.mali_regular, FontWeight.Normal),
        Font(Res.font.mali_semibold, FontWeight.SemiBold),
        Font(Res.font.mali_bold, FontWeight.Bold),
    )
    fun title(size: Int) = TextStyle(
        fontFamily = display,
        fontWeight = FontWeight.ExtraBold,
        fontSize = size.sp,
        lineHeight = 1.15.em,
        letterSpacing = (-0.01).em,
    )
    fun text(size: Int, lineHeight: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = body,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
    )
    return Typography(
        headlineLarge = title(38),
        headlineMedium = title(32),
        titleMedium = text(17, 23, FontWeight.Bold),
        titleSmall = text(15, 20, FontWeight.SemiBold),
        bodyLarge = text(16, 23),
        bodyMedium = text(15, 21),
        bodySmall = text(13, 18),
        labelSmall = text(11, 14, FontWeight.SemiBold),
    )
}

@Composable
fun CatConvertTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = typography(),
    ) {
        CompositionLocalProvider(LocalIndication provides PressIndication, content = content)
    }
}
