package com.openschedule.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.data.FeedbackDraft
import com.openschedule.core.data.FeedbackEntry
import com.openschedule.core.data.FeedbackStore
import com.openschedule.core.data.FeedbackSubmitResult
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FbPrimary = Color(0xFF3482FF)
private val FbError = Color(0xFFE94634)
private val FbLightPageBg = Color(0xFFF0F1F2)
private val FbLightCardBg = Color.White
private val FbLightMuted = Color(0x99000000)
private val FbDarkPageBg = Color(0xFF000000)
private val FbDarkCardBg = Color(0xFF242424)
private val FbDarkMuted = Color(0x80FFFFFF)
private const val FB_RADIUS_DP = 24

private val FeedbackCategories = listOf("故障反馈", "体验建议", "新功能许愿", "内容纠错", "资料投稿", "其他")

private data class FeedbackContact(val label: String, val value: String)

private val FeedbackContacts = listOf(
    FeedbackContact("QQ", "1562602410"),
    FeedbackContact("邮箱", "1562602410@qq.com"),
    FeedbackContact("微信", "15194468376"),
)

private val timeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.getDefault())

/**
 * 应用内反馈页：分类选择 + 问题描述 + 选填联系方式 + 诊断信息开关，点击提交直接送达团队。
 * 提交成功展示回执与本地反馈记录，失败保留草稿可直接重试。
 */
