package com.openschedule.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme

/** 设置/指南纠错等入口共用的全屏应用内反馈页，提交直接入库，不再弹系统分享。 */
@Composable
fun FeedbackDialog(subject: String, initialCategory: String? = null, close: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(onBack = close)
        CompositionLocalProvider(LocalFloatingNavSpace provides 0.dp) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (dark) Color.Black else Color(0xFFF0F1F2))
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                FeedbackFormScreen(subject = subject, onBack = close, initialCategory = initialCategory)
            }
        }
    }
}