/*
 * 小U 主动消息气泡：浮在悬浮球上方的蓝色对话气泡，会先报未读通知，没正事时按时间段说闲话；
 * 点闲话气泡会先下沉再带回弹地换上下一句。节奏、气泡出现/消失与换句动效参考岱宗盒子
 * （XJTUToolbox，GPL-3.0）的 ProactiveBubble.kt / ChatterPool.kt（dev 1b40ab8），
 * 文案与触发条件已按华农校园场景重写，没有照搬交大地名。来源与许可见 third_party/dzhz 与 NOTICE。
 */
package com.openschedule.app

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.random.Random

/** 一条可行动的通知（目前来自通知公告里未读的最新一条）。 */
internal data class ProactiveNotice(
    val id: String,
    val title: String,
    val url: String,
)

internal data class ProactiveMessage(
    val id: String,
    val text: String,
    val kind: Kind,
    val fullReveal: Boolean = false,
    val chatterLineId: String? = null,
    val noticeId: String? = null,
) {
    enum class Kind { NOTICE, CHATTER }

    val key: String get() = "$id|$text"

    companion object {
        const val MAX_CHARS = 26
    }
}

/**
 * 主动气泡的节奏规则。全部是纯函数，方便对着边界值做单测。
 * 数值沿用岱宗盒子：15 分钟全局冷却、10 分钟起翻倍的闲话冷却（封顶 60 分钟）、
 * 每个时段第一句只隔 3 分钟，通知与闲话都不连续刷屏。
 */
internal object ProactiveRules {
    const val CHATTER_ID = "chatter"
    const val FIRST_DELAY_MS = 3_000L
    const val EVAL_INTERVAL_MS = 60_000L
    const val AUTO_DISMISS_MS = 8_000L
    const val SLOT_GAP_MS = 3 * 60_000L
    const val GLOBAL_COOLDOWN_MS = 15 * 60_000L
    const val CHATTER_COOLDOWN_MS = 10 * 60_000L
    const val CHATTER_MAX_COOLDOWN_MS = 60 * 60_000L
    const val ALERT_COOLDOWN_MS = 60 * 60_000L

    fun chatterSlot(hour: Int): Int = when (hour.coerceIn(0, 23)) {
        in 0..5 -> 0
        in 6..10 -> 1
        in 11..13 -> 2
        in 14..17 -> 3
        else -> 4
    }

    fun chatterCooldownMs(dismissed: Int): Long {
        val factor = 1L shl dismissed.coerceIn(0, 3)
        return (CHATTER_COOLDOWN_MS * factor).coerceAtMost(CHATTER_MAX_COOLDOWN_MS)
    }

    fun canShowAlert(now: Long, lastAlertAt: Long, lastAnyAt: Long): Boolean {
        val alert = safeStamp(lastAlertAt, now)
        val any = safeStamp(lastAnyAt, now)
        return now - alert >= ALERT_COOLDOWN_MS && now - any >= SLOT_GAP_MS
    }

    fun canShowChatter(
        now: Long,
        lastAnyAt: Long,
        lastChatterAt: Long,
        newSlot: Boolean,
        dismissed: Int,
    ): Boolean {
        val any = safeStamp(lastAnyAt, now)
        val chatter = safeStamp(lastChatterAt, now)
        if (now - any < SLOT_GAP_MS) return false
        if (newSlot) return true
        return now - any >= GLOBAL_COOLDOWN_MS && now - chatter >= chatterCooldownMs(dismissed)
    }

    /** 手机时钟被拨到未来时记下的时间戳当作没冒过，否则冷却永远走不完。 */
    private fun safeStamp(value: Long, now: Long): Long =
        if (value > now + 60_000L) 0L else value.coerceAtLeast(0L)

    fun slotKey(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(nowMs).atZone(zone)
        return "${t.toLocalDate()}#${chatterSlot(t.hour)}"
    }

