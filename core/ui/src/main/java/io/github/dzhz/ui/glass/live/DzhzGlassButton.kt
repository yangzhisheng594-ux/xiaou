// 来自 ItosEO/COUI-Kit / 岱宗盒子 compose-dzhz-ui（MPL-2.0），小U 适配入口。
// 圆钮直接走岱宗浮层玻璃渲染链路：glassFloatingSurface + GlassShadowRenderer + GlassCausticShader
// + GlassFloatingShader（AGSL 材质/描边/内光晕/外焦散/真实投影一起算），不是 Compose shadow 近似。
package io.github.dzhz.ui.glass.live

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.dzhz.ui.theme.LocalIsDarkTheme

@Composable
fun DzhzGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: String? = null,
    visualSize: Dp = 40.dp,
    contentColor: Color? = null,
    onVisualBounds: ((Rect) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val density = LocalDensity.current.density
    val ink = contentColor ?: if (dark) Color(0xE6FFFFFF) else Color(0xE617181B)
    val tintedContentColor = if (enabled) ink else ink.copy(alpha = ink.alpha * 0.38f)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "dzhzGlassButtonScale",
    )
    // 岱宗圆钮实测表面：浅色 #F5F5F5、深色 #262628；作为玻璃采样底色（backing）垫在材质与焦散下面。
    val surface = if (dark) Color(0xFF262628) else Color(0xFFF5F5F5)

    if (!glassEffectsSupported) {
        DzhzGlassButtonFallback(
            onClick = onClick, modifier = modifier, enabled = enabled, description = description,
            visualSize = visualSize, surface = surface, dark = dark, scale = scale,
            interaction = interaction, onVisualBounds = onVisualBounds, content = content,
        )
        return
    }

    val renderer = remember { GlassFloatingRenderer.standalone() }
    val contentLayer = rememberGraphicsLayer()
    val backdrop = rememberGlassBackdrop()
    val shape = GlassTopAppBarButtonDefaults.circleShape
    val material = remember(dark) { GlassTopAppBarButtonDefaults.material(dark = dark, capsule = false) }
    val shadow = remember(dark, density) {
        GlassTopAppBarButtonDefaults.shadow(dark = dark, capsule = false, density = density, contour = true)
    }
    var boundsSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = modifier
            .size(48.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(visualSize)
                .onSizeChanged { boundsSize = it }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .onGloballyPositioned { if (onVisualBounds != null) onVisualBounds(it.boundsInRoot()) }
                .glassFloatingSurface(
                    backdrop = backdrop,
                    renderer = renderer,
                    material = material,
                    shadow = shadow,
                    shape = shape,
                    contentLayer = contentLayer,
                    contourGlowEnabled = true,
                    foregroundComposition = true,
                    beforeContent = null,
                    useMenuLightEdge = false,
                    backing = { surface },
                    surface = {
                        GlassFloatingSurface(
                            bounds = Rect(Offset.Zero, Size(boundsSize.width.toFloat(), boundsSize.height.toFloat())),
                            cornerWeight = 2f,
                        )
                    },
                ),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent { contentLayer.record { this@drawWithContent.drawContent() } }
                    .clip(shape),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides tintedContentColor,
                ) { content() }
            }
        }
    }
}

@Composable
private fun DzhzGlassButtonFallback(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    description: String?,
    visualSize: Dp,
    surface: Color,
    dark: Boolean,
    scale: Float,
    interaction: MutableInteractionSource,
    onVisualBounds: ((Rect) -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(visualSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .onGloballyPositioned { if (onVisualBounds != null) onVisualBounds(it.boundsInRoot()) }
                .clip(GlassTopAppBarButtonDefaults.circleShape)
                .drawBehind { drawCircle(surface) },
            contentAlignment = Alignment.Center,
        ) {
            Box(contentAlignment = Alignment.Center) { content() }
        }
    }
}
