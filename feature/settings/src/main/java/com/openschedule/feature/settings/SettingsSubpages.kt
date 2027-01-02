package com.openschedule.feature.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.model.AppSettings
import com.openschedule.core.data.PrivacyDocs
import com.openschedule.core.model.ThemeMode
import com.openschedule.core.ui.SectionTitle
import com.openschedule.core.ui.SettingsCard
import com.openschedule.core.ui.XiaouAccent
import com.openschedule.core.ui.XiaouAccentDark
import com.openschedule.core.ui.onAccentColor
import com.openschedule.core.ui.parseHexColor
import com.openschedule.core.ui.toHexColor

internal enum class SettingsPage(val title: String) {
    HOME("设置"),
    APPEARANCE("外观"),
    GENERAL("通用设置"),
    AI_MODEL("AI 模型服务"),
    NOTICE("公告与引导"),
    FEEDBACK("反馈与日志"),
    PRIVACY("隐私与合规"),
    ABOUT("关于"),
    ABOUT_APP("关于小U"),
    CREDITS("致谢开源"),
}

@Composable
internal fun SettingsHomeContent(onOpen: (SettingsPage) -> Unit) {
    SettingsCard {
        SettingsGroupRow(
            icon = Icons.Rounded.Palette,
            tint = SettingsColors.Purple,
            title = "外观",
            subtitle = "主题取色、深色模式、界面质感、简化光效",
            onClick = { onOpen(SettingsPage.APPEARANCE) },
        )
        SettingsDivider()
        SettingsGroupRow(
            icon = Icons.Rounded.Settings,
            tint = SettingsColors.Teal,
            title = "通用设置",
            subtitle = "校园账号、课表导入、桌面小组件、助手与插件",
            onClick = { onOpen(SettingsPage.GENERAL) },
        )
    }
    Spacer(Modifier.height(12.dp))
    SettingsCard {
        SettingsGroupRow(
            icon = Icons.Rounded.AutoAwesome,
            tint = SettingsColors.Purple,
            title = "AI 模型服务",
            subtitle = "自配 HTTPS 模型服务、API Key 与能力开关",
            onClick = { onOpen(SettingsPage.AI_MODEL) },
        )
        SettingsDivider()
        SettingsGroupRow(
            icon = Icons.Rounded.Campaign,
            tint = SettingsColors.Orange,
            title = "公告与引导",
            subtitle = "历史公告、新手引导",
            onClick = { onOpen(SettingsPage.NOTICE) },
        )
        SettingsDivider()
        SettingsGroupRow(
            icon = Icons.Rounded.Feedback,
            tint = SettingsColors.Pink,
            title = "反馈与日志",
            subtitle = "应用内反馈、导出运行日志",
            onClick = { onOpen(SettingsPage.FEEDBACK) },
        )
    }
    Spacer(Modifier.height(12.dp))
    SettingsCard {
        SettingsGroupRow(
            icon = Icons.Rounded.PrivacyTip,
            tint = SettingsColors.Indigo,
            title = "隐私与合规",
            subtitle = "隐私政策、用户协议、数据开关",
            onClick = { onOpen(SettingsPage.PRIVACY) },
        )
        SettingsDivider()
        SettingsGroupRow(
            icon = Icons.Rounded.Info,
            tint = SettingsColors.Blue,
            title = "关于",
            subtitle = "版本号、项目主页、致谢开源",
            onClick = { onOpen(SettingsPage.ABOUT) },
        )
    }
}