    /** 把公告原标题压成适合两行气泡的简写，去掉公文式「关于…的通知」外壳。 */
    fun shortNoticeText(title: String): String {
        val clean = title.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return ""
        val stripped = clean.removePrefix("关于").removeSuffix("的通知").trim().ifEmpty { clean }
        val prefix = "通知："
        val room = ProactiveMessage.MAX_CHARS - prefix.length
        return prefix + stripped.take(room)
    }
}

internal data class ChatterLine(
    val id: String,
    val text: String,
    val hours: Set<Int>? = null,
    val months: Set<Int>? = null,
    val weekdays: Set<DayOfWeek>? = null,
    val weight: Double = 1.0,
)

/**
 * 小U 的本地闲话池，不调模型也不联网。全部短句卡在 [MAX_CHARS] 以内，气泡不出现省略号。
 * 句子分成时段、季节、人格和校园功能四类，选句时会避开最近说过的 12 条。
 */
internal object ChatterPool {
    const val MAX_CHARS = 18

    private fun ints(vararg ranges: IntRange): Set<Int> = buildSet {
        ranges.forEach { addAll(it) }
    }

    val lines: List<ChatterLine> = listOf(
        // 深夜
        ChatterLine("late_awake", "这个点还没睡啊", hours = ints(0..4)),
        ChatterLine("late_light", "宿舍灯还亮着", hours = ints(0..4)),
        ChatterLine("late_roll", "这个点还在卷啊", hours = ints(0..4)),
        ChatterLine("late_dawn", "别刷到天亮了", hours = ints(1..5)),
        ChatterLine("late_hate", "明天的你会恨现在", hours = ints(0..4)),
        ChatterLine("late_sleep", "天快亮了，睡吧", hours = ints(2..5)),
        // 早
        ChatterLine("am_ba", "早八人已上线", hours = ints(6..9)),
        ChatterLine("am_soy", "早饭别省了", hours = ints(6..9)),
        ChatterLine("am_bao", "豆浆油条走起", hours = ints(6..9)),
        ChatterLine("am_late", "今天也别迟到", hours = ints(6..9)),
        ChatterLine("am_cool", "华农的早晨有点凉", hours = ints(6..10)),
        ChatterLine("am_quilt", "别在被窝里看课表", hours = ints(6..9)),
        // 午饭
        ChatterLine("noon_q", "食堂排队到哪了", hours = ints(11..13)),
        ChatterLine("noon_milk", "午饭别只喝奶茶", hours = ints(11..13)),
        ChatterLine("noon_eat", "干饭人集合", hours = ints(11..13)),
        ChatterLine("noon_full", "吃饱再卷", hours = ints(11..13)),
        ChatterLine("noon_rest", "中午眯一会儿", hours = ints(12..14)),
        // 下午
        ChatterLine("pm_sleepy", "下午最容易犯困", hours = ints(14..17)),
        ChatterLine("pm_walk", "站起来走两步", hours = ints(14..18)),
        ChatterLine("pm_water", "来杯水续命", hours = ints(13..18)),
        ChatterLine("pm_room", "空教室才是归宿", hours = ints(13..17)),
        ChatterLine("pm_lab", "实验课别摸鱼", hours = ints(13..18)),
        // 晚饭
        ChatterLine("eve_dinner", "晚饭吃点什么", hours = ints(17..19)),
        ChatterLine("eve_rest", "忙完这节就收工", hours = ints(17..20)),
        ChatterLine("eve_shower", "记得早点洗澡", hours = ints(18..22)),
        ChatterLine("eve_walk", "去南湖边走走", hours = ints(17..20)),
        ChatterLine("eve_canteen", "饭点别犹豫", hours = ints(17..19)),
        // 晚上
        ChatterLine("night_report", "报告写完了吗", hours = ints(19..23)),
        ChatterLine("night_bed", "别熬到后半夜", hours = ints(21..23)),
        ChatterLine("night_ba", "明天早八在等你", hours = ints(21..23)),
        ChatterLine("night_alarm", "睡前把闹钟定好", hours = ints(22..23)),
        ChatterLine("night_lib", "图书馆该散了", hours = ints(22..23)),
        // 四季与校园节点（华农本土）
        ChatterLine("wx_wet", "武汉太湿了", months = ints(3..6)),
        ChatterLine("hzau_wet", "华农太湿了", months = ints(3..6)),
        ChatterLine("wx_wind", "武汉的妖风又来了", months = ints(11..12, 1..3)),
        ChatterLine("wx_cold", "湿冷才是魔法攻击", months = ints(11..12, 1..2)),
        ChatterLine("snow_q", "下雪了吗？", months = ints(12..12, 1..1)),
        ChatterLine("spr_flower", "南湖边的花开了", months = ints(3..4)),
        ChatterLine("sum_hot", "这太阳也太毒了", months = ints(6..8)),
        ChatterLine("aut_leaf", "梧桐叶又黄了", months = ints(10..11)),
        ChatterLine("aut_pick", "去捡两片落叶", months = ints(10..11)),
        ChatterLine("term_new", "新学期，你好", months = ints(3..3, 9..9)),
        ChatterLine("exam_stable", "期末周，稳住", months = ints(6..7, 12..12, 1..1)),
        ChatterLine("grad_season", "又到毕业季了", months = ints(6..6)),
        ChatterLine("pick_fight", "选课像打仗", months = ints(2..3, 8..9)),
        // 小U 的性格：有点贫，有点黏人
        ChatterLine("me_legs", "我没有腿，但想去散步", weight = 1.6),
        ChatterLine("me_think", "在想事情，先别吵我", weight = 1.3),
        ChatterLine("me_again", "这儿又是你啊", weight = 1.3),
        ChatterLine("me_rain", "下雨我就不出门了", weight = 1.1),
        ChatterLine("me_walk", "去南湖边转转吧", weight = 1.2),
        ChatterLine("me_square", "狮子山广场站一会儿", weight = 1.1),
        ChatterLine("me_small", "先做最小的那件事", weight = 1.4),
        ChatterLine("me_memory", "我记性可好了", weight = 1.3),
        ChatterLine("me_schedule", "课表的事随时问我", weight = 1.4),
        ChatterLine("me_duty", "今天我值班", weight = 1.2),
        ChatterLine("me_hard", "问我点难的试试", weight = 1.3),
        ChatterLine("me_shy", "别盯着我看，怪害羞的", weight = 1.3),
        ChatterLine("me_drink", "再忙也要先喝水", weight = 1.2),
        ChatterLine("me_home", "回到狮子山就是家", weight = 1.2),
        ChatterLine("me_ddl", "DDL 是第一生产力对吧？", weight = 1.4),
        ChatterLine("me_praise", "今天也想被你夸", weight = 1.2),
        ChatterLine("me_trivia", "考考你华农冷知识", weight = 1.5),
        ChatterLine("me_feature", "华农特色，懂的都懂", weight = 1.2),
        ChatterLine("me_mail", "记得取快递！！", weight = 1.2),
        ChatterLine("me_poke", "别老戳我头", weight = 1.1),
        ChatterLine("me_quiet", "你今天话有点少", weight = 1.1),
        ChatterLine("me_cup", "水杯是不是空了", weight = 1.1),
        ChatterLine("me_here", "有事叫我，没事也行", weight = 1.2),
        ChatterLine("me_power", "我的电量永远满格", weight = 1.0),
        ChatterLine("me_wake", "被我戳醒了", weight = 1.0),
        ChatterLine("me_holiday", "我想放假", weight = 1.0),
        ChatterLine("me_nosleep", "我不用睡觉，但你要", hours = ints(22..23, 0..3), weight = 1.1),
        ChatterLine("me_dinner", "我闻不到饭香，你替我吃", hours = ints(17..19), weight = 1.0),
        ChatterLine("me_blink", "我在练习眨眼", weight = 1.0),
        ChatterLine("me_daze", "被你发现我在发呆", weight = 1.0),
        ChatterLine("me_think2", "我正在假装思考", weight = 1.0),
        ChatterLine("me_tired", "累就是累，别嘴硬", weight = 1.2),
        // 逗一下：有点欠，但不刻薄
        ChatterLine("tease_fish", "摸鱼被我抓到了", hours = ints(9..17), weight = 1.1),
        ChatterLine("tease_delay", "你是不是在拖延", weight = 1.0),
        ChatterLine("tease_hw", "作业写完了吗，我不信", hours = ints(19..23), weight = 1.0),
        ChatterLine("tease_again", "今天第几次戳我了", weight = 1.0),
        ChatterLine("tease_study", "看我干嘛，去学习", hours = ints(8..22), weight = 1.0),
        ChatterLine("tease_bed", "躺床上说要学习的是你吧", hours = ints(21..23), weight = 1.0),
        // 闲聊搭话
        ChatterLine("chat_hi", "欸，你来了", weight = 1.1),
        ChatterLine("chat_here", "我一直在这儿", weight = 1.0),
        ChatterLine("chat_quiet", "没事，打个招呼", weight = 1.0),
        ChatterLine("chat_window", "往窗外看两秒", hours = ints(8..17), weight = 1.0),
        ChatterLine("chat_sun", "今天太阳挺好的", hours = ints(8..16), weight = 1.0),
        ChatterLine("chat_night", "这会儿宿舍最静", hours = ints(0..3), weight = 1.0),
        ChatterLine("chat_early", "起这么早啊", hours = ints(5..7), weight = 1.0),
        ChatterLine("life_call", "多久没给家里打电话了", weight = 1.1),
        ChatterLine("life_friend", "找个人说说话", weight = 1.0),
        // 小U 的能力，限时段说，避免一开口就像广告
        ChatterLine("app_open", "全校开课都能搜", weight = 1.0),
        ChatterLine("app_room", "空教室这儿能查", hours = ints(8..20), weight = 1.0),
        ChatterLine("app_notice", "通知公告能看原文", weight = 1.0),
        ChatterLine("app_guide", "办事指南能少跑腿", weight = 0.9),
        ChatterLine("app_material", "资料库里有好东西", hours = ints(8..22), weight = 0.9),
        ChatterLine("app_games", "小游戏别玩太久", hours = ints(12..23), weight = 0.9),
        ChatterLine("app_next", "下节课在哪问我", hours = ints(7..22), weight = 1.0),
        ChatterLine("app_exam", "考试安排来问我", months = ints(5..7, 11..12), weight = 1.0),
        ChatterLine("app_widget", "课表能放到桌面", weight = 0.9),
        ChatterLine("app_club", "社团广场能刷半天", hours = ints(9..22), weight = 0.9),
        ChatterLine("app_ask", "有事直接问小U", weight = 1.0),
        ChatterLine("app_tap", "点我不是摆设哦", weight = 0.8),
        ChatterLine("app_order", "场馆订单能取消", weight = 0.8),
    )

