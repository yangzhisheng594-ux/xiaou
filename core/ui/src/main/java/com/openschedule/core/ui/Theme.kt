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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.model.ThemeMode
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

data class CourseColors(
    val container: Color,
    val onContainer: Color,
)

// 小U 品牌色：大面积白底 + 墨黑主按钮，品牌蓝只做小面积强调，呼应 App Logo
val XiaouBlue = Color(0xFF6DAFFD)
val XiaouAccent = Color(0xFF2F6FD6)
val XiaouAccentDark = Color(0xFF8FBEFF)
val XiaouAccentSoft = Color(0xFFEAF3FF)
val XiaouInk = Color(0xFF17181B)
val XiaouMuted = Color(0xFF5E6470)
val XiaouLine = Color(0xFFE8EAEE)
val XiaouCard = Color(0xFFFFFFFF)
val XiaouSoft = Color(0xFFF5F6F8)

/** 浅色用高可读品牌蓝，深色用浅品牌蓝；只用于选中态文字/图标与小面积点缀。 */
val LocalBrandAccent = staticCompositionLocalOf { XiaouAccent }

/** 简化光效：关闭卡片高光、折射与底部图标透镜，保留基础玻璃质感。 */
val LocalReducedEffects = staticCompositionLocalOf { false }

/** 界面质感：true 时卡片改为纯色扁平底，不再画玻璃渐变与高光。 */
val LocalFlatSurface = staticCompositionLocalOf { false }

private val HexColorRegex = Regex("^#?([0-9a-fA-F]{6})$")

/** 解析 #RRGGBB / RRGGBB；非法输入返回 null。 */
fun parseHexColor(hex: String?): Color? {
    val raw = hex?.trim().orEmpty()
    val match = HexColorRegex.matchEntire(raw) ?: return null
    val rgb = match.groupValues[1].toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}

/** Color 转 #RRGGBB（大写）。 */
fun toHexColor(color: Color): String = String.format(
    Locale.US,
    "#%02X%02X%02X",
    (color.red.coerceIn(0f, 1f) * 255f).roundToInt(),
    (color.green.coerceIn(0f, 1f) * 255f).roundToInt(),
    (color.blue.coerceIn(0f, 1f) * 255f).roundToInt(),
)

internal fun relativeLuminance(color: Color): Float {
    fun channel(v: Float): Float =
        if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * channel(color.red) + 0.7152f * channel(color.green) + 0.0722f * channel(color.blue)
}

