package com.openschedule.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

fun defaultWebLoadingStages(): List<String> = listOf(
    "正在建立安全连接…",
    "正在验证校园身份…",
    "正在加载页面内容…",
)

/**
 * 网页/WebView 整屏加载页：动画 + 正在打开什么 + 分阶段状态 + 抗焦虑提示。
 * 取代原先只在顶部放一条细长进度条的做法；放在 WebView 下层，加载期间把 WebView 隐藏即可避免被真实 View 盖住。
 */
@Composable
fun WebLoadingScreen(
    host: String = "",
    title: String = "正在打开网页",
    modifier: Modifier = Modifier,
    stages: List<String> = defaultWebLoadingStages(),
    detail: String? = null,
    slow: Boolean = false,
    onContinueWaiting: (() -> Unit)? = null,
    onOpenInSystem: (() -> Unit)? = null,
) {
    val accent = LocalBrandAccent.current
    val bg = MaterialTheme.colorScheme.background
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var stageIndex by remember(stages) { mutableIntStateOf(0) }
    LaunchedEffect(stages) {
        stageIndex = 0
        if (stages.size <= 1) return@LaunchedEffect
        while (true) {
            delay(1700L)
            stageIndex = (stageIndex + 1) % stages.size
        }
    }
    val stage = stages.getOrElse(stageIndex % stages.size.coerceAtLeast(1)) { stages.firstOrNull().orEmpty() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .background(
                Brush.verticalGradient(
                    colors = listOf(accent.copy(alpha = 0.055f), Color.Transparent, Color.Transparent),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            XiaouLoader(size = 68.dp, color = accent)
            Spacer(Modifier.height(22.dp))
            Text(
                text = title,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(7.dp))
            Crossfade(
                targetState = stage,
                animationSpec = tween(durationMillis = 220),
                label = "web_loading_stage",
            ) {
                Text(
                    text = it,
                    fontSize = 13.sp,
                    color = muted,
                    textAlign = TextAlign.Center,
                )
            }
            if (!detail.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = detail,
                    fontSize = 11.sp,
                    color = muted.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(20.dp))
            if (slow) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 330.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "加载有点慢",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "校内系统在校外通常需先连接 aTrust。可以继续等，或换系统浏览器打开。",
                        fontSize = 12.sp,
                        color = muted,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp,
                    )
                    if (onContinueWaiting != null || onOpenInSystem != null) {
                        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                            if (onContinueWaiting != null) {
                                TextButton(onClick = onContinueWaiting) { Text("继续等待", fontSize = 12.sp) }
                            }
                            if (onOpenInSystem != null) {
                                TextButton(onClick = onOpenInSystem) { Text("用系统浏览器", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = 0.075f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.65f)),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "首次打开校内系统，多等几秒是正常的",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
