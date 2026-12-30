package com.openschedule.plugin.hzau.freeroom

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 华农「空教室与自习导航」原生液态玻璃插件。
 * 整个页面只构建一次，切楼栋/楼层/日期/节次只更新对应控件，避免整页重建导致滚动位置跳动。
 */
class FreeRoomPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentIndigo = Color.parseColor("#4F46E5")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentRed = Color.parseColor("#DC2626")

    private val buildings = listOf("一教", "二教", "三教A", "三教B", "三教C", "四教A", "四教B", "四教C")
    private val floors = listOf(1, 2, 3, 4, 5)
    private val periods = listOf("1~2节", "3~4节", "5~6节", "7~8节", "9~11节")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("freeroom", "空教室", "grid") { ctx -> buildScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("freeroom_quick", "空教室", "grid", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun buildScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        var buildIdx = buildings.indexOf(host?.getString(KEY_BUILDING, "三教A")).coerceAtLeast(0)
        var floorIdx = floors.indexOf(host?.getString(KEY_FLOOR, "1")?.toIntOrNull() ?: 1).coerceAtLeast(0)
        var dayOffset = 0
        var periodFilter = 0
        var matrix: JSONArray? = host?.getString(KEY_CACHE_MATRIX, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
            ?.takeIf { host?.getString(KEY_CACHE_SITE, null) == "${buildings[buildIdx]}${floors[floorIdx]}" }
        var matrixKey = ""
        var statusMsg = ""
        var loading = false
        var requestSeq = 0

        fun currentSite(): String = "${buildings[buildIdx]}${floors[floorIdx]}"
        fun currentDate(): String = LocalDate.now().plusDays(dayOffset.toLong()).format(DateTimeFormatter.ISO_LOCAL_DATE)
        fun currentKey(): String = currentSite() + "|" + currentDate()
        if (matrix != null) matrixKey = currentKey()

        val indigoFg = LiquidGlass.readableAccent(context, accentIndigo)
        val greenFg = LiquidGlass.readableAccent(context, accentGreen)
        val amberFg = LiquidGlass.readableAccent(context, accentAmber)
        val redFg = LiquidGlass.readableAccent(context, accentRed)
        val dark = LiquidGlass.isDark(context)

        val ctrl = LiquidGlass.card(context, tintColor = accentIndigo)
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titleView = LiquidGlass.text(context, "", 15.5f, indigoFg, bold = true)
        head.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val dateBadge = LiquidGlass.badge(context, "", accentIndigo)
        head.addView(dateBadge)
        ctrl.addView(head)
        ctrl.addView(LiquidGlass.spacer(context, 8))

        val buildingRow = SelectableChipRow(context, buildings, accentIndigo)
        ctrl.addView(buildingRow.view)
        val floorRow = SelectableChipRow(context, floors.map { "${it}楼" }, accentIndigo)
        ctrl.addView(floorRow.view)
        val dayRow = SelectableChipRow(context, listOf("今天", "明天", "后天"), accentGreen)
        ctrl.addView(dayRow.view)
        val periodRow = SelectableChipRow(context, listOf("全部") + periods, accentGreen)
        ctrl.addView(periodRow.view)

        val statusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val statusSpinner = android.widget.ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(indigoFg)
            visibility = View.INVISIBLE
        }
        statusRow.addView(
            statusSpinner,
            LinearLayout.LayoutParams(LiquidGlass.dp(context, 14), LiquidGlass.dp(context, 14)),
        )
        val statusView = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context)).apply {
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(LiquidGlass.dp(context, 6), 0, 0, 0)
        }
        // 固定高度：查询时只显示转圈，卡片高度不变，下面内容不抖。
        statusRow.addView(
            statusView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )
        ctrl.addView(
            statusRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, LiquidGlass.dp(context, 20)),
        )
        ctrl.addView(LiquidGlass.spacer(context, 6))
        holder.addView(ctrl)

        val tableCard = LiquidGlass.card(context)
        val tableBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        tableCard.addView(tableBody)
        holder.addView(tableCard)

        fun setSelected() {
            buildingRow.setSelected(buildIdx)
            floorRow.setSelected(floorIdx)
            dayRow.setSelected(dayOffset)
            periodRow.setSelected(periodFilter)
        }

        fun updateHeader() {
            val site = currentSite()
            titleView.text = "$site 空教室"
            dateBadge.text = currentDate().substring(5)
        }

        fun updateStatus() {
            statusSpinner.visibility = if (loading) View.VISIBLE else View.INVISIBLE
            statusView.text = if (loading) "" else statusMsg
        }

        fun makeTextCell(text: String, fg: Int, bg: Int, stroke: Int, bold: Boolean): TextView =
            LiquidGlass.text(context, text, 12.5f, fg, bold = bold).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = LiquidGlass.dpF(context, 8f)
                    setColor(bg)
                    if (stroke != Color.TRANSPARENT) {
                        setStroke(LiquidGlass.dp(context, 1).coerceAtLeast(1), stroke)
                    }
                }
                setPadding(0, LiquidGlass.dp(context, 6), 0, LiquidGlass.dp(context, 6))
            }

        fun showTablePlaceholder(message: String) {
            tableBody.removeAllViews()
            val placeholder = LiquidGlass.text(context, message, 13.5f, LiquidGlass.textSecondary(context)).apply {
                gravity = Gravity.CENTER
                minHeight = LiquidGlass.dp(context, 240)
            }
            tableBody.addView(placeholder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun updateTable() {
            val m = matrix
            if (m == null || m.length() == 0) {
                val message = when {
                    loading -> ""
                    matrixKey == currentKey() && m != null && m.length() == 0 -> "今日 ${currentSite()} 暂无排课矩阵数据"
                    statusMsg.startsWith("查询失败") -> statusMsg
                    else -> ""
                }
                showTablePlaceholder(message)
                return
            }
            tableBody.removeAllViews()
            val headerRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            headerRow.addView(
                LiquidGlass.text(context, "教室", 12.5f, LiquidGlass.textSecondary(context), bold = true),
                LinearLayout.LayoutParams(LiquidGlass.dp(context, 54), ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            periods.forEach { p ->
                headerRow.addView(
                    LiquidGlass.text(context, p.removeSuffix("节"), 12f, LiquidGlass.textSecondary(context), bold = true).apply {
                        gravity = Gravity.CENTER
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            tableBody.addView(headerRow)
            tableBody.addView(LiquidGlass.divider(context))

            val floorNum = floors[floorIdx]
            var shownRows = 0
            for (i in 0 until m.length()) {
                val rowArr = m.optJSONArray(i) ?: continue
                if (periodFilter > 0 && rowArr.optInt(periodFilter - 1, 1) != 0) continue
                val roomNo = floorNum * 100 + i + 1
                val rView = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, LiquidGlass.dp(context, 5), 0, LiquidGlass.dp(context, 5))
                }
                rView.addView(
                    LiquidGlass.text(context, "$roomNo", 14f, bold = true),
                    LinearLayout.LayoutParams(LiquidGlass.dp(context, 54), ViewGroup.LayoutParams.WRAP_CONTENT),
                )
                for (col in 0 until 5) {
                    val state = rowArr.optInt(col, 1)
                    val isFree = state == 0
                    val cell = when (state) {
                        0 -> makeTextCell(
                            "空",
                            greenFg,
                            if (dark) Color.parseColor("#3816A34A") else Color.parseColor("#2816A34A"),
                            greenFg,
                            true,
                        )
                        2 -> makeTextCell(
                            "借",
                            amberFg,
                            if (dark) Color.parseColor("#33D97706") else Color.parseColor("#22D97706"),
                            Color.TRANSPARENT,
                            false,
                        )
                        3 -> makeTextCell(
                            "考",
                            redFg,
                            if (dark) Color.parseColor("#33DC2626") else Color.parseColor("#22DC2626"),
                            Color.TRANSPARENT,
                            false,
                        )
                        else -> makeTextCell(
                            "课",
                            LiquidGlass.textMuted(context),
                            if (dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#1A0F172A"),
                            Color.TRANSPARENT,
                            false,
                        )
                    }
                    rView.addView(
                        cell,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = LiquidGlass.dp(context, 4)
                        },
                    )
                }
                tableBody.addView(rView)
                shownRows++
            }
            if (shownRows == 0) {
                tableBody.addView(
                    LiquidGlass.text(context, "该时段暂无空闲教室", 13.5f, LiquidGlass.textSecondary(context)).apply {
                        setPadding(0, LiquidGlass.dp(context, 12), 0, LiquidGlass.dp(context, 12))
                    },
                )
            }
        }

        fun fetch(forCurrent: Boolean = false) {
            val site = currentSite()
            val date = currentDate()
            val key = currentKey()
            if (forCurrent) {
                // 仅刷新同一地点/日期时保留旧矩阵；切换筛选后旧矩阵属于别的教室，不再展示。
                if (matrixKey.isNotEmpty() && matrixKey != key) {
                    matrix = null
                    matrixKey = ""
                }
            }
            if (matrixKey != key) {
                matrixKey = ""
                matrix = null
            }
            val seq = ++requestSeq
            loading = true
            statusMsg = ""
            updateHeader()
            updateStatus()
            if (matrix == null) showTablePlaceholder("")
            LiquidGlass.runAsync(
                work = { HzauLionClient.getFreeRooms(site, date) },
                onSuccess = { arr ->
                    if (seq != requestSeq || host == null) return@runAsync
                    loading = false
                    matrix = arr
                    matrixKey = key
                    host?.putString(KEY_BUILDING, buildings[buildIdx])
                    host?.putString(KEY_FLOOR, floors[floorIdx].toString())
                    host?.putString(KEY_CACHE_SITE, site)
                    LiquidGlass.safePut(host, KEY_CACHE_MATRIX, arr.toString())
                    statusMsg = if (arr.length() == 0) "今日 $site 暂无排课矩阵数据" else ""
                    updateStatus()
                    updateTable()
                },
                onError = { err ->
                    if (seq != requestSeq || host == null) return@runAsync
                    loading = false
                    matrix = null
                    matrixKey = ""
                    statusMsg = "查询失败：${err.message}"
                    updateHeader()
                    updateStatus()
                    showTablePlaceholder(statusMsg)
                },
            )
        }

        fun selectFilter() {
            setSelected()
            updateHeader()
        }

        buildingRow.onSelect = { idx ->
            if (buildIdx != idx) {
                buildIdx = idx
                selectFilter()
                fetch()
            }
        }
        floorRow.onSelect = { idx ->
            if (floorIdx != idx) {
                floorIdx = idx
                selectFilter()
                fetch()
            }
        }
        dayRow.onSelect = { idx ->
            if (dayOffset != idx) {
                dayOffset = idx
                selectFilter()
                fetch()
            }
        }
        periodRow.onSelect = { idx ->
            if (periodFilter != idx) {
                periodFilter = idx
                setSelected()
                updateTable()
            }
        }

        setSelected()
        updateHeader()
        updateStatus()
        updateTable()
        root.addView(holder)
        fetch(forCurrent = true)
        return root
    }

    /** 可更新选中态的单行胶囊筛选条：只重建自身的这一小行，不触碰页面其它视图。 */
    private class SelectableChipRow(
        private val context: Context,
        private val items: List<String>,
        private val accentColor: Int,
    ) {
        var onSelect: (Int) -> Unit = {}
        private var selected = 0
        private val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, LiquidGlass.dp(context, 2), 0, LiquidGlass.dp(context, 6))
        }
        val view: HorizontalScrollView = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }

        fun setSelected(index: Int) {
            selected = index
            rebuild()
        }

        private fun rebuild() {
            row.removeAllViews()
            items.forEachIndexed { idx, label ->
                val isSelected = idx == selected
                val chip = TextView(context).apply {
                    text = label
                    textSize = 12.5f
                    typeface = Typeface.create(Typeface.DEFAULT, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (isSelected) Color.WHITE else LiquidGlass.textPrimary(context))
                    val baseBg = LiquidGlass.pillBackground(context, isSelected, accentColor, radiusDp = 10f)
                    background = LiquidGlass.rippleWrap(context, baseBg, if (isSelected) Color.parseColor("#44FFFFFF") else null)
                    setPadding(LiquidGlass.dp(context, 13), LiquidGlass.dp(context, 7), LiquidGlass.dp(context, 13), LiquidGlass.dp(context, 7))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onSelect(idx) }
                }
                row.addView(
                    chip,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = LiquidGlass.dp(context, 8)
                    },
                )
            }
        }
    }

    private fun buildWidget(context: Context): View {
        val site = host?.getString(KEY_CACHE_SITE, "三教A1").orEmpty()
        val m = host?.getString(KEY_CACHE_MATRIX, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var freeSlots = 0
        if (m != null) {
            for (i in 0 until m.length()) {
                val r = m.optJSONArray(i) ?: continue
                for (c in 0 until r.length()) if (r.optInt(c, 1) == 0) freeSlots++
            }
        }
        val has = m != null && m.length() > 0
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "空教室",
            value = if (has) "${m!!.length()} 间" else "查空教室",
            subtitle = if (has) "$site · $freeSlots 节空闲" else site,
            accentColor = accentIndigo,
            valueColor = LiquidGlass.readableAccent(context, accentIndigo),
        )
    }

    companion object {
        private const val KEY_BUILDING = "fav_building"
        private const val KEY_FLOOR = "fav_floor"
        private const val KEY_CACHE_SITE = "cache_site"
        private const val KEY_CACHE_MATRIX = "cache_matrix"
    }
}