fun contrastRatio(a: Color, b: Color): Float {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    val lighter = maxOf(la, lb)
    val darker = minOf(la, lb)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/**
 * 主题色可读性门：小面积文字/图标要落在背景上读得清。
 * 不达标时向背景的反方向混色（浅底往黑收、深底往白提），直到达到 [minRatio]。
 */
fun ensureAccentContrast(
    color: Color,
    background: Color,
    minRatio: Float = 4.5f,
): Color {
    if (contrastRatio(color, background) >= minRatio) return color
    val target = if (relativeLuminance(background) > 0.5f) Color.Black else Color.White
    var t = 0.05f
    while (t < 1f) {
        val candidate = lerp(color, target, t)
        if (contrastRatio(candidate, background) >= minRatio) return candidate
        t += 0.05f
    }
    return target
}

/** 主题色按钮上的字色：亮色用深字，暗色用白字，保证和自选主色对比达到 4.5:1。 */
fun onAccentColor(accent: Color): Color {
    val ink = Color(0xFF10233F)
    val preferred = if (contrastRatio(ink, accent) >= contrastRatio(Color.White, accent)) ink else Color.White
    if (contrastRatio(preferred, accent) >= 4.5f) return preferred
    // 极少数中间亮度色：深墨色还差一点，退到纯黑/纯白保证可读
    return if (contrastRatio(Color.Black, accent) >= contrastRatio(Color.White, accent)) {
        Color.Black
    } else {
        Color.White
    }
}

private val LightColors = lightColorScheme(
    primary = XiaouInk,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEAF3FF),
    onPrimaryContainer = Color(0xFF17458A),
    secondary = XiaouAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF3FF),
    onSecondaryContainer = Color(0xFF17458A),
    tertiary = Color(0xFF5B6B82),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEDF1F6),
    onTertiaryContainer = Color(0xFF1E2A3A),
    background = Color.White,
    onBackground = XiaouInk,
    surface = XiaouCard,
    onSurface = XiaouInk,
    surfaceVariant = XiaouSoft,
    onSurfaceVariant = XiaouMuted,
    outline = Color(0xFFD7DAE0),
    outlineVariant = XiaouLine,
    error = Color(0xFFD5483B),
    onError = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFBFC),
    surfaceContainer = Color(0xFFF5F6F8),
    surfaceContainerHigh = Color(0xFFEFF1F4),
    surfaceContainerHighest = Color(0xFFE7EAEE),
    inverseSurface = Color(0xFF1F2126),
    inverseOnSurface = Color(0xFFF5F6F8),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF4F6F9),
    onPrimary = Color(0xFF15171B),
    primaryContainer = Color(0xFF263447),
    onPrimaryContainer = Color(0xFFD9E8FF),
    secondary = XiaouAccentDark,
    onSecondary = Color(0xFF0C2A52),
    secondaryContainer = Color(0xFF1E3250),
    onSecondaryContainer = Color(0xFFD6E7FF),
    tertiary = Color(0xFFA9BACF),
    onTertiary = Color(0xFF172433),
    tertiaryContainer = Color(0xFF2A3442),
    onTertiaryContainer = Color(0xFFD7E2EF),
    background = Color(0xFF0E1014),
    onBackground = Color(0xFFF3F5F8),
    surface = Color(0xFF171A20),
    onSurface = Color(0xFFF3F5F8),
    surfaceVariant = Color(0xFF232831),
    onSurfaceVariant = Color(0xFFA4ABB7),
    outline = Color(0xFF3C4350),
    outlineVariant = Color(0xFF292E37),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF450A06),
    surfaceContainerLowest = Color(0xFF0B0D11),
    surfaceContainerLow = Color(0xFF12151A),
    surfaceContainer = Color(0xFF1B1F26),
    surfaceContainerHigh = Color(0xFF232831),
    surfaceContainerHighest = Color(0xFF2C323D),
    inverseSurface = Color(0xFFF3F5F8),
    inverseOnSurface = Color(0xFF1F2228),
)

// 课表色板：明亮清透的多巴胺校园色，浅底深字；每色有色相、有饱和度，不再用莫兰迪/灰调
private val LightCourseColors = listOf(
    CourseColors(Color(0xFFB1C9FB), Color(0xFF0B2B6F)), // blue
    CourseColors(Color(0xFFB1FBCC), Color(0xFF0B6F30)), // green
    CourseColors(Color(0xFFFBD0B1), Color(0xFF6F350B)), // orange
    CourseColors(Color(0xFFB1E4FB), Color(0xFF0B506F)), // sky
    CourseColors(Color(0xFFFBB1B1), Color(0xFF6F0B0B)), // red
    CourseColors(Color(0xFFD7B1FB), Color(0xFF3F0B6F)), // purple
    CourseColors(Color(0xFFFBE0B1), Color(0xFF6F4B0B)), // amber
    CourseColors(Color(0xFFB1FBF5), Color(0xFF0B6F67)), // teal
    CourseColors(Color(0xFFB5B1FB), Color(0xFF100B6F)), // indigo
    CourseColors(Color(0xFFDEFBB1), Color(0xFF476F0B)), // lime
    CourseColors(Color(0xFFFBB1C1), Color(0xFF6F0B21)), // rose
    CourseColors(Color(0xFFB1F1FB), Color(0xFF0B626F)), // cyan
    CourseColors(Color(0xFFB1FBE2), Color(0xFF0B6F4E)), // emerald
    CourseColors(Color(0xFFCCB1FB), Color(0xFF300B6F)), // violet
    CourseColors(Color(0xFFFBECB1), Color(0xFF6F5B0B)), // yellow
    CourseColors(Color(0xFFB1D6FB), Color(0xFF0B3D6F)), // ocean
    CourseColors(Color(0xFFBEFBB1), Color(0xFF1C6F0B)), // grass
    CourseColors(Color(0xFFFBC4B1), Color(0xFF6F240B)), // coral
    CourseColors(Color(0xFFFBB1FB), Color(0xFF6F0B6F)), // orchid
    CourseColors(Color(0xFFB1BEFB), Color(0xFF0B1C6F)), // periwinkle
)

