package com.openschedule.app

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.openschedule.R
import com.openschedule.core.ui.LocalIsDarkTheme
import kotlinx.coroutines.delay

/** 小U 小人偶的四套 3D 小沙僧状态立绘（docs/design/doll-source.png 经 process_doll.py 绿幕抠像而来）。 */
internal enum class DollMood(val res: Int) {
    IDLE(R.drawable.doll_idle),
    THINK(R.drawable.doll_think),
    HAPPY(R.drawable.doll_happy),
    SLEEP(R.drawable.doll_sleep),
}

/** 静置多久后小人偶盘腿打坐。 */
private const val DOLL_REST_AFTER_MS = 45_000L

/**
 * 小U 的虚拟人偶（参照豆包 3D 桌面助手形态）：待机呼吸、思考托腮、收工欢呼、静置打坐四态，
 * 纵向形变锚在脚底，拖动放大、点按 Q 弹回弹；位置与手势仍由外层 AssistantOverlay 的悬浮球容器管理。
 */
@Composable
internal fun AssistantDoll(
    s: AssistantState,
    dragging: Boolean,
    pokeTick: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dark = LocalIsDarkTheme.current

    // 干完活 → 欢呼两秒半 → 回到待机
    var worked by remember { mutableStateOf(false) }
    var celebrating by remember { mutableStateOf(false) }
    LaunchedEffect(s.busy) {
        if (s.busy) {
            worked = true
            celebrating = false
        } else if (worked) {
            worked = false
            celebrating = true
            delay(2400)
            celebrating = false
        }
    }
    // 一段时间不找它 → 原地打坐；被戳、开聊、干活都会重新计时
    var resting by remember { mutableStateOf(false) }
    LaunchedEffect(s.busy, s.panel, pokeTick) {
        resting = false
        if (!s.busy) {
            delay(DOLL_REST_AFTER_MS)
            if (!s.busy) resting = true
        }
    }
    val mood = when {
        s.busy -> DollMood.THINK
        celebrating -> DollMood.HAPPY
        resting -> DollMood.SLEEP
        else -> DollMood.IDLE
    }

    // 点一下的 Q 弹回弹
    val poke = remember { Animatable(1f) }
    LaunchedEffect(pokeTick) {
        if (pokeTick > 0) {
            poke.snapTo(0.82f)
            poke.animateTo(1f, spring(dampingRatio = 0.36f, stiffness = 380f))
        }
    }
    val dragScale by animateFloatAsState(
        targetValue = if (dragging) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 520f),
        label = "dollDragScale",
    )

    val wave = rememberInfiniteTransition(label = "dollWave")
    val breath by wave.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "dollBreath",
    )
    val bobDp = when (mood) {
        DollMood.IDLE -> -2.6f * breath
        DollMood.THINK -> -1.2f * breath
        DollMood.HAPPY -> -7f * breath
        DollMood.SLEEP -> 0f
    }
    val squashX = when (mood) {
        DollMood.IDLE -> 1f - 0.008f * breath
        DollMood.THINK -> 1f
        DollMood.HAPPY -> 1f + 0.03f * breath
        DollMood.SLEEP -> 1f + 0.014f * breath
    }
    val squashY = when (mood) {
        DollMood.IDLE -> 1f + 0.016f * breath
        DollMood.THINK -> 1f + 0.006f * breath
        DollMood.HAPPY -> 1f + 0.03f * breath
        DollMood.SLEEP -> 1f + 0.018f * breath
    }
    val tilt = when (mood) {
        DollMood.IDLE -> (breath - 0.5f) * 2.2f
        DollMood.THINK -> (breath - 0.5f) * -3.2f
        DollMood.HAPPY -> (breath - 0.5f) * 4.5f
        DollMood.SLEEP -> 0f
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 柔光只在深色底上把深棕头发托出来；浅色底不画光晕，保持透明人偶干净贴合页面
            val glow = if (dark) 0.30f else 0f
            if (glow > 0f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF4C8DF6).copy(alpha = glow), Color.Transparent),
                        center = Offset(w * 0.5f, h * 0.56f),
                        radius = w * 0.52f,
                    ),
                    radius = w * 0.52f,
                    center = Offset(w * 0.5f, h * 0.56f),
                )
            }
            // 脚下投影：呼吸/跳动时缩小变淡，像真的离地
            val lift = if (mood == DollMood.SLEEP) 0f else breath.coerceIn(0f, 1f)
            drawOval(
                color = Color.Black.copy(alpha = (if (dark) 0.30f else 0.16f) * (1f - 0.35f * lift)),
                topLeft = Offset(w * (0.24f + 0.04f * lift), h * 0.895f),
                size = Size(w * (0.52f - 0.08f * lift), h * 0.06f),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = with(density) { bobDp.dp.toPx() }
                    rotationZ = tilt
                    val k = dragScale * poke.value
                    scaleX = squashX * k
                    scaleY = squashY * k
                    // 锚在脚底：呼吸拉长、拖动放大都从地面往上长，不会浮空漂移
                    transformOrigin = TransformOrigin(0.5f, 0.92f)
                },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(targetState = mood, animationSpec = tween(180), label = "dollMood") { m ->
                Image(
                    painter = painterResource(m.res),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
