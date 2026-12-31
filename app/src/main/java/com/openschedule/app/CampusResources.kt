package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import java.time.LocalDate

internal data class Guide(
    val title: String, val audience: String, val materials: String, val steps: String, val caution: String,
    val url: String = PORTAL_URL, val checked: String? = null,
) {
    fun reply(style: String?, date: LocalDate): String {
        val answer = when (style) {
            "简洁" -> "$title｜$steps\n备好：$materials\n注意：$caution"
            "学长" -> "办$title，可以先这样走：\n$steps\n记得带上：$materials\n提醒你一句：$caution"
            "直白" -> "$title，先看限制：$caution\n材料：$materials\n按这几步办：$steps"
            else -> return "$body\n查询日期：$date"
        }
        return "$answer\n$source\n查询日期：$date"
    }
    val source get() = "来源：华农办事入口 $url · ${checked?.let { "核对于 $it" } ?: "具体以学校当期通知为准"}"
    val body get() = "$title · $audience\n材料：$materials\n步骤：$steps\n注意：$caution\n$source"
}

internal val guides = listOf(
    Guide("校园网", "连 Wi-Fi / 宿舍宽带", "学号、上网密码",
        "Wi-Fi 选 HZAU_wireless\n认证页填学号 + 上网密码\n充值改密：zizhu.hzau.edu.cn",
        "宿舍 30 元/月；报修 87280875",
        "https://center.hzau.edu.cn/info/1018/1280.htm"),
    Guide("校外访问", "仅少数内网系统需要", "aTrust、学号密码",
        "先直接用学号密码打开入口\n打不开时再装 aTrust，服务器填 vpn.hzau.edu.cn\n连接后回小U重试",
        "校园卡、研讨间预约等少数入口需要；门户、教务、选课不用",
        "https://center.hzau.edu.cn/info/1072/1666.htm"),
    Guide("宿舍报修", "宿舍设施损坏", "楼栋、寝室号、故障位置、现场照片和联系电话",
        "登录校园维修报修，选择报修区域和故障类别。写明故障现象及可上门时段，提交后保存工单号，在「请假报修」查看进度。",
        "漏电或大量漏水时先远离现场并联系宿管，别等待线上工单。", "https://bx.hzau.edu.cn/wxweb/"),
    Guide("请假", "因病或因事需要请假", "起止时间、原因、去向、联系方式和学院要求的证明",
        "进入新学工系统，搜索「请假」，选择相应类型，填写时间和去向并上传材料。提交后查看审批进度，返校后按要求销假。",
        "提交后仍需确认获批。涉及考试时另向学院确认缓考手续。", "https://bkxgxt.hzau.edu.cn/"),
    Guide("在读证明", "需要证明在校身份", "学号、用途、语言版本及收件方要求",
        "登录校园门户，检索「在读证明」或「自助打印」。核对学籍信息，按页面提供的方式下载或打印。查不到入口时联系学院教学办。",
        "先向接收方确认是否接受电子章、是否要求英文版。"),
    Guide("体测", "预约或查询体测", "学号、测试批次、免测或缓测证明（如需）", "在「健康运动」查看体测信息，按体育课通知选择场次，到场前再核对场地。", "缓测和免测以本学期体育部门通知为准。"),
    Guide("评教", "课程评价开放期间", "学期和课程清单", "进入教务系统，选择当前学期的教学评价，逐门填写并亲自提交。回到列表查看完成状态。", "请以教务系统截止日期为准，小U不会代填。", STUDY_URL),
    Guide("转专业", "计划变更专业", "成绩单、意向专业及接收学院要求", "检索当年转专业通知，核对接收条件，按通知申请并跟踪考核与公示。", "名额和时间逐年变动。", "https://www.hzau.edu.cn/"),
    Guide("奖学金", "申请校院奖项", "成绩、获奖材料和评审表", "向辅导员确认评审范围，在通知指定系统申报并核对公示。", "综合测评口径按学院通知执行。"),
    Guide("助学贷款", "办理生源地或校园地贷款", "身份证明、学籍信息和受理回执", "向学院资助老师确认贷款类型和受理部门，按通知提交并核验回执。", "不要向非官方渠道提供证件或验证码。"),
    Guide("勤工俭学", "申请校内岗位", "个人简历、空闲时段", "查询资助中心或学院招聘信息，联系用人单位，按要求登记工时。", "先核实岗位来源，警惕押金。"),
    Guide("社团注册", "新建社团或学年注册", "章程、负责人及指导教师信息", "联系校团委确认当期要求，整理申请材料并跟进审核。", "新建和年度注册流程不同。"),
    Guide("经费报销", "办理项目报销", "发票、支付凭证、预算及审批记录", "向项目负责人核对经费科目及抬头，在财务系统提交，按要求递交原件。", "购买前确认是否需要事前审批。"),
    Guide("实习盖章", "实习材料需要用印", "实习协议、单位信息、学院模板", "先向学院教学办确认章种和用印流程，核对协议后提交审批。", "确认是否需单位先盖章。"),
    Guide("毕业流程", "毕业离校", "毕业资格核查结果、离校清单", "查看学院离校通知，完成学分核对、图书归还和宿舍交接，按通知领证。", "按离校系统逐项核对状态。"),
    Guide("档案去向", "毕业生档案转递", "接收单位全称、地址和联系方式", "向接收单位核实接收资格，按学院通知填报去向，寄出后追踪签收。", "档案接收地址可能不同于工作地址。"),
    Guide("户口迁移", "户口在学校集体户的学生", "身份证明、落户地要求及毕业信息", "先问落户地户籍部门，再向学校户籍管理部门核对迁出材料，按要求办理。", "未迁入学校集体户的同学先确认本人户籍所在地。"),
)