    init {
        val dupId = lines.groupingBy { it.id }.eachCount().filter { it.value > 1 }
        require(dupId.isEmpty()) { "闲话 id 重复: $dupId" }
        val dupText = lines.groupingBy { it.text }.eachCount().filter { it.value > 1 }
        require(dupText.isEmpty()) { "闲话文案重复: $dupText" }
        val long = lines.filter { it.text.length > MAX_CHARS }
        require(long.isEmpty()) { "闲话超 $MAX_CHARS 字: ${long.map { it.id to it.text.length }}" }
        val badHour = lines.filter { it.hours != null && (it.hours.isEmpty() || it.hours.any { h -> h !in 0..23 }) }
        require(badHour.isEmpty()) { "小时集合非法: ${badHour.map { it.id }}" }
        val badMonth = lines.filter { it.months != null && (it.months.isEmpty() || it.months.any { m -> m !in 1..12 }) }
        require(badMonth.isEmpty()) { "月份集合非法: ${badMonth.map { it.id }}" }
    }

    /**
     * 挑一句此刻能说的。先排除最近 12 条和当前正显示的那条，剩余按权重抽签；
     * 都刚说过时退回全部合时宜的句子，保证点气泡总有下一句。
     */
    fun pick(
        now: LocalDateTime,
        recentIds: List<String>,
        currentLineId: String? = null,
        random: Random = Random.Default,
    ): ChatterLine? {
        val hour = now.hour
        val month = now.monthValue
        val weekday = now.dayOfWeek
        val eligible = lines.filter { line ->
            (line.hours == null || hour in line.hours) &&
                (line.months == null || month in line.months) &&
                (line.weekdays == null || weekday in line.weekdays) &&
                line.id != currentLineId
        }
        if (eligible.isEmpty()) return null
        val fresh = eligible.filter { it.id !in recentIds }.ifEmpty { eligible }
        val total = fresh.sumOf { it.weight }
        var ticket = random.nextDouble() * total
        for (line in fresh) {
            ticket -= line.weight
            if (ticket <= 0.0) return line
        }
        return fresh.last()
    }
}

