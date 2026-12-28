package com.openschedule.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.model.ThemeMode

data class CourseColors(
    val container: Color,
    val onContainer: Color,
)

// 小U 品牌色：奶龙黄 + 奶白纸面 + 墨黑文字（视觉锚点与 App Logo 一致）
val XiaouYellow = Color(0xFFFFD400)
val XiaouYellowBright = Color(0xFFFFE14D)
val XiaouButter = Color(0xFFFFF3CC)
val XiaouCream = Color(0xFFFFF9EE)
val XiaouInk = Color(0xFF1C1B18)
val XiaouMuted = Color(0xFF777168)
val XiaouHoney = Color(0xFF8A6500)
val XiaouLine = Color(0xFFEFE6D6)
val XiaouCard = Color(0xFFFFFFFF)

/** 浅色用深蜜糖棕，深色用奶龙黄；用于选中态文字/图标，保证浅底可读。 */
val LocalBrandAccent = staticCompositionLocalOf { XiaouHoney }

private val LightColors = lightColorScheme(
    primary = XiaouInk,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE98A),
    onPrimaryContainer = Color(0xFF2B2200),
    secondary = XiaouHoney,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFF0B8),
    onSecondaryContainer = Color(0xFF3D2F00),
    tertiary = Color(0xFF9A5B2E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE2D0),
    onTertiaryContainer = Color(0xFF3F1F0C),
    background = XiaouCream,
    onBackground = XiaouInk,
    surface = XiaouCard,
    onSurface = XiaouInk,
    surfaceVariant = Color(0xFFF6EFE2),
    onSurfaceVariant = Color(0xFF787168),
    outline = Color(0xFFDCD2C0),
    outlineVariant = Color(0xFFEFE6D6),
    error = Color(0xFFD5483B),
    onError = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFCF5),
    surfaceContainer = Color(0xFFFBF5E9),
    surfaceContainerHigh = Color(0xFFF5EDDD),
    surfaceContainerHighest = Color(0xFFEFE5D2),
    inverseSurface = Color(0xFF33302A),
    inverseOnSurface = Color(0xFFFFF9EE),
)

private val DarkColors = darkColorScheme(
    primary = XiaouYellowBright,
    onPrimary = Color(0xFF2A2200),
    primaryContainer = Color(0xFF4A3B00),
    onPrimaryContainer = Color(0xFFFFE89B),
    secondary = Color(0xFFE6C36A),
    onSecondary = Color(0xFF3B2F00),
    secondaryContainer = Color(0xFF4C3F16),
    onSecondaryContainer = Color(0xFFFFE6A3),
    tertiary = Color(0xFFF3B58A),
    onTertiary = Color(0xFF48210A),
    tertiaryContainer = Color(0xFF4D2C16),
    onTertiaryContainer = Color(0xFFFFDCC6),
    background = Color(0xFF131210),
    onBackground = Color(0xFFF6F1E7),
    surface = Color(0xFF1E1C18),
    onSurface = Color(0xFFF6F1E7),
    surfaceVariant = Color(0xFF2B2822),
    onSurfaceVariant = Color(0xFFB7AF9F),
    outline = Color(0xFF565044),
    outlineVariant = Color(0xFF343028),
    error = Color(0xFFFF8A7A),
    onError = Color(0xFF4A0B03),
    surfaceContainerLowest = Color(0xFF15130F),
    surfaceContainerLow = Color(0xFF1B1915),
    surfaceContainer = Color(0xFF211E19),
    surfaceContainerHigh = Color(0xFF2A2620),
    surfaceContainerHighest = Color(0xFF332E27),
    inverseSurface = Color(0xFFF6F1E7),
    inverseOnSurface = Color(0xFF33302A),
)