@Composable
internal fun FeedbackFormScreen(
    subject: String,
    onBack: () -> Unit,
    onOpenTips: (() -> Unit)? = null,
    initialCategory: String? = null,
) {
    val context = LocalContext.current
    val store = remember(context) { FeedbackStore(context.applicationContext) }
    val history by store.history.collectAsStateWithLifecycle()
    val initialDraft = remember(subject) {
        store.savedDraft().takeIf { it.subject == subject } ?: FeedbackDraft(subject = subject)
    }
    var category by rememberSaveable(subject) {
        mutableStateOf(
            initialDraft.category.takeIf { it in FeedbackCategories }
                ?: initialCategory?.takeIf { it in FeedbackCategories }
                ?: FeedbackCategories.first(),
        )
    }
    var content by rememberSaveable(subject) { mutableStateOf(initialDraft.content) }
    var contact by rememberSaveable(subject) { mutableStateOf(initialDraft.contact) }
    var includeDiagnostics by rememberSaveable(subject) { mutableStateOf(initialDraft.includeDiagnostics) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var submittedId by rememberSaveable(subject) { mutableStateOf<String?>(null) }
    var copiedContact by remember { mutableStateOf<String?>(null) }
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(copiedContact) {
        if (copiedContact != null) {
            delay(1600)
            copiedContact = null
        }
    }

    LaunchedEffect(subject, category, content, contact, includeDiagnostics, submittedId) {
        if (submittedId == null) {
            store.saveDraft(FeedbackDraft(subject, category, content, contact, includeDiagnostics))
        }
    }

    val dark = LocalIsDarkTheme.current
    val pageBg = if (dark) FbDarkPageBg else FbLightPageBg
    val cardBg = if (dark) FbDarkCardBg else FbLightCardBg
    val ink = if (dark) Color(0xFFF2F2F2) else Color.Black
    val muted = if (dark) FbDarkMuted else FbLightMuted
    val fieldBg = if (dark) Color(0xFF2E2E2E) else Color(0xFFF4F4F5)
    val placeholder = if (dark) Color(0xFF7C7C7C) else Color(0xFFA9A9A9)
    val navigationSpace = LocalFloatingNavSpace.current

    val resetForm = {
        content = ""
        contact = ""
        category = FeedbackCategories.first()
        includeDiagnostics = true
        error = null
        submittedId = null
    }

    Box(modifier = Modifier.fillMaxSize().background(pageBg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = navigationSpace + 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 16.dp, top = 8.dp)
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = ink,
                        modifier = Modifier.size(24.dp),
                    )
                }
                val compactTitle = subject.length > 14
                Text(
                    text = subject,
                    fontSize = if (compactTitle) 19.sp else 24.sp,
                    lineHeight = if (compactTitle) 25.sp else 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    color = ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val done = submittedId
                if (done == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(FB_RADIUS_DP.dp))
                            .background(cardBg)
                            .padding(20.dp),
                    ) {
                        Text("提反馈", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = ink)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "有话直说，提交后会直接送达友友校园 · 狮山百事通团队，不用再转发给任何人。",
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = muted,
                        )
                        Spacer(Modifier.height(18.dp))

                        Text("反馈类型", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = muted)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FeedbackCategories.forEach { item ->
                                FbCategoryChip(
                                    label = item,
                                    selected = category == item,
                                    enabled = !submitting,
                                    ink = ink,
                                    fieldBg = fieldBg,
                                    onClick = {
                                        category = item
                                        error = null
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))

                        Text("问题描述", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = muted)
                        Spacer(Modifier.height(8.dp))
                        FbDescriptionField(
                            value = content,
                            onValueChange = {
                                content = it.take(FeedbackStore.MAX_CONTENT_LENGTH)
                                if (error != null) error = null
                            },
                            enabled = !submitting,
                            ink = ink,
                            muted = muted,
                            placeholder = placeholder,
                            fieldBg = fieldBg,
                        )
                        Spacer(Modifier.height(16.dp))

                        Text("联系方式（选填）", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = muted)
                        Spacer(Modifier.height(8.dp))
                        FbContactField(
                            value = contact,
                            onValueChange = { contact = it.take(80) },
                            enabled = !submitting,
                            ink = ink,
                            placeholder = placeholder,
                            fieldBg = fieldBg,
                        )
                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "附带设备与运行日志",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = ink,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "帮助定位问题，不包含账号密码",
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = muted,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Switch(
                                checked = includeDiagnostics,
                                onCheckedChange = { includeDiagnostics = it },
                                enabled = !submitting,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = FbPrimary,
                                    uncheckedThumbColor = Color.White,
                                    uncheckedTrackColor = if (dark) Color(0xFF4A4A4A) else Color(0xFFD9D9D9),
                                    checkedBorderColor = Color.Transparent,
                                    uncheckedBorderColor = Color.Transparent,
                                ),
                            )
                        }

                        if (error != null) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = error.orEmpty(),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = FbError,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }

                        Spacer(Modifier.height(18.dp))
                        FbPrimaryButton(
                            text = if (submitting) "正在提交…" else "提交反馈",
                            enabled = content.trim().length >= FeedbackStore.MIN_CONTENT_LENGTH && !submitting,
                            loading = submitting,
                            onClick = {
                                if (submitting) return@FbPrimaryButton
                                keyboard?.hide()
                                error = null
                                submitting = true
                                scope.launch {
                                    try {
                                        when (val result = store.submit(subject, category, content, contact, includeDiagnostics)) {
                                            is FeedbackSubmitResult.Success -> submittedId = result.entry.id
                                            is FeedbackSubmitResult.Failure -> error = result.message
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        error = "提交失败，请稍后重试"
                                    } finally {
                                        submitting = false
                                    }
                                }
                            },
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "点击提交即上传所填内容与所选诊断信息，不会读取账号密码。",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = muted.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(FB_RADIUS_DP.dp))
                            .background(cardBg)
                            .padding(horizontal = 20.dp, vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(FbPrimary.copy(alpha = if (dark) 0.22f else 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = FbPrimary,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("反馈已提交", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = ink)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "已送达友友校园 · 狮山百事通团队，感谢你的反馈。",
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = muted,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "反馈编号 $done",
                            fontSize = 12.sp,
                            color = muted.copy(alpha = 0.75f),
                        )
                        Spacer(Modifier.height(22.dp))
                        FbPrimaryButton(text = "完成", onClick = onBack)
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = resetForm) {
                            Text("继续反馈", fontSize = 14.sp, color = FbPrimary, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                FbContactCard(
                    cardBg = cardBg,
                    ink = ink,
                    muted = muted,
                    dark = dark,
                    copiedContact = copiedContact,
                    onCopy = { contact ->
                        clipboard?.let { manager ->
                            manager.setPrimaryClip(ClipData.newPlainText(contact.label, contact.value))
                            copiedContact = contact.value
                        }
                    },
                )

                if (history.isNotEmpty()) {
                    FbHistoryCard(history = history, cardBg = cardBg, ink = ink, muted = muted, dark = dark)
                }

                if (onOpenTips != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(FB_RADIUS_DP.dp))
                            .background(cardBg)
                            .fbPressable(onClick = onOpenTips)
                            .defaultMinSize(minHeight = 60.dp)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lightbulb,
                            contentDescription = null,
                            tint = Color(0xFFF5A623),
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("小贴士与常见问题", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink)
                            Spacer(Modifier.height(2.dp))
                            Text("冷门功能和常见问题", fontSize = 13.sp, color = muted)
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = muted.copy(alpha = 0.55f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FbCategoryChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    ink: Color,
    fieldBg: Color,
    onClick: () -> Unit,
) {
    val bg = if (selected) FbPrimary.copy(alpha = 0.11f) else fieldBg
    val fg = if (selected) FbPrimary else ink.copy(alpha = 0.76f)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .defaultMinSize(minHeight = 48.dp)
            .semantics { this.selected = selected }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
    }
}

@Composable
private fun FbDescriptionField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    ink: Color,
    muted: Color,
    placeholder: Color,
    fieldBg: Color,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (focused && enabled) FbPrimary else fieldBg,
        label = "fbDescriptionBorder",
    )
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 150.dp)
            .clip(shape)
            .background(fieldBg)
            .border(if (focused && enabled) 2.dp else 0.dp, borderColor, shape),
    ) {
        if (value.isEmpty()) {
            Text(
                text = "遇到了什么问题？在哪个页面？可以写一下复现步骤或你的建议…",
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = placeholder,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 32.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            textStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = ink),
            cursorBrush = SolidColor(FbPrimary),
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 30.dp),
        )
        Text(
            text = "${value.length}/${FeedbackStore.MAX_CONTENT_LENGTH}",
            fontSize = 11.sp,
            color = muted.copy(alpha = 0.7f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 10.dp),
        )
    }
}

