package com.openschedule.app

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith

/**
 * 岱宗盒子式「缩 + 放」页面转场：
 * - 推入：旧页面向后退（缩到 0.88 并压暗退场），新页面从 0.80 放大到 1。
 * - 返回：当前页面向外缩走（缩到 0.80 并淡出），上一页从 0.88 放大回 1。
 * 页面本体在进出时同时带缩放和透明度变化，不再只是淡入淡出。
 */
internal fun zoomPushTransform(): ContentTransform =
    (fadeIn(tween(220, delayMillis = 20), initialAlpha = 0.25f) +
        scaleIn(tween(380, easing = FastOutSlowInEasing), initialScale = 0.80f)) togetherWith
        (fadeOut(tween(380, easing = LinearOutSlowInEasing), targetAlpha = 0f) +
            scaleOut(tween(380, easing = FastOutSlowInEasing), targetScale = 0.88f))

internal fun zoomPopTransform(): ContentTransform =
    (fadeIn(tween(200), initialAlpha = 0.85f) +
        scaleIn(tween(380, easing = FastOutSlowInEasing), initialScale = 0.88f)) togetherWith
        (fadeOut(tween(360), targetAlpha = 0f) +
            scaleOut(tween(380, easing = FastOutSlowInEasing), targetScale = 0.80f))

internal fun zoomTransform(push: Boolean): ContentTransform =
    if (push) zoomPushTransform() else zoomPopTransform()