@Composable
internal fun AppearanceSettingsContent(
    settings: AppSettings,
    wallpaperStatus: String,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onOpenWallpaper: () -> Unit,
) {
    var showThemeColor by remember { mutableStateOf(false) }
    var showThemeMode by remember { mutableStateOf(false) }
    var showTexture by remember { mutableStateOf(false) }

    SectionTitle("主题")
    SettingsCard {
        ThemeColorRow(settings = settings, onClick = { showThemeColor = true })
        SettingsDivider()
        SettingsIconRow(
            icon = Icons.Rounded.DarkMode,
            tint = SettingsColors.Purple,
            title = "深色模式",
            subtitle = "跟随系统或手动切换",
            value = when (settings.themeMode) {
                ThemeMode.SYSTEM -> "跟随系统"
                ThemeMode.LIGHT -> "浅色"
                ThemeMode.DARK -> "深色"
            },
            onClick = { showThemeMode = true },
        )
        SettingsDivider()
        SettingsIconRow(
            icon = Icons.Rounded.Layers,
            tint = SettingsColors.Blue,
            title = "界面质感",
            subtitle = "卡片与面板的材质表现",
            value = if (settings.flatSurface) "纯色扁平" else "通透玻璃",
            onClick = { showTexture = true },
        )
        SettingsDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIcon(Icons.Rounded.AutoAwesome, SettingsColors.Blue)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "简化光效",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "关闭卡片高光、折射与底部图标透镜",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.reducedEffects,
                onCheckedChange = { enabled ->
                    onUpdate { it.copy(reducedEffects = enabled) }
                },
            )
        }
    }

    SectionTitle("背景")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.Wallpaper,
            tint = SettingsColors.Teal,
            title = "壁纸",
            subtitle = "全局壁纸或按页面单独设置",
            value = wallpaperStatus,
            onClick = onOpenWallpaper,
        )
    }

    if (showThemeColor) {
        ThemeColorDialog(
            initialLightHex = settings.customAccentLight,
            initialDarkHex = settings.customAccentDark,
            onDismiss = { showThemeColor = false },
            onConfirm = { light, dark ->
                onUpdate { it.copy(customAccentLight = light, customAccentDark = dark) }
            },
            onReset = {
                onUpdate { it.copy(customAccentLight = null, customAccentDark = null) }
            },
        )
    }
    if (showThemeMode) {
        SettingsChoiceDialog(
            title = "深色模式",
            options = listOf(
                Triple(ThemeMode.SYSTEM.name, "跟随系统", "跟着手机系统的浅色 / 深色自动切换"),
                Triple(ThemeMode.LIGHT.name, "浅色", "始终使用浅色界面"),
                Triple(ThemeMode.DARK.name, "深色", "始终使用深色界面"),
            ),
            selectedKey = settings.themeMode.name,
            onSelect = { key ->
                val mode = ThemeMode.entries.firstOrNull { it.name == key } ?: ThemeMode.SYSTEM
                onUpdate { it.copy(themeMode = mode) }
                showThemeMode = false
            },
            onDismiss = { showThemeMode = false },
        )
    }
    if (showTexture) {
        SettingsChoiceDialog(
            title = "界面质感",
            options = listOf(
                Triple("glass", "通透玻璃", "保留卡片高光、渐变与清透折射，接近岱宗盒子质感"),
                Triple("flat", "纯色扁平", "卡片改为纯色底，无渐变与高光，更轻更省电"),
            ),
            selectedKey = if (settings.flatSurface) "flat" else "glass",
            onSelect = { key ->
                onUpdate { it.copy(flatSurface = key == "flat") }
                showTexture = false
            },
            onDismiss = { showTexture = false },
        )
    }
}