@Composable
private fun FbContactField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    ink: Color,
    placeholder: Color,
    fieldBg: Color,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (focused && enabled) FbPrimary else fieldBg,
        label = "fbContactBorder",
    )
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fieldBg)
            .border(if (focused && enabled) 2.dp else 0.dp, borderColor, shape),
    ) {
        if (value.isEmpty()) {
            Text(
                text = "微信 / QQ / 邮箱，便于我们回复你",
                fontSize = 15.sp,
                color = placeholder,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = ink),
            cursorBrush = SolidColor(FbPrimary),
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
        )
    }
}

@Composable
private fun FbContactCard(
    cardBg: Color,
    ink: Color,
    muted: Color,
    dark: Boolean,
    copiedContact: String?,
    onCopy: (FeedbackContact) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FB_RADIUS_DP.dp))
            .background(cardBg)
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Text("直接联系友友校园 · 狮山百事通团队", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = ink)
        Spacer(Modifier.height(4.dp))
        Text("不想填表？直接找我，点任意一行可复制。", fontSize = 12.sp, lineHeight = 17.sp, color = muted)
        Spacer(Modifier.height(8.dp))
        FeedbackContacts.forEachIndexed { index, contact ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(if (dark) Color(0xFF383838) else Color(0xFFF0F0F0)),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .defaultMinSize(minHeight = 48.dp)
                    .fbPressable(onClick = { onCopy(contact) })
                    .padding(horizontal = 4.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = contact.label,
                    fontSize = 13.sp,
                    color = muted,
                    modifier = Modifier.width(44.dp),
                )
                Text(
                    text = contact.value,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (copiedContact == contact.value) "已复制" else "复制",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (copiedContact == contact.value) FbPrimary else muted.copy(alpha = 0.65f),
                )
            }
        }
    }
}

@Composable
private fun FbHistoryCard(
    history: List<FeedbackEntry>,
    cardBg: Color,
    ink: Color,
    muted: Color,
    dark: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FB_RADIUS_DP.dp))
            .background(cardBg)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("我的反馈", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = ink, modifier = Modifier.weight(1f))
            Text("${history.size} 条", fontSize = 12.sp, color = muted)
        }
        Spacer(Modifier.height(4.dp))
        history.take(5).forEachIndexed { index, entry ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                        .height(1.dp)
                        .background(if (dark) Color(0xFF383838) else Color(0xFFF0F0F0)),
                )
            } else {
                Spacer(Modifier.height(8.dp))
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.category, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FbPrimary)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = timeFormatter.format(Instant.ofEpochMilli(entry.createdAt).atZone(ZoneId.systemDefault())),
                        fontSize = 12.sp,
                        color = muted,
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = entry.content,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(FbPrimary))
                    Spacer(Modifier.width(5.dp))
                    Text("已送达友友校园 · 狮山百事通团队", fontSize = 12.sp, color = muted)
                }
            }
        }
        if (history.size > 5) {
            Spacer(Modifier.height(10.dp))
            Text("仅显示最近 5 条", fontSize = 11.sp, color = muted.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun FbPrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "fbPrimaryScale",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) FbPrimary else FbPrimary.copy(alpha = 0.38f))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                Text(text = text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            Text(text = text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun Modifier.fbPressable(onClick: () -> Unit, enabled: Boolean = true): Modifier {
    val dark = LocalIsDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 600f),
        label = "fbPressOverlay",
    )
    val tint = if (dark) Color.White else Color.Black
    return this
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        )
        .drawWithContent {
            drawContent()
            if (alpha > 0f) drawRect(tint.copy(alpha = 0.07f * alpha))
        }
}