// 来自 ItosEO/COUI-Kit，MPL-2.0，已改名并修改，见 THIRD_PARTY_NOTICES.md。
package io.github.dzhz.ui.glass.live

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize

/**
 * 按图层自己的大小裁切，录制前调用。
 *
 * 不能只写 `clip = true`：桌面、网页上 Compose 会把那一刻的大小（还没录制，是 0）记成轮廓、之后不再更新，
 * 整层就什么都画不出来。
 */
internal fun GraphicsLayer.clipTo(size: IntSize) {
    setRectOutline(Offset.Zero, size.toSize())
    clip = true
}