private val DarkCourseColors = listOf(
    CourseColors(Color(0xFF163474), Color(0xFFD8E4FD)),
    CourseColors(Color(0xFF167438), Color(0xFFD8FDE6)),
    CourseColors(Color(0xFF743D16), Color(0xFFFDE8D8)),
    CourseColors(Color(0xFF165674), Color(0xFFD8F1FD)),
    CourseColors(Color(0xFF741616), Color(0xFFFDD8D8)),
    CourseColors(Color(0xFF461674), Color(0xFFEBD8FD)),
    CourseColors(Color(0xFF745116), Color(0xFFFDEFD8)),
    CourseColors(Color(0xFF16746C), Color(0xFFD8FDFA)),
    CourseColors(Color(0xFF1B1674), Color(0xFFDAD8FD)),
    CourseColors(Color(0xFF4E7416), Color(0xFFEEFDD8)),
    CourseColors(Color(0xFF74162A), Color(0xFFFDD8E0)),
    CourseColors(Color(0xFF166774), Color(0xFFD8F8FD)),
    CourseColors(Color(0xFF167454), Color(0xFFD8FDF1)),
    CourseColors(Color(0xFF381674), Color(0xFFE6D8FD)),
    CourseColors(Color(0xFF746116), Color(0xFFFDF6D8)),
    CourseColors(Color(0xFF164574), Color(0xFFD8EBFD)),
    CourseColors(Color(0xFF267416), Color(0xFFDEFDD8)),
    CourseColors(Color(0xFF742D16), Color(0xFFFDE1D8)),
    CourseColors(Color(0xFF741674), Color(0xFFFDD8FD)),
    CourseColors(Color(0xFF162674), Color(0xFFD8DEFD)),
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

private fun lightSchemeWithAccent(accent: Color) = LightColors.copy(
    secondary = accent,
    onSecondary = onAccentColor(accent),
    secondaryContainer = lerp(accent, Color.White, 0.86f),
    onSecondaryContainer = ensureAccentContrast(accent, lerp(accent, Color.White, 0.86f)),
    primaryContainer = lerp(accent, Color.White, 0.90f),
    onPrimaryContainer = ensureAccentContrast(lerp(accent, Color.Black, 0.12f), lerp(accent, Color.White, 0.90f)),
    tertiary = accent,
)

private fun darkSchemeWithAccent(accent: Color) = DarkColors.copy(
    secondary = accent,
    onSecondary = onAccentColor(accent),
    secondaryContainer = lerp(accent, Color(0xFF0E1014), 0.72f),
    onSecondaryContainer = ensureAccentContrast(accent, lerp(accent, Color(0xFF0E1014), 0.72f)),
    primaryContainer = lerp(accent, Color(0xFF0E1014), 0.80f),
    onPrimaryContainer = ensureAccentContrast(accent, lerp(accent, Color(0xFF0E1014), 0.80f)),
    tertiary = accent,
)

@Composable
fun OpenScheduleTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentLightHex: String? = null,
    accentDarkHex: String? = null,
    reducedEffects: Boolean = false,
    flatSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val lightAccent = ensureAccentContrast(parseHexColor(accentLightHex) ?: XiaouAccent, Color.White)
    val darkBackground = Color(0xFF0E1014)
    val darkAccent = ensureAccentContrast(parseHexColor(accentDarkHex) ?: XiaouAccentDark, darkBackground)
    val accent = if (dark) darkAccent else lightAccent
    CompositionLocalProvider(
        LocalCourseColors provides if (dark) DarkCourseColors else LightCourseColors,
        LocalIsDarkTheme provides dark,
        LocalBrandAccent provides accent,
        LocalReducedEffects provides reducedEffects,
        LocalFlatSurface provides flatSurface,
    ) {
        MaterialTheme(
            colorScheme = if (dark) darkSchemeWithAccent(darkAccent) else lightSchemeWithAccent(lightAccent),
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