/**
 * 气泡的进程内状态与落盘冷却。
 * 不持有 UI 引用，AssistantOverlay 销毁重建后靠 SharedPreferences 续上节奏，不会一重进就重新刷一句。
 */
internal class ProactiveBubbleState(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("xiaou_proactive", Context.MODE_PRIVATE)

    var message by mutableStateOf<ProactiveMessage?>(null)
        private set

    private var suppressed = false

    fun setSuppressed(value: Boolean) {
        suppressed = value
        if (value) message = null
    }

    fun evaluate(notice: ProactiveNotice?, now: Long = System.currentTimeMillis()) {
        if (suppressed || message != null) return
        val noticeMessage = notice?.let { n ->
            if (prefs.getBoolean("bubbled_${n.id}", false)) return@let null
            val text = ProactiveRules.shortNoticeText(n.title)
            if (text.isBlank()) return@let null
            ProactiveMessage(
                id = "notice_${n.id}",
                text = text,
                kind = ProactiveMessage.Kind.NOTICE,
                fullReveal = false,
                noticeId = n.id,
            )
        }
        if (noticeMessage != null) {
            // 有正事在等时不闲聊；没到间隔就留到下一轮评估，不能把通知默默吞掉。
            if (!ProactiveRules.canShowAlert(now, prefs.getLong(KEY_ALERT_AT, 0L), prefs.getLong(KEY_ANY_AT, 0L))) return
            message = noticeMessage
            prefs.edit()
                .putBoolean("bubbled_${noticeMessage.noticeId}", true)
                .putLong(KEY_ALERT_AT, now)
                .putLong(KEY_ANY_AT, now)
                .apply()
            return
        }

        val newSlot = prefs.getString(KEY_SLOT, "") != ProactiveRules.slotKey(now)
        val dismissed = prefs.getInt("dismiss_${ProactiveRules.CHATTER_ID}", 0)
        if (!ProactiveRules.canShowChatter(
                now = now,
                lastAnyAt = prefs.getLong(KEY_ANY_AT, 0L),
                lastChatterAt = prefs.getLong(KEY_CHATTER_AT, 0L),
                newSlot = newSlot,
                dismissed = dismissed,
            )
        ) return

        val line = ChatterPool.pick(
            now = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()),
            recentIds = recentIds(),
            currentLineId = message?.chatterLineId,
        ) ?: return
        message = ProactiveMessage(
            id = "chatter_${line.id}",
            text = line.text,
            kind = ProactiveMessage.Kind.CHATTER,
            fullReveal = true,
            chatterLineId = line.id,
        )
        rememberLine(line.id)
        prefs.edit()
            .putLong(KEY_CHATTER_AT, now)
            .putLong(KEY_ANY_AT, now)
            .putString(KEY_SLOT, ProactiveRules.slotKey(now))
            .apply()
    }

    /**
     * 用户点悬浮球时立刻回一句：绕过冷却和“最近冒泡”限制，只避开最近说过的 12 句。
     * 和岱宗盒子 ProactiveRules.pickOnTap 一样，主动戳它不是自动冒泡，不写 KEY_ANY_AT，免得把正事气泡顶掉。
     */
    fun poke(now: Long = System.currentTimeMillis()): ProactiveMessage? {
        val line = ChatterPool.pick(
            now = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()),
            recentIds = recentIds(),
            currentLineId = message?.chatterLineId,
        ) ?: return null
        val msg = ProactiveMessage(
            id = "chatter_${line.id}",
            text = line.text,
            kind = ProactiveMessage.Kind.CHATTER,
            fullReveal = true,
            chatterLineId = line.id,
        )
        message = msg
        rememberLine(line.id)
        prefs.edit()
            .putLong(KEY_CHATTER_AT, now)
            .putString(KEY_SLOT, ProactiveRules.slotKey(now))
            .putInt("dismiss_${ProactiveRules.CHATTER_ID}", 0)
            .apply()
        return msg
    }

    /** 点一下正在显示的闲话气泡：换下一句并重置自动收起计时。返回是否真的换了一句。 */
    fun nextChatter(now: Long = System.currentTimeMillis()): Boolean {
        val current = message ?: return false
        if (current.kind != ProactiveMessage.Kind.CHATTER) return false
        val line = ChatterPool.pick(
            now = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()),
            recentIds = recentIds(),
            currentLineId = current.chatterLineId,
        ) ?: return false
        message = ProactiveMessage(
            id = "chatter_${line.id}",
            text = line.text,
            kind = ProactiveMessage.Kind.CHATTER,
            fullReveal = true,
            chatterLineId = line.id,
        )
        rememberLine(line.id)
        // 和岱宗盒子 markTapped 一样：主动逗它不写「上一次冒泡」，免得把正事气泡往后顶；
        // 但把当前时段记成已经聊过，免得气泡刚收起又自动接一句。
        prefs.edit()
            .putLong(KEY_CHATTER_AT, now)
            .putString(KEY_SLOT, ProactiveRules.slotKey(now))
            .putInt("dismiss_${ProactiveRules.CHATTER_ID}", 0)
            .apply()
        return true
    }

    fun consumeCurrent(useful: Boolean) {
        val current = message ?: return
        if (useful) {
            prefs.edit().putInt("dismiss_${current.id}", 0).apply()
        }
        message = null
    }

    fun dismissCurrent() {
        val current = message ?: return
        // 划掉一次，下一次主动闲话冷却翻倍（封顶 60 分钟）；通知本身只冒一次，不会重来。
        val id = if (current.kind == ProactiveMessage.Kind.CHATTER) ProactiveRules.CHATTER_ID else current.id
        val n = prefs.getInt("dismiss_$id", 0) + 1
        prefs.edit().putInt("dismiss_$id", n.coerceAtMost(8)).apply()
        message = null
    }

    fun clearWithoutPenalty() {
        message = null
    }

    private fun recentIds(): List<String> =
        prefs.getString(KEY_RECENT, "").orEmpty().split(',').filter { it.isNotBlank() }

    private fun rememberLine(lineId: String) {
        val next = (listOf(lineId) + recentIds()).distinct().take(12)
        prefs.edit().putString(KEY_RECENT, next.joinToString(",")).apply()
    }

    private companion object {
        const val KEY_ANY_AT = "last_any_at"
        const val KEY_ALERT_AT = "last_alert_at"
        const val KEY_CHATTER_AT = "last_chatter_at"
        const val KEY_SLOT = "chatter_slot"
        const val KEY_RECENT = "chatter_recent"
    }
}

