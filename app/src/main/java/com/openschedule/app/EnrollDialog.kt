package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** 选课入口：先看指南，或直接进入教育教学在线选课。 */
@Composable
internal fun EnrollDialog(
    onDismiss: () -> Unit,
    onOpenSelection: () -> Unit,
) {
    var showGuide by rememberSaveable { mutableStateOf(false) }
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
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(22.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (showGuide) {
                            IconButton(onClick = { showGuide = false }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = if (showGuide) "选课指南" else "选课",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (!showGuide) {
                        Text(
                            text = "先看怎么选，或直接进系统选课。",
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        EnrollOptionCard(
                            title = "选课指南",
                            desc = "三步看懂流程、规则和时间",
                            icon = Icons.AutoMirrored.Rounded.MenuBook,
                            accent = Color(0xFF4F46E5),
                            onClick = { showGuide = true },
                        )
                        Spacer(Modifier.height(12.dp))
                        EnrollOptionCard(
                            title = "直接进入选课",
                            desc = "打开教育教学在线，自动填好账号",
                            icon = Icons.AutoMirrored.Rounded.Login,
                            accent = Color(0xFF0D9488),
                            onClick = onOpenSelection,
                        )
                    } else {
                        GuideStep(
                            number = "1",
                            title = "打开选课系统",
                            body = "点下面的「直接进入选课」，会自动打开教育教学在线并填好学号、密码。",
                        )
                        GuideStep(
                            number = "2",
                            title = "点「学生选课」",
                            body = "进入后找到【推荐服务】（旧版叫【我的服务】）→【学生选课】，再按提示选课。",
                        )
                        GuideStep(
                            number = "3",
                            title = "查课表确认",
                            body = "选完去【信息查询】→【学生课表查询】，课表里看得到才算选上。",
                        )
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
                                    "• 不用抢课：选课结果和提交时间无关\n" +
                                        "• 通识选修课每学期最多 4 学分\n" +
                                        "• MOOC 每期 1 门、在校累计 2 门，不计 GPA\n" +
                                        "• 轮次：海选 → 查结果 → 正选 → 补退选",
                                    fontSize = 15.sp,
                                    lineHeight = 25.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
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
            }
        }
    }
}

@Composable
private fun EnrollOptionCard(
    title: String,
    desc: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = lerp(MaterialTheme.colorScheme.surface, accent, 0.12f),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).background(accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(desc, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
