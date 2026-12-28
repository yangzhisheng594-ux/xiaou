package com.openschedule.app.support

// 虚拟屏逻辑尺寸与触点坐标换算（参考 Mika display 几何工具，Apache-2.0）。

/** 物理缓冲不变，四分之一圈时交换宽高；ROTATION_0/90/180/270 对应 0/1/2/3。 */
internal data class DisplayFrame(val bufferWidth: Int, val bufferHeight: Int, val rotation: Int) {
    private val sideways get() = rotation == 1 || rotation == 3
    val width: Int get() = if (sideways) bufferHeight else bufferWidth
    val height: Int get() = if (sideways) bufferWidth else bufferHeight
}

/** 将视图内像素位置归一化为 [0f, 1f]。 */
internal fun normalizeTouchCoord(px: Float, extent: Int): Float {
    if (extent <= 0 || !px.isFinite()) return 0f
    return (px / extent.toFloat()).coerceIn(0f, 1f)
}

/** 将 [0f, 1f] 归一化坐标换算到虚拟屏逻辑像素区间 [0, displayExtent - 1]。 */
internal fun scaleTouchToDisplay(norm: Float, displayExtent: Int): Float {
    if (displayExtent <= 1 || !norm.isFinite()) return 0f
    return (norm.coerceIn(0f, 1f) * (displayExtent - 1).toFloat()).coerceIn(0f, (displayExtent - 1).toFloat())
}