@Composable
internal fun GuideList(back: () -> Unit, open: (String) -> Unit, ask: (String) -> Unit, initial: Int = -1) {
    var index by rememberSaveable(initial) { mutableIntStateOf(initial) }
    val close = { if (index >= 0 && initial == -1) index = -1 else back() }
    BackHandler(onBack = close)
    var feedback by remember { mutableStateOf(false) }
    val guide = guides.getOrNull(index)
    if (feedback && guide != null) com.openschedule.feature.settings.FeedbackDialog("小U指南纠错 · ${guide.title}") { feedback = false }
    val listScroll = rememberScrollState()
    val scroll = if (guide == null) listScroll else rememberScrollState()
    val dark = com.openschedule.core.ui.LocalIsDarkTheme.current
    val pageBg = if (dark) Color.Black else Color(0xFFF7F7F7)
    val cardBg = if (dark) Color(0xFF1B1F26) else Color.White
    val divider = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().background(pageBg).verticalScroll(scroll).padding(18.dp).padding(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CampusTitle(guide?.title ?: "办事指南", close)
        if (guide == null) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    guides.forEachIndexed { i, g ->
                        Row(
                            Modifier.fillMaxWidth().clickable { index = i }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(g.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(2.dp))
                                Text(g.audience, fontSize = 13.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(
                                Icons.Rounded.ChevronRight,
                                null,
                                Modifier.size(18.dp),
                                tint = muted.copy(alpha = 0.55f),
                            )
                        }
                        if (i != guides.lastIndex) {
                            HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = divider)
                        }
                    }
                }
            }
        } else {
            val steps = remember(guide.steps) {
                guide.steps.lines().map { it.trim() }.filter { it.isNotBlank() }
                    .map { it.replaceFirst(Regex("^\\d+[.、．]\\s*"), "") }
            }
            Text(guide.audience, fontSize = 14.sp, color = muted, modifier = Modifier.padding(horizontal = 4.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("准备", fontSize = 12.sp, color = muted)
                    Text(guide.materials, fontSize = 15.sp, lineHeight = 21.sp)
                }
            }
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    steps.forEachIndexed { i, step ->
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier.size(22.dp).background(
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
                                    CircleShape,
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${i + 1}", color = muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(step, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Rounded.Info,
                        null,
                        Modifier.padding(top = 2.dp).size(15.dp),
                        tint = muted,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(guide.caution, fontSize = 13.sp, lineHeight = 19.sp, color = muted, modifier = Modifier.weight(1f))
                }
            }
            Button(
                { open(guide.url) },
                Modifier.fillMaxWidth().height(52.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface,
                ),
            ) { Text("打开入口", fontSize = 16.sp, fontWeight = FontWeight.Medium) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton({ ask("怎么办理${guide.title}？") }) {
                    Text("问小U", color = muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                TextButton({ feedback = true }) {
                    Text("反馈错误", color = muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
internal fun MaterialRow(file: MaterialLink) {
    val context = LocalContext.current
    ListItem(headlineContent = { Text(file.name) },
        supportingContent = { Text(listOf(file.subject, file.date).filter { it.isNotEmpty() }.joinToString(" · ")) },
        trailingContent = { TextButton({
            val clip = ClipData.newPlainText(file.name, file.clipboard)
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            Toast.makeText(context, if (file.code.isBlank()) "链接已复制" else "链接和提取码已复制", Toast.LENGTH_SHORT).show()
        }) { Text("复制链接") } })
}

@Composable
internal fun Materials(back: () -> Unit) {
    var catalog by remember { mutableStateOf(emptyList<MaterialLink>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var grid by rememberSaveable { mutableStateOf(true) }
    var selected by rememberSaveable { mutableStateOf("") }
    var feedbackCategory by rememberSaveable { mutableStateOf("") }
    val close = { if (selected.isEmpty()) back() else selected = "" }
    BackHandler(onBack = close)
    if (feedbackCategory.isNotBlank()) {
        val upload = feedbackCategory == "资料投稿"
        com.openschedule.feature.settings.FeedbackDialog(
            subject = if (upload) "资料库投稿" else "资料库勘误",
            initialCategory = feedbackCategory,
        ) { feedbackCategory = "" }
    }
    val results = remember(catalog, query) { catalog.filter { it.matches(query.trim()) } }
    val groups = results.groupBy { it.subject }.entries.toList()
    val ordered = when (sort) {
        1 -> groups.sortedBy { it.key }
        2 -> groups.sortedByDescending { it.value.maxOf(MaterialLink::date) }
        3 -> groups.sortedByDescending { it.value.sumOf(MaterialLink::bytes) }
        else -> groups
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CampusTitle(selected.ifEmpty { "资料库" }, close) { IconButton({ grid = !grid }) { Icon(if (grid) Icons.Rounded.List else Icons.Rounded.GridView, "切换视图") } }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("搜课件、历年卷、笔记") })
        if (selected.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "已接入优资料网盘 · ${if (catalog.isNotEmpty()) "${catalog.size} 条" else "读取中…"}",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    )
                    Text(
                        "来源：友友校园整理的 U 资料网盘索引（2026-12-28）；点开科目后可复制链接和提取码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ feedbackCategory = "资料投稿" }, Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("投稿资料")
                        }
                        OutlinedButton({ feedbackCategory = "内容纠错" }, Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("资料勘误")
                        }
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = tone(3).copy(alpha = 0.10f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("资料勘误提醒", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Spacer(Modifier.width(6.dp))
                        Text("版本会更迭，别背旧口径", fontSize = 12.sp, color = tone(3))
                    }
                    Text(
                        "例：鲤鱼鳞式旧资料用罗马数字，并把硬棘写成「硬刺」；现行考试口径改用阿拉伯数字，并规范写作「棘」。做题前请以任课老师最新口径和最新版教材为准。",
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp,
                    )
                    TextButton({ feedbackCategory = "内容纠错" }, contentPadding = PaddingValues(0.dp)) {
                        Text("发现旧资料写错了？点这里报勘误")
                    }
                }
            }
        }
        MaterialImport(selected.isEmpty(), catalog.isNotEmpty()) { catalog = it }
        if (selected.isEmpty()) {
            if (catalog.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(horizontal = 18.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("正在读取内置优资料网盘索引", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            "若长时间为空，可点上方「导入清单」选择 JSON 文件；也可直接点「投稿资料」把新资料发给我们。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("默认", "名称", "时间", "大小").forEachIndexed { i, label -> FilterChip(sort == i, { sort = i }, { Text(label) }) }
                }
                Text("${groups.size} 个科目 · ${results.size} 条资料")
            }
            ordered.chunked(if (grid) 2 else 1).forEachIndexed { i, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { j, group ->
                        Surface({ selected = group.key }, Modifier.weight(1f), shape = RoundedCornerShape(16.dp), color = tone(i * 2 + j).copy(0.12f)) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(group.key.take(1), Modifier.background(tone(i * 2 + j), RoundedCornerShape(9.dp)).padding(9.dp), color = MaterialTheme.colorScheme.surface)
                                Text(group.key, Modifier.padding(start = 9.dp))
                            }
                        }
                    }
                    if (grid && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            val files = results.filter { it.subject == selected }
            if (files.isEmpty()) Text("没有匹配的资料")
            Text("${files.size} 条资料 · 点右侧「复制链接」后到浏览器或网盘 App 打开", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            files.forEach { MaterialRow(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ feedbackCategory = "内容纠错" }, Modifier.weight(1f)) { Text("这个科目有错？报勘误") }
                OutlinedButton({ feedbackCategory = "资料投稿" }, Modifier.weight(1f)) { Text("补充该科资料") }
            }
        }
    }
}