/** 按前台生命周期评估：回前台 3 秒后冒第一句，之后每 60 秒看一次；切到后台不会在没人看的时候记成已说。 */
@Composable
internal fun ProactiveBubbleEffects(state: ProactiveBubbleState, notice: ProactiveNotice?) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentNotice by rememberUpdatedState(notice)
    LaunchedEffect(lifecycleOwner, state) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(ProactiveRules.FIRST_DELAY_MS)
            while (true) {
                state.evaluate(currentNotice)
                delay(ProactiveRules.EVAL_INTERVAL_MS)
            }
        }
    }
    // 未读公告在刷新完成后才到：短暂等一下就评估，不让用户干等一轮 60 秒。
    LaunchedEffect(notice?.id, state) {
        if (notice != null) {
            delay(1_500L)
            state.evaluate(notice)
        }
    }
}

/** 助手面板打开、或键盘/卡片盖住悬浮球时收起气泡；不记作用户划掉。 */
@Composable
internal fun ProactiveBubbleSuppression(
    state: ProactiveBubbleState,
    suppressed: Boolean,
    notice: ProactiveNotice?,
) {
    val latestNotice by rememberUpdatedState(notice)
    var wasSuppressed by remember { mutableStateOf(suppressed) }
    LaunchedEffect(suppressed) {
        val resumed = wasSuppressed && !suppressed
        wasSuppressed = suppressed
        state.setSuppressed(suppressed)
        if (resumed) {
            delay(450L)
            state.evaluate(latestNotice)
        }
    }
}

