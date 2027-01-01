// 来自 ItosEO/COUI-Kit，MPL-2.0，已改名并修改，见 THIRD_PARTY_NOTICES.md。
package io.github.dzhz.ui.glass.live

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import kotlin.math.min

/** 与岱宗盒子一致：AGSL / 浮层玻璃特效只在 Android 15+ 开启，低版本走实底兜底。 */
val glassEffectsSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

@Composable
internal fun rememberDisplayShortSideDp(): Lazy<Float> {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        lazy(LazyThreadSafetyMode.NONE) {
            val smallest = configuration.smallestScreenWidthDp
            if (smallest > 0) smallest.toFloat()
            else min(configuration.screenWidthDp, configuration.screenHeightDp).toFloat()
        }
    }
}