// 课表色板：与暖奶油底色同一色温的低饱和莫兰迪色，浅底深字
private val LightCourseColors = listOf(
    CourseColors(Color(0xFFFFE9A6), Color(0xFF5C4500)), // butter
    CourseColors(Color(0xFFDCEBCF), Color(0xFF31471F)), // sage
    CourseColors(Color(0xFFFFDCC7), Color(0xFF6B3618)), // peach
    CourseColors(Color(0xFFD6E8F5), Color(0xFF1F4560)), // sky
    CourseColors(Color(0xFFF7D9DE), Color(0xFF6B2A35)), // rose
    CourseColors(Color(0xFFE7DEF7), Color(0xFF3F2B63)), // lilac
    CourseColors(Color(0xFFF2E3CF), Color(0xFF5C4526)), // sand
    CourseColors(Color(0xFFD6EEE8), Color(0xFF1F4D43)), // mint
    CourseColors(Color(0xFFF5D6C2), Color(0xFF67361E)), // clay
    CourseColors(Color(0xFFDEE1F7), Color(0xFF333A6C)), // periwinkle
    CourseColors(Color(0xFFF0E6B8), Color(0xFF544600)), // flax
    CourseColors(Color(0xFFE0EAD8), Color(0xFF35452B)), // moss
    CourseColors(Color(0xFFFFE0D0), Color(0xFF6E3B24)), // apricot
    CourseColors(Color(0xFFD8E6F0), Color(0xFF294860)), // haze
    CourseColors(Color(0xFFF0DDE8), Color(0xFF5C2D4A)), // mauve
    CourseColors(Color(0xFFCDE9E2), Color(0xFF1A4A41)), // jade
    CourseColors(Color(0xFFE6E1F3), Color(0xFF3C3160)), // lavender gray
    CourseColors(Color(0xFFF6DFC4), Color(0xFF64411C)), // caramel
    CourseColors(Color(0xFFDFE6D2), Color(0xFF39442B)), // olive mist
    CourseColors(Color(0xFFF4D8D0), Color(0xFF6B3226)), // blush clay
)

private val DarkCourseColors = listOf(
    CourseColors(Color(0xFF5A4A12), Color(0xFFFFE9A6)),
    CourseColors(Color(0xFF2E4424), Color(0xFFDCEBCF)),
    CourseColors(Color(0xFF54321E), Color(0xFFFFDCC7)),
    CourseColors(Color(0xFF223F55), Color(0xFFD6E8F5)),
    CourseColors(Color(0xFF522A33), Color(0xFFF7D9DE)),
    CourseColors(Color(0xFF3A2D59), Color(0xFFE7DEF7)),
    CourseColors(Color(0xFF4A3B29), Color(0xFFF2E3CF)),
    CourseColors(Color(0xFF23443D), Color(0xFFD6EEE8)),
    CourseColors(Color(0xFF55301D), Color(0xFFF5D6C2)),
    CourseColors(Color(0xFF2E345D), Color(0xFFDEE1F7)),
    CourseColors(Color(0xFF4A400F), Color(0xFFF0E6B8)),
    CourseColors(Color(0xFF31402A), Color(0xFFE0EAD8)),
    CourseColors(Color(0xFF5A3320), Color(0xFFFFE0D0)),
    CourseColors(Color(0xFF274156), Color(0xFFD8E6F0)),
    CourseColors(Color(0xFF4A2A42), Color(0xFFF0DDE8)),
    CourseColors(Color(0xFF1F443B), Color(0xFFCDE9E2)),
    CourseColors(Color(0xFF342C55), Color(0xFFE6E1F3)),
    CourseColors(Color(0xFF53381A), Color(0xFFF6DFC4)),
    CourseColors(Color(0xFF334026), Color(0xFFDFE6D2)),
    CourseColors(Color(0xFF573027), Color(0xFFF4D8D0)),
)

val LocalCourseColors = staticCompositionLocalOf { LightCourseColors }
val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, lineHeight = 38.sp),
        headlineMedium = base.headlineMedium.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, lineHeight = 34.sp),
        headlineSmall = base.headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, lineHeight = 30.sp),
        titleLarge = base.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, lineHeight = 26.sp),
        titleMedium = base.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, lineHeight = 23.sp),
        titleSmall = base.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp, lineHeight = 20.sp),
        bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.1).sp, lineHeight = 24.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 18.sp),
        labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp, lineHeight = 18.sp),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp, lineHeight = 14.sp),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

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
        LocalBrandAccent provides if (dark) XiaouYellowBright else XiaouHoney,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}