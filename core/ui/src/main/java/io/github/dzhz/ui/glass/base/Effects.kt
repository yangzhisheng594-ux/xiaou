// 改自 kyant backdrop 2.0.1（https://github.com/Kyant0/AndroidLiquidGlass ，Apache-2.0，Copyright 2025 Kyant），见 THIRD_PARTY_NOTICES.md。
package io.github.dzhz.ui.glass.base

import android.graphics.BlurMaskFilter
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.nativePaint

/** 先做自己、再做 [other]。 */
@RequiresApi(android.os.Build.VERSION_CODES.S)
fun RenderEffect?.chain(other: RenderEffect): RenderEffect =
    if (this != null) {
        android.graphics.RenderEffect.createChainEffect(
            other.asAndroidRenderEffect(),
            this.asAndroidRenderEffect()
        ).asComposeRenderEffect()
    } else {
        other
    }

@RequiresApi(android.os.Build.VERSION_CODES.TIRAMISU)
fun RuntimeShaderEffect(runtimeShader: RuntimeShader, uniformShaderName: String): RenderEffect =
    android.graphics.RenderEffect.createRuntimeShaderEffect(
        runtimeShader.asAndroidRuntimeShader(),
        uniformShaderName
    ).asComposeRenderEffect()

@RequiresApi(android.os.Build.VERSION_CODES.S)
fun ColorFilterEffect(renderEffect: RenderEffect? = null, colorFilter: ColorFilter): RenderEffect =
    if (renderEffect != null) {
        android.graphics.RenderEffect.createColorFilterEffect(
            colorFilter.asAndroidColorFilter(),
            renderEffect.asAndroidRenderEffect()
        ).asComposeRenderEffect()
    } else {
        android.graphics.RenderEffect.createColorFilterEffect(
            colorFilter.asAndroidColorFilter(),
        ).asComposeRenderEffect()
    }

/** 把 [foreground] 的结果盖在 [background] 的结果上（SrcOver），两边的输入都是这一层的内容。 */
@RequiresApi(android.os.Build.VERSION_CODES.S)
fun OverlayEffect(background: RenderEffect, foreground: RenderEffect): RenderEffect =
    android.graphics.RenderEffect.createBlendModeEffect(
        background.asAndroidRenderEffect(),
        foreground.asAndroidRenderEffect(),
        android.graphics.BlendMode.SRC_OVER,
    ).asComposeRenderEffect()

fun Paint.blur(radius: Float) {
    this.nativePaint.maskFilter =
        if (radius > 0f) BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) else null
}
