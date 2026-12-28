package com.openschedule.app.support

import kotlin.math.roundToInt

// 悬浮球可摆放的区域（像素）：算法沿用 Mika CapsuleDocking（Apache-2.0），
// 小U 只保留悬浮球用到的按比例换算与边界夹取。
internal data class DockBounds(
    val width: Int, val left: Int, val top: Int, val right: Int, val bottom: Int,
    val edgeLeft: Int, val edgeRight: Int,
)

internal object DockMath {
    /** 高为 [h] 的悬浮球按 [fraction] 摆时的上边。 */
    fun y(fraction: Float, area: DockBounds, h: Int): Int =
        area.top + (fraction.coerceIn(0f, 1f) * range(area, h)).roundToInt()

    /** 上边在 [y] 时的高度比例。 */
    fun fraction(y: Int, area: DockBounds, h: Int): Float {
        val r = range(area, h)
        return if (r == 0) 0f else ((y - area.top).toFloat() / r).coerceIn(0f, 1f)
    }

    /** 从 [y] 往下放不下时往上挪，不越过上下边界。 */
    fun fitY(y: Int, area: DockBounds, h: Int): Int = y.coerceIn(area.top, maxOf(area.top, area.bottom - h))

    /** 拖动中窗口的左边，最多让看得见的球贴到屏幕边。 */
    fun dragX(x: Int, area: DockBounds, w: Int): Int =
        x.coerceIn(area.edgeLeft, maxOf(area.edgeLeft, area.edgeRight - w))

    private fun range(area: DockBounds, h: Int) = maxOf(0, area.bottom - area.top - h)
}