internal data class ProactiveBubblePlacement(
    val x: Int,
    val y: Int,
)

/**
 * 把气泡贴在悬浮球上方：水平居中对齐球心并夹在屏幕边距内；球太靠上时改到球下方。
 * 纯函数方便单测位置边界。
 */
internal fun placeProactiveBubble(
    bubbleWidth: Int,
    bubbleHeight: Int,
    ballLeft: Int,
    ballTop: Int,
    ballSize: Int,
    containerWidth: Int,
    containerHeight: Int,
    marginPx: Int,
    gapPx: Int,
): ProactiveBubblePlacement {
    val centerX = ballLeft + ballSize / 2
    val maxX = (containerWidth - bubbleWidth - marginPx).coerceAtLeast(marginPx)
    val x = (centerX - bubbleWidth / 2).coerceIn(marginPx, maxX)
    val aboveY = ballTop - bubbleHeight - gapPx
    val belowY = ballTop + ballSize + gapPx
    val maxY = (containerHeight - bubbleHeight - marginPx).coerceAtLeast(marginPx)
    val y = if (aboveY >= marginPx) aboveY else belowY.coerceAtMost(maxY).coerceAtLeast(marginPx)
    return ProactiveBubblePlacement(x, y)
}

/**
 * 悬浮球旁的主动气泡。外层负责让它从球心方向弹出/缩回，内层点一下先下沉淡出、
 * 换句后再带回弹地浮上来；关掉或 8 秒超时由 [ProactiveBubbleState] 清空。
 */