@Composable
private fun ThemeColorRow(
    settings: AppSettings,
    onClick: () -> Unit,
) {
    val light = parseHexColor(settings.customAccentLight) ?: XiaouAccent
    val dark = parseHexColor(settings.customAccentDark) ?: XiaouAccentDark
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIcon(Icons.Rounded.Palette, SettingsColors.Purple)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "主题取色",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                if (settings.customAccentLight == null && settings.customAccentDark == null) {
                    "默认品牌蓝 · 可分别设置浅色 / 深色"
                } else {
                    "浅色 ${toHexColor(light)} · 深色 ${toHexColor(dark)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        // 左浅右深两个色点，和岱宗盒子自定义主题色行一致
        ColorDot(color = light, size = 18)
        Spacer(Modifier.width(5.dp))
        ColorDot(color = dark, size = 18)
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
internal fun NoticeSettingsContent(
    announcementUnread: Int,
    announcementCount: Int,
    onOpenAnnouncements: () -> Unit,
    onReplayOnboarding: () -> Unit,
) {
    SectionTitle("公告")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.Campaign,
            tint = SettingsColors.Orange,
            title = "历史公告",
            subtitle = "查看全部校园通知与版本公告",
            value = when {
                announcementUnread > 0 -> "$announcementUnread 条未读"
                announcementCount > 0 -> "全部已读"
                else -> "暂无"
            },
            onClick = onOpenAnnouncements,
        )
    }
    SectionTitle("引导")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.AutoAwesome,
            tint = SettingsColors.Pink,
            title = "新手引导",
            subtitle = "重新播放功能介绍与初始化流程",
            value = "回看",
            onClick = onReplayOnboarding,
        )
    }
}

@Composable
internal fun FeedbackSettingsContent(
    exportingLog: Boolean,
    onOpenFeedback: () -> Unit,
    onExportLogs: () -> Unit,
) {
    SectionTitle("反馈")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.Feedback,
            tint = SettingsColors.Blue,
            title = "反馈",
            subtitle = "应用内直接提交，不需要跳转分享",
            value = "写反馈",
            onClick = onOpenFeedback,
        )
        SettingsDivider()
        SettingsIconRow(
            icon = Icons.Rounded.Description,
            tint = SettingsColors.Teal,
            title = "导出日志",
            subtitle = "导出运行日志并分享给开发者排查问题",
            value = if (exportingLog) "正在导出" else "导出",
            onClick = onExportLogs,
        )
    }
}

@Composable
internal fun AboutSettingsContent(
    versionName: String,
    profileLogoRes: Int?,
    updateState: UpdateState,
    onCheckUpdate: () -> Unit,
    onOpenProjectHome: () -> Unit,
    onOpenCredits: () -> Unit,
    onOpenAboutApp: () -> Unit,
) {
    SettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onOpenAboutApp)
                .padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (profileLogoRes != null) {
                Image(
                    painter = painterResource(profileLogoRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
                Spacer(Modifier.width(16.dp))
            }
            Text(
                "小U",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "v$versionName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }

    SectionTitle("关于")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.SystemUpdateAlt,
            tint = SettingsColors.Green,
            title = "检查更新",
            subtitle = "从 GitHub Release 获取新版本",
            value = when (updateState) {
                is UpdateState.Available -> updateState.info.version
                is UpdateState.Downloading -> "下载中"
                is UpdateState.Ready -> "待安装"
                is UpdateState.DownloadFailed -> "下载失败"
                is UpdateState.UpToDate -> "已是最新"
                else -> null
            },
            onClick = onCheckUpdate,
        )
        SettingsDivider()
        SettingsIconRow(
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            tint = SettingsColors.Blue,
            title = "项目主页",
            subtitle = "GitHub · yangzhisheng594-ux/xiaou",
            value = "打开",
            onClick = onOpenProjectHome,
        )
        SettingsDivider()
        SettingsIconRow(
            icon = Icons.Rounded.Star,
            tint = SettingsColors.Purple,
            title = "致谢开源",
            subtitle = "上游项目、开源许可与特别感谢",
            value = "查看",
            onClick = onOpenCredits,
        )
    }

    SectionTitle("许可")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.Description,
            tint = SettingsColors.BlueGray,
            title = "本应用许可",
            subtitle = "应用主体 AGPL-3.0 · 插件接口 Apache-2.0 · 名称与图标保留所有权利",
            showChevron = false,
        )
    }
}

/**
 * 关于小U 详情页：从「关于」页顶部「小U v版本号」那一行点进来。
 * 先给应用介绍与愿景，再写作者（友友校园 · 狮山百事通 / 第一作者杨志胜 / 团队成员共同贡献）与联系方式。
 */
