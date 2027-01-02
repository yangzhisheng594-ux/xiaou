package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 选课指南内容模型：带版本与更新时间，和弹窗外壳解耦。
 * 入口弹窗、选课系统网页内工具栏都读同一份 EnrollGuideRepository.current。
 */
internal data class EnrollGuideStep(val number: String, val title: String, val body: String)

internal data class EnrollGuide(
    val version: String,
    val updatedAt: String,
    val steps: List<EnrollGuideStep>,
    val notes: List<String>,
)

internal object EnrollGuideRepository {
    const val CURRENT_VERSION = "v2027.01"
    const val CURRENT_UPDATED_AT = "2027-01-02"

    val current: EnrollGuide = EnrollGuide(
        version = CURRENT_VERSION,
        updatedAt = CURRENT_UPDATED_AT,
        steps = listOf(
            EnrollGuideStep(
                number = "1",
                title = "打开选课系统",
                body = "点下面的「直接进入选课」，会自动打开教育教学在线并填好学号、密码。",
            ),
            EnrollGuideStep(
                number = "2",
                title = "点「学生选课」",
                body = "进入后找到【推荐服务】（旧版叫【我的服务】）→【学生选课】，再按提示选课。",
            ),
            EnrollGuideStep(
                number = "3",
                title = "查课表确认",
                body = "选完去【信息查询】→【学生课表查询】，课表里看得到才算选上。",
            ),
        ),
        notes = listOf(
            "不用抢课：选课结果和提交时间无关",
            "通识选修课每学期最多 4 学分",
            "MOOC 每期 1 门、在校累计 2 门，不计 GPA",
            "轮次：海选 → 查结果 → 正选 → 补退选",
        ),
    )
}

/** 选课指南正文（步骤 + 注意事项 + 版本号 + 可选「直接进入选课」按钮）。 */
@Composable
internal fun EnrollGuideContent(
    guide: EnrollGuide,
    onOpenSelection: (() -> Unit)? = null,
    showVersion: Boolean = true,
) {
    guide.steps.forEach { step ->
        GuideStep(number = step.number, title = step.title, body = step.body)
    }
    Spacer(Modifier.height(4.dp))
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = lerp(MaterialTheme.colorScheme.surface, Color(0xFF4F46E5), 0.10f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                "记住这几点",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                guide.notes.joinToString("\n") { "• $it" },
                fontSize = 15.sp,
                lineHeight = 25.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
    if (showVersion) {
        Spacer(Modifier.height(10.dp))
        Text(
            "指南版本 ${guide.version} · 更新于 ${guide.updatedAt}",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (onOpenSelection != null) {
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onOpenSelection,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488)),
        ) {
            Text("直接进入选课", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * 独立窗口的选课指南弹窗：用于选课系统网页内（CampusBrowser）的固定工具栏入口。
 * 必须用 Dialog（独立 Window）而不是同 Activity 的 ModalBottomSheet，否则会被真实 WebView 盖住。
 */
@Composable
internal fun EnrollGuideDialog(
    guide: EnrollGuide = EnrollGuideRepository.current,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 640.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "选课指南",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    EnrollGuideContent(guide = guide, onOpenSelection = null)
                }
            }
        }
    }
}

@Composable
private fun GuideStep(number: String, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Box(
            Modifier.size(28.dp).background(Color(0xFF4F46E5), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(
                body,
                fontSize = 15.sp,
                lineHeight = 23.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
