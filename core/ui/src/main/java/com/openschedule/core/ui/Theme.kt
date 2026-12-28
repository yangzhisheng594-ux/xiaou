package com.openschedule.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.openschedule.core.model.ThemeMode
import androidx.compose.foundation.isSystemInDarkTheme

data class CourseColors(
    val container: Color,
    val onContainer: Color,
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0071E3),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEBFF),
    onPrimaryContainer = Color(0xFF002B5C),
    secondary = Color(0xFF0E7C66),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6F3EA),
    onSecondaryContainer = Color(0xFF06352B),
    background = Color(0xFFF5F5F7),
    onBackground = Color(0xFF1D1D1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1D1D1F),
    surfaceVariant = Color(0xFFF0F0F3),
    onSurfaceVariant = Color(0xFF6E6E73),
    outline = Color(0xFFD2D2D7),
    outlineVariant = Color(0xFFE5E5EA),
    error = Color(0xFFD70015),
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF2997FF),
    onPrimary = Color(0xFF002B5C),
    primaryContainer = Color(0xFF0A3D73),
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFF75DBC4),
    onSecondary = Color(0xFF00382D),
    secondaryContainer = Color(0xFF155244),
    onSecondaryContainer = Color(0xFFC2F5E8),
    background = Color(0xFF0B0B0D),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF1C1C1E),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFA1A1A6),
    outline = Color(0xFF48484A),
    outlineVariant = Color(0xFF2C2C2E),
    error = Color(0xFFFF6961),
    onError = Color(0xFF3B0005),
)

private val LightCourseColors = listOf(
    CourseColors(Color(0xFFDCE7FF), Color(0xFF14306B)), // blue
    CourseColors(Color(0xFFD8F5E5), Color(0xFF0C4A31)), // green
    CourseColors(Color(0xFFFFE6CC), Color(0xFF6B3A00)), // orange
    CourseColors(Color(0xFFFBDDE8), Color(0xFF6B2143)), // pink
    CourseColors(Color(0xFFE7DFFF), Color(0xFF3A2670)), // purple
    CourseColors(Color(0xFFD9F2F5), Color(0xFF0E4A52)), // teal
    CourseColors(Color(0xFFECEFCF), Color(0xFF444A0F)), // olive
    CourseColors(Color(0xFFFFE3D9), Color(0xFF662414)), // coral
    CourseColors(Color(0xFFE4E7EC), Color(0xFF2A2F37)), // slate
    CourseColors(Color(0xFFF1E2FF), Color(0xFF4B2A66)), // violet
    CourseColors(Color(0xFFDDE9FF), Color(0xFF123A66)), // indigo
    CourseColors(Color(0xFFE2F5D7), Color(0xFF214A16)), // lime
    CourseColors(Color(0xFFFFF2CC), Color(0xFF5C4300)), // amber
    CourseColors(Color(0xFFFFDDE2), Color(0xFF6B1A24)), // rose
    CourseColors(Color(0xFFD6F0FF), Color(0xFF0D3D56)), // sky
    CourseColors(Color(0xFFD9F5EC), Color(0xFF0A463A)), // mint
    CourseColors(Color(0xFFE8E1FF), Color(0xFF34245E)), // lavender
    CourseColors(Color(0xFFFFE7D6), Color(0xFF663616)), // peach
    CourseColors(Color(0xFFE3EBDD), Color(0xFF33432A)), // sage
    CourseColors(Color(0xFFF8DDF5), Color(0xFF5E1C58)), // magenta
)

private val DarkCourseColors = listOf(
    CourseColors(Color(0xFF223B69), Color(0xFFD8E4FF)),
    CourseColors(Color(0xFF173D2F), Color(0xFFB9F2D6)),
    CourseColors(Color(0xFF4A3418), Color(0xFFFFDFB0)),
    CourseColors(Color(0xFF46222F), Color(0xFFFFD3E2)),
    CourseColors(Color(0xFF342A52), Color(0xFFE3D6FF)),
    CourseColors(Color(0xFF173C42), Color(0xFFC3F1F7)),
    CourseColors(Color(0xFF353A18), Color(0xFFE7EDB4)),
    CourseColors(Color(0xFF45281F), Color(0xFFFFD8C8)),
    CourseColors(Color(0xFF2A2F37), Color(0xFFE1E5EB)),
    CourseColors(Color(0xFF3B2A4B), Color(0xFFF0D9FF)),
    CourseColors(Color(0xFF1C3158), Color(0xFFD3E2FF)),
    CourseColors(Color(0xFF2C451B), Color(0xFFD9F5C2)),
    CourseColors(Color(0xFF463B12), Color(0xFFFFE9A8)),
    CourseColors(Color(0xFF4F2329), Color(0xFFFFD7DE)),
    CourseColors(Color(0xFF123A54), Color(0xFFC9EEFF)),
    CourseColors(Color(0xFF123E35), Color(0xFFC8F5E8)),
    CourseColors(Color(0xFF30264F), Color(0xFFE3D8FF)),
    CourseColors(Color(0xFF4B2F1D), Color(0xFFFFDDC2)),
    CourseColors(Color(0xFF33412A), Color(0xFFE0EDD3)),
    CourseColors(Color(0xFF4A2147), Color(0xFFF8D6F3)),
)

val LocalCourseColors = staticCompositionLocalOf { LightCourseColors }
val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, lineHeight = 34.sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, lineHeight = 28.sp),
        titleLarge = base.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, lineHeight = 28.sp),
        titleMedium = base.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, lineHeight = 22.sp),
        titleSmall = base.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp, lineHeight = 20.sp),
        bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.1).sp, lineHeight = 22.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 21.sp),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 18.sp),
        labelLarge = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp, lineHeight = 18.sp),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
        labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp, lineHeight = 13.sp),
    )
}

@Composable
fun OpenScheduleTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(
        LocalCourseColors provides if (dark) DarkCourseColors else LightCourseColors,
        LocalIsDarkTheme provides dark,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}
