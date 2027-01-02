package com.openschedule.adapter.xiaou

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import com.wangzan101.mika.settings.ThemeAccent
import com.wangzan101.mika.ui.LocalMarkdownLook
import com.wangzan101.mika.ui.MarkdownLook
import com.wangzan101.mika.ui.MarkdownText
import com.wangzan101.mika.ui.theme.LocalMikaColors
import com.wangzan101.mika.ui.theme.palette

/**
 * 复用 Mika 聊天页的 Markdown 渲染（commonmark）：粗体、标题、列表、代码、引用、表格和可点链接。
 * app 只经这个防腐层入口调用，不直接引用 Mika 类。
 */
@Composable
fun XiaouMarkdownText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    strongColor: Color = style.color,
    markerColor: Color = style.color.copy(alpha = 0.55f),
    codeFill: Color = style.color.copy(alpha = 0.08f),
    quoteFill: Color = style.color.copy(alpha = 0.05f),
    streaming: Boolean = false,
) {
    val colors = remember(dark) { palette(dark, ThemeAccent.Blue) }
    CompositionLocalProvider(
        LocalMikaColors provides colors,
        LocalMarkdownLook provides MarkdownLook(
            gap = 6,
            flatHeadings = true,
            strongInk = strongColor,
            markerInk = markerColor,
            quoteFill = quoteFill,
            codeFill = codeFill,
        )
    ) {
        MarkdownText(markdown = text, style = style, modifier = modifier, streaming = streaming)
    }
}