@Composable
internal fun ProactiveBubbleOverlay(
    state: ProactiveBubbleState,
    notice: ProactiveNotice?,
    onOpenNotice: (ProactiveNotice) -> Unit,
    ballLeft: Int,
    ballTop: Int,
    ballSize: Int,
) {
    val message = state.message ?: return
    ProactiveBubbleContent(
        state = state,
        message = message,
        notice = notice,
        onOpenNotice = onOpenNotice,
        ballLeft = ballLeft,
        ballTop = ballTop,
        ballSize = ballSize,
    )
}

@Composable
private fun ProactiveBubbleContent(
    state: ProactiveBubbleState,
    message: ProactiveMessage,
    notice: ProactiveNotice?,
    onOpenNotice: (ProactiveNotice) -> Unit,
    ballLeft: Int,
    ballTop: Int,
    ballSize: Int,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(message.key) {
        visible = true
        delay(ProactiveRules.AUTO_DISMISS_MS)
        visible = false
        delay(200L)
        state.clearWithoutPenalty()
    }

    val dropY = remember { Animatable(0f) }
    val dropScale = remember { Animatable(1f) }
    val dropAlpha = remember { Animatable(1f) }
    val dropDistancePx = with(density) { 18.dp.toPx() }
    var swapping by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 650f),
        label = "proactivePress",
    )

    val marginPx = with(density) { 12.dp.roundToPx() }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val maxBubbleWidthPx = with(density) { 272.dp.roundToPx() }

    val onCardClick: () -> Unit = {
        if (message.kind == ProactiveMessage.Kind.NOTICE) {
            if (message.noticeId != null && notice?.id == message.noticeId) {
                onOpenNotice(notice)
            }
            state.consumeCurrent(useful = true)
        } else if (!swapping) {
            scope.launch {
                swapping = true
                try {
                    // 先沉下去
                    coroutineScope {
                        launch { dropY.animateTo(dropDistancePx, tween(110, easing = FastOutLinearInEasing)) }
                        launch { dropScale.animateTo(0.84f, tween(110, easing = FastOutSlowInEasing)) }
                        launch { dropAlpha.animateTo(0f, tween(90, easing = FastOutLinearInEasing)) }
                    }
                    val changed = state.nextChatter()
                    dropY.snapTo(if (changed) dropDistancePx else dropDistancePx * 0.4f)
                    dropScale.snapTo(if (changed) 0.7f else 0.9f)
                    dropAlpha.snapTo(0f)
                    // 再弹上来
                    coroutineScope {
                        launch {
                            dropY.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.56f, stiffness = 380f),
                            )
                        }
                        launch {
                            dropScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.56f, stiffness = 420f),
                            )
                        }
                        launch { dropAlpha.animateTo(1f, tween(120, easing = FastOutSlowInEasing)) }
                    }
                } finally {
                    swapping = false
                }
            }
        }
    }

    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(90)) + scaleIn(
                    initialScale = 0.35f,
                    transformOrigin = TransformOrigin(0.5f, 1f),
                    animationSpec = tween(320, easing = FastOutSlowInEasing),
                ),
                exit = fadeOut(tween(140)) + scaleOut(
                    targetScale = 0.6f,
                    transformOrigin = TransformOrigin(0.5f, 1f),
                    animationSpec = tween(160),
                ),
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 272.dp)
                        .graphicsLayer {
                            translationY = dropY.value
                            scaleX = dropScale.value * pressScale
                            scaleY = dropScale.value * pressScale
                            alpha = dropAlpha.value
                        }
                        .shadow(
                            elevation = 22.dp,
                            shape = RoundedCornerShape(20.dp),
                            clip = false,
                            ambientColor = Color(0xFF3D7BF7).copy(alpha = 0.55f),
                            spotColor = Color(0xFF3D7BF7).copy(alpha = 0.62f),
                        )
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (message.kind == ProactiveMessage.Kind.NOTICE) {
                                Brush.verticalGradient(listOf(Color(0xFF6AA6FF), Color(0xFF3B82F6), Color(0xFF2563EB)))
                            } else {
                                Brush.verticalGradient(listOf(Color(0xFF5C9BFF), Color(0xFF3B82F6), Color(0xFF2563EB)))
                            },
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(20.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = if (message.kind == ProactiveMessage.Kind.NOTICE) "查看通知" else "换一句",
                            onClick = onCardClick,
                        )
                        .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (message.kind == ProactiveMessage.Kind.NOTICE) {
                            Text(
                                text = "小U速报",
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.7.sp,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                        Text(
                            text = message.text,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = if (message.fullReveal) TextOverflow.Clip else TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "关闭提醒",
                            ) { state.dismissCurrent() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭提醒",
                            modifier = Modifier.size(15.dp),
                            tint = Color.White.copy(alpha = 0.80f),
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val maxWidth = minOf(maxBubbleWidthPx, (constraints.maxWidth - marginPx * 2).coerceAtLeast(0))
        val placeable = measurables.firstOrNull()?.measure(
            Constraints(
                minWidth = 0,
                maxWidth = maxWidth,
                minHeight = 0,
                maxHeight = constraints.maxHeight,
            ),
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (placeable != null && placeable.width > 0 && placeable.height > 0) {
                val pos = placeProactiveBubble(
                    bubbleWidth = placeable.width,
                    bubbleHeight = placeable.height,
                    ballLeft = ballLeft,
                    ballTop = ballTop,
                    ballSize = ballSize,
                    containerWidth = constraints.maxWidth,
                    containerHeight = constraints.maxHeight,
                    marginPx = marginPx,
                    gapPx = gapPx,
                )
                placeable.place(pos.x, pos.y)
            }
        }
    }
}