@Composable
internal fun AboutAppContent(
    versionName: String,
    profileLogoRes: Int?,
    onOpenUrl: (String) -> Unit,
    onCopy: (label: String, text: String) -> Unit,
) {
    SettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (profileLogoRes != null) {
                Image(
                    painter = painterResource(profileLogoRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(18.dp)),
                )
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("小U", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "v$versionName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    PrivacyDocs.SUBTITLE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    SectionTitle("应用介绍")
    SettingsCard {
        Text(
            PrivacyDocs.INTRO,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    SectionTitle("应用愿景")
    SettingsCard {
        Text(
            PrivacyDocs.VISION,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    SectionTitle("开发者")
    SettingsCard {
        AboutInfoLine("作者", PrivacyDocs.AUTHOR)
        SettingsDivider()
        AboutInfoLine("第一作者", PrivacyDocs.FIRST_AUTHOR)
        SettingsDivider()
        AboutInfoLine("团队分工", "团队成员共同参与开发、运营与维护")
    }

    SectionTitle("联系渠道")
    SettingsCard {
        AboutContactRow(
            icon = Icons.Rounded.Forum,
            tint = SettingsColors.Green,
            label = "微信公众号",
            value = PrivacyDocs.OFFICIAL_ACCOUNT,
            onClick = { onCopy("公众号", PrivacyDocs.OFFICIAL_ACCOUNT) },
            onCopy = { onCopy("公众号", PrivacyDocs.OFFICIAL_ACCOUNT) },
        )
        SettingsDivider()
        AboutContactRow(
            icon = Icons.Rounded.Mail,
            tint = SettingsColors.Blue,
            label = "邮箱",
            value = PrivacyDocs.EMAIL,
            onClick = { onOpenUrl("mailto:${PrivacyDocs.EMAIL}") },
            onCopy = { onCopy("邮箱", PrivacyDocs.EMAIL) },
        )
        SettingsDivider()
        AboutContactRow(
            icon = Icons.Rounded.Code,
            tint = SettingsColors.Indigo,
            label = "代码仓库",
            value = PrivacyDocs.REPO_LABEL,
            onClick = { onOpenUrl(PrivacyDocs.REPO_URL) },
            onCopy = { onCopy("仓库链接", PrivacyDocs.REPO_URL) },
        )
    }
}

@Composable
private fun AboutContactRow(
    icon: ImageVector,
    tint: Color,
    label: String,
    value: String,
    onClick: () -> Unit,
    onCopy: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIcon(icon, tint)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onCopy) {
            Text("复制", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AboutInfoLine(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private data class CreditItem(
    val name: String,
    val author: String,
    val license: String,
    val summary: String,
    val url: String? = null,
    val licenseColor: Color,
)

private val OpenSourceCredits = listOf(
    CreditItem(
        name = "开源大学 OpeningSchool",
        author = "PanSomeone（华农学生、本项目合伙人之一）",
        license = "AGPL-3.0",
        summary = "小U 的上游项目基座。感谢原作者把整套校园教务工具开源，本项目在其基础上继续修改与扩展。",
        url = "https://github.com/PanSomeone/OpeningSchool",
        licenseColor = SettingsColors.Green,
    ),
    CreditItem(
        name = "Mika",
        author = "wangzan101",
        license = "Apache-2.0",
        summary = "小U 助手引擎与部分助手界面组件的来源，感谢作者开源。",
        url = "https://github.com/wangzan101/Mika",
        licenseColor = SettingsColors.Orange,
    ),
    CreditItem(
        name = "长江雨课堂 yuketang-mcp",
        author = "powercess（@powercess/yuketang-mcp）",
        license = "MIT",
        summary = "雨课堂只读接口协议参考。小U 的雨课堂页面按该项目的公开接口实现读取课表、待办与消息。",
        url = "https://github.com/powercess/yuketang-mcp",
        licenseColor = SettingsColors.Blue,
    ),
    CreditItem(
        name = "岱宗盒子 / compose-dzhz-ui",
        author = "西安交通大学 岱宗盒子开源社区",
        license = "GPL-3.0",
        summary = "跳一跳、液态玻璃导航、首页布局、助手面板动效、设置页彩色图标与主动消息气泡的设计与源码参考。",
        url = "https://github.com/xjtu-dzhz/dzhz",
        licenseColor = SettingsColors.Purple,
    ),
    CreditItem(
        name = "Shizuku API",
        author = "RikkaApps",
        license = "MIT",
        summary = "校园小窗等系统能力检查使用的只读身份与权限接口。",
        url = "https://github.com/RikkaApps/Shizuku-API",
        licenseColor = SettingsColors.Teal,
    ),
    CreditItem(
        name = "充电桩在哪儿（华农版）",
        author = "杨卓恺（墨衫）",
        license = "版权归原作者所有",
        summary = "华农充电桩实时数据接口、点位坐标与页面设计参考，数据与设计版权归原作者。",
        url = "https://bus.hzau.edu.cn/cdz/",
        licenseColor = SettingsColors.Lime,
    ),
)

@Composable
internal fun CreditsSettingsContent(onOpenUrl: (String) -> Unit) {
    SectionTitle("写在前面")
    SettingsCard {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(
                "小U 不是从零长出来的。教务适配、助手引擎、液态玻璃、小游戏与设置页体验，都站在一批愿意公开代码、接口文档和设计经验的作者肩膀上。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "下面逐项写清楚上游项目、作者与开源许可。若有署名或许可标注遗漏，欢迎通过项目主页联系我们，我们会第一时间补上。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionTitle("上游项目与特别感谢")
    SettingsCard {
        OpenSourceCredits.forEachIndexed { index, item ->
            if (index > 0) SettingsDivider()
            CreditRow(item = item, onClick = item.url?.let { url -> { onOpenUrl(url) } })
        }
    }

    SectionTitle("第三方基础库")
    SettingsCard {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CreditLine("AndroidX / Jetpack Compose / Kotlin", "Apache-2.0")
            CreditLine("OkHttp / Retrofit / kotlinx.serialization / kotlinx.coroutines", "Apache-2.0")
            CreditLine("Jsoup", "MIT")
            CreditLine("Open-Meteo 天气数据", "CC BY 4.0")
            CreditLine("AreaCity-JsSpider-StatsGov 行政区划数据", "MIT")
            CreditLine("热水插件（移植自 798QuSiBa）", "感谢原作者")
        }
    }

    SectionTitle("本应用许可")
    SettingsCard {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CreditLine("小U 应用主体（app / core / feature / 内置插件）", "AGPL-3.0")
            CreditLine("core:plugin-api 与外部插件适配示例", "Apache-2.0")
            CreditLine("名称「小U / 开源大学」、Logo、图标与截图", "保留所有权利")
            Spacer(Modifier.height(4.dp))
            Text(
                "完整许可文本与第三方位移说明随 APK 打包在 assets/licenses/，也可在项目主页查看 LICENSE、NOTICE 与 third_party/ 目录。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CreditRow(
    item: CreditItem,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(32.dp)
                .clip(CircleShape)
                .background(item.licenseColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Star,
                contentDescription = null,
                tint = item.licenseColor,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (onClick != null) {
                    Icon(
                        Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "打开链接",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                item.author,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.license,
                    style = MaterialTheme.typography.labelSmall,
                    color = item.licenseColor,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(item.licenseColor.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Text(
                item.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun CreditLine(name: String, license: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            "· $name",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            license,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SettingsChoiceDialog(
    title: String,
    options: List<Triple<String, String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEach { (key, label, description) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { onSelect(key) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = key == selectedKey,
                            onClick = { onSelect(key) },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
