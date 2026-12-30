package com.openschedule.plugin.hzau.mobility

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.HzauPublicClient
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 华农「校巴与充电桩」原生液态玻璃插件。
 * 修复原版本因缓存包含完整 ports 明细超出 16 KB 上限导致的闪退，
 * 并直观展示各区域充电桩空余数量与智慧校巴线路。
 */
class MobilityPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentTeal = Color.parseColor("#0D9488")
    private val accentBlue = Color.parseColor("#0071E3")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentRed = Color.parseColor("#FF3B30")

    private val chargerAreas = listOf("全部", "博园", "荟园", "南苑", "宝积苑", "步行街", "其他", "已关注")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("chargers", "充电桩", "bolt") { ctx -> buildChargerScreen(ctx) },
        NativeScreen("bus", "实时校巴", "explore") { ctx -> buildBusScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("charger_quick", "关注充电桩", "bolt", columns = 1, rows = 1) { ctx ->
            buildChargerWidget(ctx)
        },
    )

    private fun readFavorites(): MutableSet<String> {
        val raw = host?.getString(KEY_FAV_STATIONS, "[]").orEmpty()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return linkedSetOf()
        return linkedSetOf<String>().apply {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun saveFavorites(favs: Set<String>) {
        val arr = JSONArray()
        favs.forEach { arr.put(it) }
        host?.putString(KEY_FAV_STATIONS, arr.toString())
    }

    private fun stationKey(d: JSONObject): String =
        d.optString("name").ifBlank { d.optString("group") }.trim()

    private fun updateFavoriteSummary(devices: JSONArray?, favs: Set<String>) {
        if (favs.isEmpty() || devices == null) {
            if (favs.isEmpty()) {
                host?.putString(
                    KEY_FAV_SUMMARY,
                    JSONObject().put("count", 0).put("free_ports", 0).put("total_ports", 0).put("label", "").toString(),
                )
            }
            return
        }
        val matched = (0 until devices.length())
            .mapNotNull { devices.optJSONObject(it) }
            .filter { stationKey(it) in favs }
        if (matched.isEmpty()) return
        val freeSum = matched.sumOf { it.optInt("free", 0) }
        val totalSum = matched.sumOf { it.optInt("count", 0) }
        val label = if (matched.size == 1) {
            stationKey(matched.first()).take(8)
        } else {
            "关注${matched.size}桩"
        }
        val summary = JSONObject()
            .put("count", matched.size)
            .put("free_ports", freeSum)
            .put("total_ports", totalSum)
            .put("label", label)
        host?.putString(KEY_FAV_SUMMARY, summary.toString())
    }

    // ---------------------------------------------------------------- 充电桩（实时地图 + 桩位明细 + 可等筛选 + 导航 + 致谢）

    private data class ChargerPoint(val lng: Double, val lat: Double)

    // 点位坐标来自杨卓恺（墨衫）「充电桩在哪儿（华农版）」公开的 map-places.json，版权归原作者所有
    private val chargerBaseCoords: Map<String, ChargerPoint> = mapOf(
        "动物医院" to ChargerPoint(114.340197, 30.478969),
        "南苑15栋" to ChargerPoint(114.351132, 30.476625),
        "南苑4栋" to ChargerPoint(114.351575, 30.474088),
        "南苑7栋" to ChargerPoint(114.351575, 30.474088),
        "南苑8栋" to ChargerPoint(114.350664, 30.474819),
        "博园10栋" to ChargerPoint(114.360677, 30.477230),
        "博园12栋" to ChargerPoint(114.360850, 30.476185),
        "博园13栋" to ChargerPoint(114.360748, 30.474375),
        "博园14栋" to ChargerPoint(114.360737, 30.474069),
        "博园1栋" to ChargerPoint(114.363267, 30.477068),
        "博园5栋" to ChargerPoint(114.362751, 30.476864),
        "博园7栋" to ChargerPoint(114.361609, 30.476771),
        "博园8栋" to ChargerPoint(114.361469, 30.477223),
        "天惠楼" to ChargerPoint(114.344297, 30.474197),
        "宝积苑1栋" to ChargerPoint(114.355023, 30.473883),
        "宝积苑街电" to ChargerPoint(114.355107, 30.474645),
        "步行街" to ChargerPoint(114.350225, 30.474316),
        "步行街零食很忙侧" to ChargerPoint(114.349922, 30.474734),
        "荟园10栋" to ChargerPoint(114.363963, 30.469772),
        "荟园11栋" to ChargerPoint(114.363705, 30.469019),
        "荟园12栋" to ChargerPoint(114.362632, 30.469200),
        "荟园13栋" to ChargerPoint(114.362968, 30.470336),
        "荟园14栋" to ChargerPoint(114.361688, 30.469513),
        "荟园15栋" to ChargerPoint(114.361718, 30.470204),
        "荟园17栋" to ChargerPoint(114.362659, 30.471156),
        "荟园18栋" to ChargerPoint(114.362741, 30.471629),
        "荟园19栋" to ChargerPoint(114.362941, 30.471911),
        "荟园1栋" to ChargerPoint(114.363565, 30.473354),
        "荟园21栋" to ChargerPoint(114.364004, 30.474653),
        "荟园2栋" to ChargerPoint(114.363507, 30.472939),
        "荟园7栋" to ChargerPoint(114.364672, 30.471378),
        "荟园9栋" to ChargerPoint(114.364640, 30.470651),
    )

    private fun chargerCoord(group: String): ChargerPoint {
        chargerBaseCoords[group]?.let { return it }
        return when {
            group.startsWith("后勤家园") -> ChargerPoint(114.3645, 30.4753)
            group.startsWith("孙家窑") -> ChargerPoint(114.3565, 30.4749)
            group.startsWith("宝积苑") -> ChargerPoint(114.3550, 30.4739)
            group.startsWith("步行街") -> ChargerPoint(114.3502, 30.4743)
            group.startsWith("荟园") -> ChargerPoint(114.3635, 30.4715)
            group.startsWith("博园") -> ChargerPoint(114.3618, 30.4762)
            group.startsWith("南苑") -> ChargerPoint(114.3511, 30.4752)
            group.startsWith("动物医院") -> ChargerPoint(114.3402, 30.4790)
            group.startsWith("天惠楼") -> ChargerPoint(114.3443, 30.4742)
            else -> ChargerPoint(114.3620, 30.4759)
        }
    }

    private fun chargerAreaOf(group: String): String = when {
        group.startsWith("博园") -> "博园"
        group.startsWith("荟园") -> "荟园"
        group.startsWith("南苑") -> "南苑"
        group.startsWith("宝积苑") -> "宝积苑"
        group.startsWith("步行街") -> "步行街"
        else -> "其他"
    }

    private fun chargerPorts(d: JSONObject): List<JSONObject> {
        val arr = d.optJSONArray("ports") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun chargerFree(d: JSONObject): Int {
        val ports = chargerPorts(d)
        return if (ports.isNotEmpty()) ports.count { it.optString("status") == "free" } else d.optInt("free", 0)
    }

    private fun chargerTotal(d: JSONObject): Int {
        val ports = chargerPorts(d)
        return if (ports.isNotEmpty()) ports.size else d.optInt("count", 0)
    }

    /** 预计会在 waitMin 分钟内结束/释放的 busy 孔位数（按每个孔位的 deadline 计算）。 */
    private fun chargerSoon(d: JSONObject, nowSec: Double, waitMin: Int): Int {
        if (waitMin <= 0) return 0
        val limit = nowSec + waitMin * 60.0
        return chargerPorts(d).count { p ->
            p.optString("status") != "free" &&
                p.optDouble("deadline", 0.0).let { it > 0.0 && it <= limit }
        }
    }

    private fun formatChargerEta(deadline: Double, nowSec: Double): String {
        if (deadline <= 0.0) return "结束时间未知"
        val diff = deadline - nowSec
        return when {
            diff <= 0 -> "已到点，待释放"
            diff < 60 -> "不到 1 分钟"
            diff < 3600 -> "约 ${kotlin.math.round(diff / 60.0).toInt()} 分钟"
            else -> "约 ${String.format(java.util.Locale.CHINA, "%.1f", diff / 3600.0)} 小时"
        }
    }

    private fun openExternalUrl(context: Context, url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(context, "没有可打开链接的浏览器", Toast.LENGTH_SHORT).show() }
    }

    private fun openAmapNavi(context: Context, group: String, name: String) {
        val point = chargerCoord(group)
        val amapUri = Uri.parse(
            "androidamap://navi?sourceApplication=xiaou&lat=${point.lat}&lon=${point.lng}&dev=1&style=2&poiname=${Uri.encode(name)}",
        )
        val webUri = Uri.parse(
            "https://uri.amap.com/navigation?to=${point.lng},${point.lat},${Uri.encode(name)}&mode=walk&coordinate=gaode&callnative=1",
        )
        val opened = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, amapUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!opened) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { Toast.makeText(context, "未安装高德地图或浏览器", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun showChargerPortsDialog(context: Context, device: JSONObject, nowSec: Double, waitMinutes: Int) {
        val ports = chargerPorts(device).sortedBy { it.optInt("number", 0) }
        val name = device.optString("name").ifBlank { device.optString("group") }
        val group = device.optString("group", name)
        val free = chargerFree(device)
        val total = chargerTotal(device)
        val soon = chargerSoon(device, nowSec, waitMinutes)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(LiquidGlass.dp(context, 18), LiquidGlass.dp(context, 12), LiquidGlass.dp(context, 18), LiquidGlass.dp(context, 4))
        }
        box.addView(LiquidGlass.text(context, name, 17f, bold = true))
        box.addView(
            LiquidGlass.text(
                context,
                "$group · 空余 $free / $total" + if (waitMinutes > 0) " · 可等 +$soon" else "",
                12.5f,
                LiquidGlass.textSecondary(context),
            ).apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
        )
        box.addView(LiquidGlass.spacer(context, 8))
        if (ports.isEmpty()) {
            box.addView(
                LiquidGlass.text(
                    context,
                    "桩位明细正在刷新中；稍等一秒再点「桩位详情」即可看到每个孔位的状态与预计结束时间。",
                    13f,
                    LiquidGlass.textSecondary(context),
                ),
            )
        } else {
            val listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            ports.forEach { p ->
                val status = p.optString("status")
                val number = p.optInt("number", 0)
                val isFree = status == "free"
                val smart = p.optBoolean("smart", false)
                val deadline = p.optDouble("deadline", 0.0)
                val color = if (isFree) accentGreen else accentAmber
                val line = when {
                    isFree -> "孔位 $number · 空闲可用"
                    else -> "孔位 $number · ${if (smart) "智能充电" else "充电中"} · ${formatChargerEta(deadline, nowSec)}"
                }
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, LiquidGlass.dp(context, 6), 0, LiquidGlass.dp(context, 6))
                }
                row.addView(
                    View(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(color)
                        }
                        layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 9), LiquidGlass.dp(context, 9)).apply {
                            marginEnd = LiquidGlass.dp(context, 9)
                        }
                    },
                )
                row.addView(
                    LiquidGlass.text(context, line, 13f, LiquidGlass.textPrimary(context), bold = isFree),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                listBox.addView(row)
            }
            val scroll = ScrollView(context).apply {
                addView(listBox)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    LiquidGlass.dp(context, 310),
                )
            }
            box.addView(scroll)
        }
        AlertDialog.Builder(context)
            .setView(box)
            .setPositiveButton("高德导航") { _, _ -> openAmapNavi(context, group, name) }
            .setNegativeButton("关闭", null)
            .create()
            .show()
    }

    private fun buildChargerScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var payload: JSONObject? = host?.getString(KEY_CACHE_CHARGER, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        var statusMsg = ""
        val defaultArea = "全部"
        var selectedAreaIdx = chargerAreas.indexOf(host?.getString(KEY_AREA, defaultArea)).coerceAtLeast(0)
        var waitMinutes = host?.getString(KEY_WAIT, "0")?.toIntOrNull() ?: 0
        var freeOnly = false
        var queryText = ""
        var selectedKey: String? = null
        var mapScale = 1f
        var mapPanX = 0f
        var mapPanY = 0f

        fun currentDevices(): List<JSONObject> {
            val arr = payload?.optJSONArray("devices") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }

        fun matchesArea(d: JSONObject, area: String, favs: Set<String>): Boolean = when (area) {
            "全部" -> true
            "已关注" -> stationKey(d) in favs
            else -> chargerAreaOf(d.optString("group")) == area
        }

        fun render() {
            holder.removeAllViews()
            val nowSec = System.currentTimeMillis() / 1000.0
            val devices = currentDevices()
            val favs = readFavorites()
            val selectedArea = chargerAreas[selectedAreaIdx]
            val areaDevices = devices.filter { matchesArea(it, selectedArea, favs) }
            val freeSum = areaDevices.sumOf { chargerFree(it) }
            val soonSum = areaDevices.sumOf { chargerSoon(it, nowSec, waitMinutes) }
            val totalSum = areaDevices.sumOf { chargerTotal(it) }
            val tealFg = LiquidGlass.readableAccent(context, accentTeal)
            val greenFg = LiquidGlass.readableAccent(context, accentGreen)
            val amberFg = LiquidGlass.readableAccent(context, accentAmber)

            // 顶部概览 + 区域快选
            val hero = LiquidGlass.card(context, tintColor = accentTeal)
            val heroRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            heroRow.addView(
                LiquidGlass.text(
                    context,
                    "充电桩 · $selectedArea",
                    16f,
                    tealFg,
                    bold = true,
                ),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            heroRow.addView(LiquidGlass.badge(context, "${areaDevices.size} 站 · $totalSum 孔", accentTeal))
            hero.addView(heroRow)
            hero.addView(LiquidGlass.spacer(context, 8))
            hero.addView(
                LiquidGlass.metricGrid(
                    context,
                    listOf(
                        Triple("当前空余", "$freeSum", accentGreen),
                        Triple(if (waitMinutes > 0) "${waitMinutes} 分钟内释放" else "可等筛选", if (waitMinutes > 0) "$soonSum" else "未开启", accentAmber),
                        Triple("站点数 / 总孔位", "${areaDevices.size} / $totalSum", accentBlue),
                    ),
                ),
            )
            hero.addView(LiquidGlass.spacer(context, 8))
            hero.addView(
                LiquidGlass.chipRow(context, chargerAreas, selectedAreaIdx, accentTeal) { idx ->
                    selectedAreaIdx = idx
                    host?.putString(KEY_AREA, chargerAreas[idx])
                    render()
                },
            )
            holder.addView(hero)

            // 实时地图卡
            val mapCard = LiquidGlass.card(context, tintColor = accentBlue)
            val mapHead = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            mapHead.addView(
                LiquidGlass.text(context, "实时地图 · 点圆点看站点", 14.5f, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            mapHead.addView(LiquidGlass.badge(context, "点位来自原站", accentBlue))
            mapCard.addView(mapHead)
            val mapView = ChargerMapView(
                context = context,
                devices = areaDevices.ifEmpty { devices },
                selectedKey = selectedKey,
                waitMinutes = waitMinutes,
                nowSec = nowSec,
                initialScale = mapScale,
                initialPanX = mapPanX,
                initialPanY = mapPanY,
                onTransform = { s, x, y ->
                    mapScale = s
                    mapPanX = x
                    mapPanY = y
                },
                onSelect = { key ->
                    selectedKey = key
                    render()
                },
            )
            mapCard.addView(
                mapView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, LiquidGlass.dp(context, 230)).apply {
                    topMargin = LiquidGlass.dp(context, 8)
                },
            )
            val mapCtl = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, LiquidGlass.dp(context, 8), 0, 0)
            }
            mapCtl.addView(
                LiquidGlass.pillButton(context, "全览", accentBlue, primary = false) { mapView.resetTransform() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            mapCtl.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
            mapCtl.addView(
                LiquidGlass.pillButton(context, "放大", accentBlue, primary = false) { mapView.zoomBy(1.3f) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            mapCtl.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
            mapCtl.addView(
                LiquidGlass.pillButton(context, "缩小", accentBlue, primary = false) { mapView.zoomBy(0.77f) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            mapCard.addView(mapCtl)
            val picked = devices.firstOrNull { stationKey(it) == selectedKey }
            if (picked != null) {
                val pickedBox = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, LiquidGlass.dp(context, 8), 0, 0)
                }
                pickedBox.addView(
                    LiquidGlass.text(
                        context,
                        "${picked.optString("name")} · 空余 ${chargerFree(picked)}/${chargerTotal(picked)}" +
                            if (waitMinutes > 0) " · 可等 +${chargerSoon(picked, nowSec, waitMinutes)}" else "",
                        13f,
                        LiquidGlass.textPrimary(context),
                        bold = true,
                    ),
                )
                val pickedBtns = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, LiquidGlass.dp(context, 6), 0, 0)
                }
                pickedBtns.addView(
                    LiquidGlass.pillButton(context, "桩位详情", accentBlue, primary = false) {
                        showChargerPortsDialog(context, picked, nowSec, waitMinutes)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                pickedBtns.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
                pickedBtns.addView(
                    LiquidGlass.pillButton(context, "导航过去", accentTeal, primary = false) {
                        openAmapNavi(context, picked.optString("group"), picked.optString("name"))
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                pickedBox.addView(pickedBtns)
                mapCard.addView(pickedBox)
            } else {
                mapCard.addView(
                    LiquidGlass.text(
                        context,
                        "绿色有空位 · 橙色可等释放 · 红色暂无空位；缩放/拖动地图，点圆点选站后可直接看每个孔位或导航。",
                        11.5f,
                        LiquidGlass.textSecondary(context),
                    ).apply { setPadding(0, LiquidGlass.dp(context, 8), 0, 0) },
                )
            }
            holder.addView(mapCard)

            // 筛选卡（关键字 + 可等时长 + 只看有空位）
            val filterCard = LiquidGlass.card(context)
            val waitLabels = listOf("不等", "可等 10 分钟", "可等 30 分钟", "可等 60 分钟")
            val waitValues = listOf(0, 10, 30, 60)
            filterCard.addView(LiquidGlass.text(context, "筛选", 14f, bold = true))
            filterCard.addView(
                LiquidGlass.text(context, "赶时间就选「不等」；愿意等就选可等时长，自动算上即将到点的孔位。", 12f, LiquidGlass.textSecondary(context))
                    .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
            )
            filterCard.addView(LiquidGlass.spacer(context, 7))
            val listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val listHeader = LiquidGlass.text(context, "", 12f, LiquidGlass.textSecondary(context))

            fun refreshList() {
                listBox.removeAllViews()
                val allFavs = readFavorites()
                val area = chargerAreas[selectedAreaIdx]
                val q = queryText.trim()
                val filtered = devices.filter { d ->
                    matchesArea(d, area, allFavs) &&
                        (q.isEmpty() || d.optString("name").contains(q, true) || d.optString("group").contains(q, true)) &&
                        (!freeOnly || chargerFree(d) > 0) &&
                        (waitMinutes == 0 || chargerFree(d) + chargerSoon(d, nowSec, waitMinutes) > 0)
                }.sortedWith(
                    compareByDescending<JSONObject> { chargerFree(it) + chargerSoon(it, nowSec, waitMinutes) }
                        .thenByDescending { stationKey(it) in allFavs }
                        .thenByDescending { chargerFree(it) },
                )
                listHeader.text = "显示 ${filtered.size} / ${areaDevices.size} 站 · 按可充空位排序" +
                    if (waitMinutes > 0) "（已含 ${waitMinutes} 分钟内释放）" else ""
                if (filtered.isEmpty()) {
                    val emptyCard = LiquidGlass.card(context, padV = 12)
                    emptyCard.addView(
                        LiquidGlass.text(
                            context,
                            if (area == "已关注") "还没关注站点：在下面列表点「关注」，以后在这里一眼看空位。"
                            else "没有符合条件的站点，试试切到「全部」或放宽可等时长。",
                            13f,
                            LiquidGlass.textSecondary(context),
                        ),
                    )
                    listBox.addView(emptyCard)
                    return
                }
                filtered.forEach { d ->
                    val key = stationKey(d)
                    val free = chargerFree(d)
                    val total = chargerTotal(d)
                    val soon = chargerSoon(d, nowSec, waitMinutes)
                    val fav = key in allFavs
                    val statusColor = when {
                        free > 0 -> accentGreen
                        soon > 0 -> accentAmber
                        else -> accentRed
                    }
                    val fg = LiquidGlass.readableAccent(context, statusColor)
                    val card = LiquidGlass.card(context, tintColor = if (key == selectedKey) accentBlue else null, padV = 12)
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    info.addView(LiquidGlass.text(context, key, 14.5f, bold = true))
                    info.addView(
                        LiquidGlass.text(
                            context,
                            d.optString("group") + if (d.optBoolean("online", true)) "" else " · 离线",
                            12f,
                            LiquidGlass.textSecondary(context),
                        ),
                    )
                    row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    val statCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
                    statCol.addView(
                        LiquidGlass.text(
                            context,
                            if (free > 0) "空余 $free / $total" else if (soon > 0) "可等 +$soon" else "暂无空位",
                            13.5f,
                            fg,
                            bold = true,
                        ),
                    )
                    if (waitMinutes > 0 && free > 0) {
                        statCol.addView(
                            LiquidGlass.text(context, "可等再 +$soon", 11.5f, amberFg, bold = true),
                        )
                    } else if (waitMinutes > 0 && soon > 0) {
                        statCol.addView(
                            LiquidGlass.text(context, "$waitMinutes 分钟内释放", 11.5f, amberFg),
                        )
                    }
                    row.addView(statCol)
                    card.addView(row)

                    val actions = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, LiquidGlass.dp(context, 8), 0, 0)
                    }
                    actions.addView(LiquidGlass.pillButton(context, "桩位详情", accentBlue, primary = false) {
                        showChargerPortsDialog(context, d, nowSec, waitMinutes)
                    })
                    actions.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                    })
                    actions.addView(LiquidGlass.badge(context, if (fav) "★ 已关注" else "☆ 关注", accentAmber).apply {
                        setOnClickListener {
                            val cur = readFavorites()
                            if (fav) cur.remove(key) else cur.add(key)
                            saveFavorites(cur)
                            updateFavoriteSummary(payload?.optJSONArray("devices"), cur)
                            render()
                        }
                    })
                    actions.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
                    actions.addView(LiquidGlass.badge(context, "导航", accentTeal).apply {
                        setOnClickListener { openAmapNavi(context, d.optString("group"), key) }
                    })
                    card.addView(actions)
                    card.setOnClickListener {
                        selectedKey = key
                        showChargerPortsDialog(context, d, nowSec, waitMinutes)
                    }
                    listBox.addView(card)
                }
            }

            filterCard.addView(
                LiquidGlass.chipRow(
                    context,
                    waitLabels,
                    waitValues.indexOf(waitMinutes).coerceAtLeast(0),
                    accentAmber,
                ) { idx ->
                    waitMinutes = waitValues.getOrElse(idx) { 0 }
                    host?.putString(KEY_WAIT, waitMinutes.toString())
                    render()
                },
            )
            filterCard.addView(
                LiquidGlass.chipRow(
                    context,
                    listOf(if (freeOnly) "✓ 只看当前有空位" else "只看当前有空位"),
                    if (freeOnly) 0 else -1,
                    accentGreen,
                ) {
                    freeOnly = !freeOnly
                    render()
                }.apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
            )
            val searchInput = LiquidGlass.input(context, "搜楼栋 / 站点，如 荟园21栋、步行街").apply {
                setText(queryText)
            }
            searchInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    queryText = s?.toString().orEmpty()
                    refreshList()
                }
            })
            filterCard.addView(
                searchInput,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = LiquidGlass.dp(context, 8)
                },
            )
            filterCard.addView(
                listHeader.apply { setPadding(0, LiquidGlass.dp(context, 8), 0, 0) },
            )
            refreshList()
            filterCard.addView(listBox)
            holder.addView(filterCard)

            if (statusMsg.isNotBlank()) {
                val st = LiquidGlass.card(context, padV = 10)
                st.addView(LiquidGlass.text(context, statusMsg, 13f, LiquidGlass.textSecondary(context)))
                holder.addView(st)
            }

            // 开源声明与致谢
            val thanks = LiquidGlass.card(context, tintColor = accentTeal)
            thanks.addView(LiquidGlass.text(context, "数据来源与开源致谢", 14.5f, tealFg, bold = true))
            thanks.addView(
                LiquidGlass.text(
                    context,
                    "充电桩实时数据接口、点位坐标与「实时地图 / 可等筛选 / 桩位明细 / 导航 / 关注」等产品设计来自杨卓恺（墨衫）的校园公益项目「充电桩在哪儿（华农版）」。",
                    12.5f,
                    LiquidGlass.textSecondary(context),
                ).apply { setPadding(0, LiquidGlass.dp(context, 5), 0, 0) },
            )
            thanks.addView(
                LiquidGlass.text(
                    context,
                    "原项目版权归原作者所有；小U仅作校内学习生活服务原生适配与署名展示，并已在仓库 NOTICE 与 README 中致谢。",
                    12f,
                    LiquidGlass.textSecondary(context),
                ).apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
            )
            thanks.addView(LiquidGlass.spacer(context, 8))
            thanks.addView(
                LiquidGlass.pillButton(context, "打开原站「充电桩在哪儿」", accentTeal, primary = false) {
                    openExternalUrl(context, "https://bus.hzau.edu.cn/cdz/")
                },
            )
            holder.addView(thanks)
        }

        fun load() {
            statusMsg = "正在刷新实时空位与桩位明细…"
            render()
            LiquidGlass.runAsync(
                work = {
                    val raw = HzauPublicClient.getChargerStatus("")
                    val slim = HzauParsers.compactChargerPayload(raw)
                    raw to slim
                },
                onSuccess = { (raw, slim) ->
                    payload = raw
                    LiquidGlass.safePut(host, KEY_CACHE_CHARGER, slim.toString())
                    updateFavoriteSummary(slim.optJSONArray("devices"), readFavorites())
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "刷新失败：${err.message}（显示上次缓存）"
                    render()
                },
            )
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    private data class ChargerMapPin(
        val key: String,
        val group: String,
        val area: String,
        val point: ChargerPoint,
        val free: Int,
        val soon: Int,
    )

    private inner class ChargerMapView(
        context: Context,
        private val devices: List<JSONObject>,
        private val selectedKey: String?,
        waitMinutes: Int,
        nowSec: Double,
        initialScale: Float,
        initialPanX: Float,
        initialPanY: Float,
        private val onTransform: (Float, Float, Float) -> Unit,
        private val onSelect: (String) -> Unit,
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private val pins: List<ChargerMapPin> = devices.map { d ->
            val group = d.optString("group")
            ChargerMapPin(
                key = stationKey(d),
                group = group,
                area = chargerAreaOf(group),
                point = chargerCoord(group),
                free = chargerFree(d),
                soon = chargerSoon(d, nowSec, waitMinutes),
            )
        }
        private val centerLat = pins.map { it.point.lat }.average().let { if (it.isNaN()) 30.4742 else it }
        private val cosLat = kotlin.math.cos(Math.toRadians(centerLat))
        private val minX = pins.minOfOrNull { it.point.lng * cosLat } ?: (114.3510 * cosLat)
        private val maxX = pins.maxOfOrNull { it.point.lng * cosLat } ?: (114.3645 * cosLat)
        private val minY = pins.minOfOrNull { it.point.lat } ?: 30.4690
        private val maxY = pins.maxOfOrNull { it.point.lat } ?: 30.4790
        private val cX = (minX + maxX) / 2.0
        private val cY = (minY + maxY) / 2.0

        private var viewW = 1f
        private var viewH = 1f
        private var baseScale = 1f
        private var userScale = initialScale.coerceIn(0.8f, 4f)
        private var panX = initialPanX
        private var panY = initialPanY

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }
        private val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    userScale = (userScale * detector.scaleFactor).coerceIn(0.8f, 4f)
                    clampPan()
                    invalidate()
                    onTransform(userScale, panX, panY)
                    return true
                }
            },
        )
        private var downX = 0f
        private var downY = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var moved = false
        private var dragging = false

        private fun dark(): Boolean = LiquidGlass.isDark(context)

        private fun clampPan() {
            val limX = viewW * 1.2f
            val limY = viewH * 1.2f
            panX = panX.coerceIn(-limX, limX)
            panY = panY.coerceIn(-limY, limY)
        }

        fun resetTransform() {
            userScale = 1f
            panX = 0f
            panY = 0f
            invalidate()
            onTransform(userScale, panX, panY)
        }

        fun zoomBy(factor: Float) {
            userScale = (userScale * factor).coerceIn(0.8f, 4f)
            clampPan()
            invalidate()
            onTransform(userScale, panX, panY)
        }

        private fun screenX(point: ChargerPoint): Float {
            val x = point.lng * cosLat
            return viewW / 2f + ((x - cX) * baseScale * userScale).toFloat() + panX
        }

        private fun screenY(point: ChargerPoint): Float {
            return viewH / 2f - ((point.lat - cY) * baseScale * userScale).toFloat() + panY
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) {
                viewW = w.toFloat()
                viewH = h.toFloat()
                val padX = 22f * density
                val padY = 28f * density
                val spanX = (maxX - minX).coerceAtLeast(1e-6)
                val spanY = (maxY - minY).coerceAtLeast(1e-6)
                baseScale = minOf((viewW - padX * 2f) / spanX, (viewH - padY * 2f) / spanY).toFloat()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dark = dark()
            val bg = if (dark) Color.parseColor("#111923") else Color.parseColor("#F1F7F4")
            val radius = 16f * density
            fillPaint.style = Paint.Style.FILL
            fillPaint.color = bg
            canvas.drawRoundRect(RectF(0f, 0f, w, h), radius, radius, fillPaint)

            // 轻网格底图，给出校园地图的空间参照
            strokePaint.color = if (dark) Color.parseColor("#1FFFFFFF") else Color.parseColor("#120F3D2E")
            strokePaint.strokeWidth = 1f * density
            val cols = 8
            val rows = 5
            for (i in 1 until cols) {
                val x = w * i / cols
                canvas.drawLine(x, 0f, x, h, strokePaint)
            }
            for (i in 1 until rows) {
                val y = h * i / rows
                canvas.drawLine(0f, y, w, y, strokePaint)
            }

            // 区域文字
            labelPaint.textSize = 10f * density
            labelPaint.color = if (dark) Color.parseColor("#8AFFFFFF") else Color.parseColor("#8A365247")
            pins.groupBy { it.area }.forEach { (area, list) ->
                if (area == "其他") return@forEach
                val px = list.map { screenX(it.point) }.average().toFloat()
                val py = list.map { screenY(it.point) }.average().toFloat() - 24f * density
                if (px in 20f * density..(w - 20f * density) && py in 12f * density..(h - 8f * density)) {
                    canvas.drawText(area, px, py, labelPaint)
                }
            }

            // 站点圆点（无空位排后面，选中最后画）
            val ordered = pins.sortedWith(compareBy<ChargerMapPin> { it.key == selectedKey }.thenBy { it.free > 0 }.thenBy { it.soon > 0 })
            ordered.forEach { pin ->
                val x = screenX(pin.point)
                val y = screenY(pin.point)
                if (x < -24f * density || x > w + 24f * density || y < -24f * density || y > h + 24f * density) return@forEach
                val color = when {
                    pin.free > 0 -> accentGreen
                    pin.soon > 0 -> accentAmber
                    else -> accentRed
                }
                val selected = pin.key == selectedKey
                if (selected) {
                    fillPaint.color = Color.argb(50, Color.red(accentBlue), Color.green(accentBlue), Color.blue(accentBlue))
                    canvas.drawCircle(x, y, 17f * density, fillPaint)
                    strokePaint.color = accentBlue
                    strokePaint.strokeWidth = 2f * density
                    canvas.drawCircle(x, y, 13f * density, strokePaint)
                }
                fillPaint.color = Color.argb(60, 0, 0, 0)
                canvas.drawCircle(x, y + 1.5f * density, 8.5f * density, fillPaint)
                fillPaint.color = color
                canvas.drawCircle(x, y, 7.5f * density, fillPaint)
                strokePaint.color = Color.WHITE
                strokePaint.strokeWidth = 1.8f * density
                canvas.drawCircle(x, y, 7.5f * density, strokePaint)
                if (pin.free > 0) {
                    textPaint.textSize = 8.5f * density
                    textPaint.color = Color.WHITE
                    val txt = if (pin.free > 9) "9+" else pin.free.toString()
                    canvas.drawText(txt, x, y + 3f * density, textPaint)
                }
                if (selected) {
                    val label = pin.key + " · 空 ${pin.free}" + if (pin.soon > 0) " · 等+${pin.soon}" else ""
                    textPaint.textSize = 11f * density
                    textPaint.color = if (dark) Color.WHITE else Color.parseColor("#111827")
                    val tw = textPaint.measureText(label)
                    val pillW = tw + 16f * density
                    val pillH = 23f * density
                    var left = x - pillW / 2f
                    left = left.coerceIn(4f * density, (w - pillW - 4f * density).coerceAtLeast(4f * density))
                    var top = y - 34f * density
                    if (top < 4f * density) top = y + 14f * density
                    fillPaint.color = if (dark) Color.parseColor("#EE1B2430") else Color.parseColor("#F7FFFFFF")
                    canvas.drawRoundRect(RectF(left, top, left + pillW, top + pillH), 10f * density, 10f * density, fillPaint)
                    strokePaint.color = accentBlue
                    strokePaint.strokeWidth = 1f * density
                    canvas.drawRoundRect(RectF(left, top, left + pillW, top + pillH), 10f * density, 10f * density, strokePaint)
                    canvas.drawText(label, left + pillW / 2f, top + 15.5f * density, textPaint)
                }
            }

            // 指北针 + 提示
            textPaint.textSize = 10f * density
            textPaint.color = if (dark) Color.parseColor("#99FFFFFF") else Color.parseColor("#990F3D2E")
            canvas.drawText("N ↑", 16f * density, 16f * density, textPaint)
            labelPaint.textAlign = Paint.Align.LEFT
            labelPaint.textSize = 9.5f * density
            labelPaint.color = if (dark) Color.parseColor("#70FFFFFF") else Color.parseColor("#70365247")
            canvas.drawText("示意地图 · 点位为楼栋级坐标", 10f * density, h - 8f * density, labelPaint)
            labelPaint.textAlign = Paint.Align.CENTER
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastX = event.x
                    lastY = event.y
                    moved = false
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    moved = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress && event.pointerCount == 1) {
                        val dx = event.x - lastX
                        val dy = event.y - lastY
                        if (kotlin.math.abs(event.x - downX) > 8f * density || kotlin.math.abs(event.y - downY) > 8f * density) {
                            moved = true
                        }
                        panX += dx
                        panY += dy
                        clampPan()
                        lastX = event.x
                        lastY = event.y
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (!moved) {
                        var best: ChargerMapPin? = null
                        var bestDist = 30f * density
                        pins.forEach { pin ->
                            val dx = screenX(pin.point) - event.x
                            val dy = screenY(pin.point) - event.y
                            val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                            if (dist < bestDist) {
                                bestDist = dist
                                best = pin
                            }
                        }
                        best?.let { onSelect(it.key) }
                    }
                    onTransform(userScale, panX, panY)
                }
                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    onTransform(userScale, panX, panY)
                }
            }
            return true
        }
    }

    private data class BusStation(
        val id: Int,
        val name: String,
        val sort: Int,
        val lat: Double,
        val lng: Double,
    )

    private data class BusRoute(
        val id: Int,
        val name: String,
        val stations: List<BusStation>,
    )

    private data class LiveBus(
        val plate: String,
        val shortNo: String,
        val routeId: Int,
        val lat: Double,
        val lng: Double,
        val speedKmh: Double,
        val headingDeg: Double,
        val timeText: String,
    )

    private fun parseRoutes(arr: JSONArray?): List<BusRoute> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optInt("routeId", i + 1)
                val name = obj.optString("routeName").ifBlank { obj.optString("routeCode", "${id}号线") }
                val rawStations = obj.optJSONArray("routeStationVOS") ?: obj.optJSONArray("stations")
                val stations = buildList {
                    if (rawStations != null) {
                        for (j in 0 until rawStations.length()) {
                            val stObj = rawStations.optJSONObject(j)
                            if (stObj != null) {
                                val stName = stObj.optString("stationName")
                                    .trim()
                                    .replace(Regex("\\s+"), " ")
                                val lat = stObj.optDouble("latitude", Double.NaN)
                                val lng = stObj.optDouble("longitude", Double.NaN)
                                if (stName.isNotBlank() && !lat.isNaN() && !lng.isNaN() && lat > 1.0 && lng > 1.0) {
                                    add(
                                        BusStation(
                                            id = stObj.optInt("stationId", j),
                                            name = stName,
                                            sort = stObj.optInt("stationSort", j + 1),
                                            lat = lat,
                                            lng = lng,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }.sortedBy { it.sort }
                if (stations.isNotEmpty()) {
                    add(BusRoute(id = id, name = name, stations = stations))
                }
            }
        }
    }

    private fun parseVehicles(arr: JSONArray?): List<LiveBus> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val routeItem = arr.optJSONObject(i) ?: continue
                val fallbackRouteId = routeItem.optInt("routeId", -1)
                val positions = routeItem.optJSONArray("positions") ?: continue
                for (j in 0 until positions.length()) {
                    val p = positions.optJSONObject(j) ?: continue
                    val lat = p.optDouble("lat", p.optDouble("mlat", Double.NaN))
                    val lng = p.optDouble("lng", p.optDouble("mlng", Double.NaN))
                    if (lat.isNaN() || lng.isNaN() || lat < 1.0 || lng < 1.0) continue
                    val plate = p.optString("vi").ifBlank { "校巴#${j + 1}" }
                    val digits = Regex("\\d{2,4}$").find(plate)?.value ?: plate.takeLast(3)
                    val rawTm = p.optString("tm").trim()
                    val timeText = if (rawTm.contains("T")) rawTm.substringAfter("T").take(8) else rawTm.takeLast(8)
                    val heading = p.optDouble("directionDegree", Double.NaN)
                        .takeIf { !it.isNaN() } ?: -1.0
                    add(
                        LiveBus(
                            plate = plate,
                            shortNo = digits,
                            routeId = p.optInt("routeId", fallbackRouteId),
                            lat = lat,
                            lng = lng,
                            speedKmh = p.optDouble("speed", 0.0).coerceAtLeast(0.0),
                            headingDeg = heading,
                            timeText = timeText,
                        ),
                    )
                }
            }
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun estimateAlongRouteMeters(
        route: BusRoute,
        bus: LiveBus,
        targetStationIdx: Int,
    ): Pair<Int, Double> {
        val st = route.stations
        if (st.isEmpty()) return 0 to 0.0
        var nearestIdx = 0
        var nearestDist = Double.MAX_VALUE
        st.forEachIndexed { idx, s ->
            val d = haversineMeters(bus.lat, bus.lng, s.lat, s.lng)
            if (d < nearestDist) {
                nearestDist = d
                nearestIdx = idx
            }
        }
        if (nearestIdx == targetStationIdx) {
            return nearestIdx to nearestDist
        }

        // 结合车速与航向角判断正向/返程，使到站估算更贴合校园往返线路
        var stepDir = if (targetStationIdx >= nearestIdx) 1 else -1
        if (bus.speedKmh >= 3.0 && bus.headingDeg >= 0.0) {
            val hRad = Math.toRadians(bus.headingDeg)
            val hx = sin(hRad)
            val hy = cos(hRad)
            val cosLat = cos(Math.toRadians(bus.lat))
            val fwdDot = if (nearestIdx < st.lastIndex) {
                val dx = (st[nearestIdx + 1].lng - st[nearestIdx].lng) * cosLat
                val dy = st[nearestIdx + 1].lat - st[nearestIdx].lat
                val len = hypot(dx, dy).coerceAtLeast(1e-9)
                (dx * hx + dy * hy) / len
            } else {
                -2.0
            }
            val revDot = if (nearestIdx > 0) {
                val dx = (st[nearestIdx - 1].lng - st[nearestIdx].lng) * cosLat
                val dy = st[nearestIdx - 1].lat - st[nearestIdx].lat
                val len = hypot(dx, dy).coerceAtLeast(1e-9)
                (dx * hx + dy * hy) / len
            } else {
                -2.0
            }
            if (fwdDot > revDot && fwdDot > 0.15) stepDir = 1
            else if (revDot > fwdDot && revDot > 0.15) stepDir = -1
        }

        var pathDist = nearestDist
        var cur = nearestIdx
        var dir = stepDir
        var guard = 0
        val maxSteps = st.size * 2 + 2
        while (cur != targetStationIdx && guard++ < maxSteps) {
            var next = cur + dir
            if (next < 0 || next > st.lastIndex) {
                dir = -dir
                next = (cur + dir).coerceIn(0, st.lastIndex)
            }
            pathDist += haversineMeters(st[cur].lat, st[cur].lng, st[next].lat, st[next].lng)
            cur = next
        }
        return nearestIdx to pathDist
    }

    private fun buildBusScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var routes: List<BusRoute> = parseRoutes(
            host?.getString(KEY_CACHE_ROUTES, null)?.let { runCatching { JSONArray(it) }.getOrNull() },
        )
        var vehicles: List<LiveBus> = emptyList()
        var selectedRouteIdx = host?.getString(KEY_BUS_ROUTE_IDX, "0")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        var selectedStationName = host?.getString(KEY_BUS_STATION, "西大门").orEmpty()
        var lastUpdated = ""
        var statusMsg = ""
        var mapExpanded = false
        var savedMapRouteId = -1
        var savedMapScale = 1f
        var savedMapPanX = 0f
        var savedMapPanY = 0f
        var isAttached = true

        val mainHandler = Handler(Looper.getMainLooper())
        lateinit var render: () -> Unit

        fun load(silent: Boolean = false) {
            if (!silent) {
                statusMsg = "同步中..."
                render()
            }
            LiquidGlass.runAsync(
                work = {
                    val r = if (routes.isEmpty() || !silent) {
                        HzauPublicClient.getBusRoutes()
                    } else {
                        null
                    }
                    val v = runCatching { HzauPublicClient.getOnlineBuses() }.getOrElse { JSONArray() }
                    r to v
                },
                onSuccess = { (rArr, vArr) ->
                    if (!isAttached) return@runAsync
                    if (rArr != null) {
                        val parsedRoutes = parseRoutes(rArr)
                        if (parsedRoutes.isNotEmpty()) {
                            routes = parsedRoutes
                            val slim = JSONArray()
                            parsedRoutes.forEach { rt ->
                                val stArr = JSONArray()
                                rt.stations.forEach { s ->
                                    stArr.put(
                                        JSONObject()
                                            .put("stationId", s.id)
                                            .put("stationName", s.name)
                                            .put("stationSort", s.sort)
                                            .put("latitude", s.lat)
                                            .put("longitude", s.lng),
                                    )
                                }
                                slim.put(
                                    JSONObject()
                                        .put("routeId", rt.id)
                                        .put("routeName", rt.name)
                                        .put("routeStationVOS", stArr),
                                )
                            }
                            LiquidGlass.safePut(host, KEY_CACHE_ROUTES, slim.toString())
                        }
                    }
                    vehicles = parseVehicles(vArr)
                    lastUpdated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    if (!isAttached) return@runAsync
                    if (!silent) {
                        statusMsg = "同步失败：${err.message}"
                        render()
                    }
                },
            )
        }

        val autoRefreshTask = object : Runnable {
            override fun run() {
                if (!isAttached) return
                load(silent = true)
                mainHandler.postDelayed(this, AUTO_REFRESH_MS)
            }
        }
        root.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    isAttached = true
                    mainHandler.removeCallbacks(autoRefreshTask)
                    mainHandler.postDelayed(autoRefreshTask, AUTO_REFRESH_MS)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    isAttached = false
                    mainHandler.removeCallbacks(autoRefreshTask)
                }
            },
        )

        render = {
            holder.removeAllViews()
            val greenFg = LiquidGlass.readableAccent(context, accentGreen)

            val topCard = LiquidGlass.card(context, padV = 12, bottomMarginDp = 10)
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(
                LiquidGlass.text(context, "实时校巴", 16f, greenFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            titleRow.addView(
                LiquidGlass.pillButton(context, "刷新", accentGreen, primary = false) { load(silent = false) },
            )
            topCard.addView(titleRow)

            if (routes.isNotEmpty()) {
                val safeRouteIdx = selectedRouteIdx.coerceIn(0, routes.lastIndex)
                selectedRouteIdx = safeRouteIdx
                val activeRoute = routes[safeRouteIdx]
                if (savedMapRouteId != activeRoute.id) {
                    savedMapRouteId = activeRoute.id
                    savedMapScale = 1f
                    savedMapPanX = 0f
                    savedMapPanY = 0f
                }
                val stationNames = activeRoute.stations.map { it.name }
                val stIdx = stationNames.indexOf(selectedStationName).let { if (it >= 0) it else 0 }
                val targetStation = activeRoute.stations[stIdx]
                selectedStationName = targetStation.name

                topCard.addView(LiquidGlass.spacer(context, 8))
                topCard.addView(
                    LiquidGlass.chipRow(context, routes.map { it.name }, safeRouteIdx, accentGreen) { idx ->
                        selectedRouteIdx = idx
                        host?.putString(KEY_BUS_ROUTE_IDX, idx.toString())
                        render()
                    },
                )
                topCard.addView(LiquidGlass.spacer(context, 8))
                topCard.addView(
                    LiquidGlass.text(context, "候车站", 12f, LiquidGlass.textSecondary(context)),
                )
                topCard.addView(LiquidGlass.spacer(context, 4))
                topCard.addView(
                    LiquidGlass.dropdown(context, stationNames, stIdx) { idx ->
                        selectedStationName = stationNames[idx]
                        host?.putString(KEY_BUS_STATION, selectedStationName)
                        render()
                    },
                )
                if (statusMsg.isNotBlank()) {
                    topCard.addView(
                        LiquidGlass.text(context, statusMsg, 12f, LiquidGlass.textSecondary(context))
                            .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                    )
                }
                holder.addView(topCard)

                // 2. 预计到站卡片
                val routeBuses = vehicles.filter { it.routeId == activeRoute.id }
                val busStats = routeBuses.map { bus ->
                    val (nearIdx, alongMeters) = estimateAlongRouteMeters(activeRoute, bus, stIdx)
                    val effSpeedMps = (if (bus.speedKmh >= 6.0) bus.speedKmh.coerceAtMost(28.0) else 15.0) / 3.6
                    val etaMin = (alongMeters / effSpeedMps / 60.0).roundToInt().coerceAtLeast(1)
                    val nearDist = haversineMeters(
                        bus.lat,
                        bus.lng,
                        activeRoute.stations[nearIdx].lat,
                        activeRoute.stations[nearIdx].lng,
                    ).roundToInt()
                    Triple(bus, nearIdx to nearDist, alongMeters to etaMin)
                }.sortedBy { it.third.first }

                val etaCard = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = GradientDrawable().apply {
                        cornerRadius = LiquidGlass.dpF(context, 18f)
                        setColor(Color.parseColor("#236634"))
                    }
                    setPadding(
                        LiquidGlass.dp(context, 16),
                        LiquidGlass.dp(context, 14),
                        LiquidGlass.dp(context, 16),
                        LiquidGlass.dp(context, 14),
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = LiquidGlass.dp(context, 10) }
                }
                etaCard.addView(
                    LiquidGlass.text(context, "预计到站", 13f, Color.parseColor("#DCFCE7")),
                )
                val best = busStats.firstOrNull()
                if (best != null) {
                    val (bus, _, distEta) = best
                    val (alongMeters, etaMin) = distEta
                    val etaHeadline = if (alongMeters < 140.0) "即将进站" else "约 $etaMin 分钟"
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.BOTTOM
                        setPadding(0, LiquidGlass.dp(context, 4), 0, LiquidGlass.dp(context, 4))
                    }
                    row.addView(LiquidGlass.text(context, etaHeadline, 25f, Color.WHITE, bold = true))
                    row.addView(
                        LiquidGlass.text(
                            context,
                            "   ${bus.plate} → ${targetStation.name}",
                            13.5f,
                            Color.parseColor("#E2FBE8"),
                            bold = true,
                        ),
                    )
                    etaCard.addView(row)
                    val upd = if (lastUpdated.isNotBlank()) " · $lastUpdated" else ""
                    etaCard.addView(
                        LiquidGlass.text(
                            context,
                            "${routeBuses.size} 辆在线$upd",
                            12.5f,
                            Color.parseColor("#BBF7D0"),
                        ),
                    )
                } else {
                    etaCard.addView(
                        LiquidGlass.text(context, "暂无在线校巴", 20f, Color.WHITE, bold = true)
                            .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, LiquidGlass.dp(context, 4)) },
                    )
                    val allOnline = vehicles.size
                    if (allOnline > 0) {
                        etaCard.addView(
                            LiquidGlass.text(context, "其他线路 $allOnline 辆在线", 12.5f, Color.parseColor("#BBF7D0")),
                        )
                    }
                }
                holder.addView(etaCard)

                // 3. 简洁原生交互校巴地图（真实等比地理瓦片底图 + 矢量线路 + 实时车辆，无嵌入式网页）
                val mapFrame = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        LiquidGlass.dp(context, if (mapExpanded) 460 else 290),
                    ).apply { bottomMargin = LiquidGlass.dp(context, 6) }
                    background = GradientDrawable().apply {
                        cornerRadius = LiquidGlass.dpF(context, 18f)
                        setColor(if (LiquidGlass.isDark(context)) Color.parseColor("#181E29") else Color.parseColor("#EDF1F5"))
                        setStroke(
                            LiquidGlass.dp(context, 1).coerceAtLeast(1),
                            if (LiquidGlass.isDark(context)) Color.parseColor("#38FFFFFF") else Color.parseColor("#24000000"),
                        )
                    }
                    clipToOutline = true
                }
                val mapView = BusRouteMapView(
                    context = context,
                    route = activeRoute,
                    selectedStationIdx = stIdx,
                    buses = routeBuses,
                    dark = LiquidGlass.isDark(context),
                    initialScale = savedMapScale,
                    initialPanX = savedMapPanX,
                    initialPanY = savedMapPanY,
                    onTransformChange = { sc, px, py ->
                        savedMapScale = sc
                        savedMapPanX = px
                        savedMapPanY = py
                    },
                    onSelectStation = { idx ->
                        selectedStationName = activeRoute.stations[idx].name
                        host?.putString(KEY_BUS_STATION, selectedStationName)
                        render()
                    },
                )
                mapFrame.addView(
                    mapView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                val ctrlRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, LiquidGlass.dp(context, 8), LiquidGlass.dp(context, 8), 0)
                }
                ctrlRow.addView(
                    LiquidGlass.badge(context, "＋", accentBlue).apply {
                        setOnClickListener { mapView.zoomBy(1.35f) }
                    },
                )
                ctrlRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 5), 1) })
                ctrlRow.addView(
                    LiquidGlass.badge(context, "－", accentBlue).apply {
                        setOnClickListener { mapView.zoomBy(0.75f) }
                    },
                )
                ctrlRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 5), 1) })
                ctrlRow.addView(
                    LiquidGlass.badge(context, "复位", accentTeal).apply {
                        setOnClickListener { mapView.resetTransform() }
                    },
                )
                ctrlRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 5), 1) })
                ctrlRow.addView(
                    LiquidGlass.badge(context, if (mapExpanded) "收起" else "放大", accentGreen).apply {
                        setOnClickListener {
                            mapExpanded = !mapExpanded
                            render()
                        }
                    },
                )
                mapFrame.addView(
                    ctrlRow,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.END,
                    ),
                )
                holder.addView(mapFrame)
                holder.addView(LiquidGlass.spacer(context, 4))

                // 4. 车辆实时位置明细
                if (busStats.isNotEmpty()) {
                    holder.addView(LiquidGlass.sectionTitle(context, "车辆位置 (${busStats.size})"))
                    val vCard = LiquidGlass.card(context, padV = 12, bottomMarginDp = 10)
                    busStats.forEachIndexed { idx, (bus, nearInfo, _) ->
                        if (idx > 0) vCard.addView(LiquidGlass.divider(context))
                        val nearStation = activeRoute.stations[nearInfo.first]
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setOnClickListener {
                                selectedStationName = nearStation.name
                                host?.putString(KEY_BUS_STATION, selectedStationName)
                                render()
                            }
                        }
                        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                        col.addView(
                            LiquidGlass.text(
                                context,
                                "${bus.plate} · ${nearStation.name}附近",
                                14.5f,
                                bold = true,
                            ),
                        )
                        val tmPart = if (bus.timeText.isNotBlank()) " · ${bus.timeText}" else ""
                        col.addView(
                            LiquidGlass.text(
                                context,
                                "${nearInfo.second} m · ${"%.0f".format(bus.speedKmh)} km/h$tmPart",
                                12.5f,
                                LiquidGlass.textSecondary(context),
                            ),
                        )
                        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        row.addView(LiquidGlass.badge(context, bus.shortNo, accentGreen))
                        vCard.addView(row)
                    }
                    holder.addView(vCard)
                }

                // 5. 沿途站点（可点击切换候车站）
                val busNearSet = busStats.map { it.second.first }.toSet()
                holder.addView(LiquidGlass.sectionTitle(context, "沿途站点 · ${activeRoute.stations.size} 站"))
                val stCard = LiquidGlass.card(context, padV = 10, bottomMarginDp = 10)
                activeRoute.stations.forEachIndexed { idx, s ->
                    if (idx > 0) stCard.addView(LiquidGlass.divider(context))
                    val isTarget = idx == stIdx
                    val hasBus = idx in busNearSet
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, LiquidGlass.dp(context, 4), 0, LiquidGlass.dp(context, 4))
                        setOnClickListener {
                            selectedStationName = s.name
                            host?.putString(KEY_BUS_STATION, selectedStationName)
                            render()
                        }
                    }
                    row.addView(
                        LiquidGlass.text(
                            context,
                            "${idx + 1}. ${s.name}",
                            14f,
                            if (isTarget) LiquidGlass.readableAccent(context, accentAmber) else LiquidGlass.textPrimary(context),
                            bold = isTarget || hasBus,
                        ),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    if (hasBus) {
                        row.addView(LiquidGlass.badge(context, "车在附近", accentGreen))
                    }
                    if (isTarget) {
                        if (hasBus) {
                            row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
                        }
                        row.addView(LiquidGlass.badge(context, "候车站", accentAmber))
                    }
                    stCard.addView(row)
                }
                holder.addView(stCard)
            } else {
                if (statusMsg.isNotBlank()) {
                    topCard.addView(
                        LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                            .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                    )
                }
                holder.addView(topCard)
            }
        }

        render()
        load(silent = false)
        root.addView(holder)
        return root
    }

    /**
     * 简洁原生校巴地图视图：
     * - 采用标准 Web Mercator 等比地理投影（无横向/纵向拉伸变形）
     * - 异步加载极简低饱和度真实校园底图瓦片（GCJ-02 坐标系与华农校巴坐标精确对齐，离线自动退回极简网格）
     * - 叠加高对比度蓝色线路、白色描边站点、橙色候车站与实时车辆航向胶囊
     */
    private inner class BusRouteMapView(
        context: Context,
        private val route: BusRoute,
        private val selectedStationIdx: Int,
        private val buses: List<LiveBus>,
        private val dark: Boolean,
        initialScale: Float,
        initialPanX: Float,
        initialPanY: Float,
        private val onTransformChange: (Float, Float, Float) -> Unit,
        private val onSelectStation: (Int) -> Unit,
    ) : View(context) {

        private var scaleFactor = initialScale.coerceIn(0.75f, 3.8f)
        private var panX = initialPanX
        private var panY = initialPanY
        private var lastTouchX = 0f
        private var lastTouchY = 0f
        private var downX = 0f
        private var downY = 0f
        private var moved = false
        private val projectedStations = mutableListOf<Pair<Float, Float>>()

        private val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val prev = scaleFactor
                    val next = (scaleFactor * detector.scaleFactor).coerceIn(0.75f, 3.8f)
                    if (next != prev) {
                        val ratio = next / prev
                        val fx = detector.focusX - width / 2f
                        val fy = detector.focusY - height / 2f
                        panX = (panX - fx) * ratio + fx
                        panY = (panY - fy) * ratio + fy
                        scaleFactor = next
                        onTransformChange(scaleFactor, panX, panY)
                        invalidate()
                    }
                    return true
                }
            },
        )

        private val routeCasingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CC0F172A") else Color.parseColor("#EEFFFFFF")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 6.2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 3.4f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val stationFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val stationStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 2.4f)
        }
        private val selectedHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38EA580C")
            style = Paint.Style.FILL
        }
        private val selectedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EA580C")
            style = Paint.Style.FILL
        }
        private val selectedRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 2.8f)
        }
        private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CC0F172A") else Color.parseColor("#D9FFFFFF")
            style = Paint.Style.FILL
        }
        private val selectedLabelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EA580C")
            style = Paint.Style.FILL
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
            textSize = LiquidGlass.dpF(context, 10f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val selectedLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = LiquidGlass.dpF(context, 10.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val busBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#14532D")
            style = Paint.Style.FILL
        }
        private val busDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#22C55E")
            style = Paint.Style.FILL
        }
        private val busBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 1.5f)
        }
        private val busTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = LiquidGlass.dpF(context, 11f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val hudBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#B80F172A") else Color.parseColor("#CCFFFFFF")
            style = Paint.Style.FILL
        }
        private val hudLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CBD5E1") else Color.parseColor("#334155")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 1.4f)
        }
        private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CBD5E1") else Color.parseColor("#334155")
            textSize = LiquidGlass.dpF(context, 9.5f)
            textAlign = Paint.Align.CENTER
        }

        fun resetTransform() {
            scaleFactor = 1f
            panX = 0f
            panY = 0f
            onTransformChange(scaleFactor, panX, panY)
            invalidate()
        }

        fun zoomBy(multiplier: Float) {
            val prev = scaleFactor
            val next = (scaleFactor * multiplier).coerceIn(0.75f, 3.8f)
            if (next != prev) {
                val ratio = next / prev
                panX *= ratio
                panY *= ratio
                scaleFactor = next
                onTransformChange(scaleFactor, panX, panY)
                invalidate()
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastTouchX = event.x
                    lastTouchY = event.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress && event.pointerCount == 1) {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        if (hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > LiquidGlass.dp(context, 8)) {
                            moved = true
                        }
                        panX += dx
                        panY += dy
                        lastTouchX = event.x
                        lastTouchY = event.y
                        onTransformChange(scaleFactor, panX, panY)
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && !scaleDetector.isInProgress) {
                        val hitRadius = LiquidGlass.dpF(context, 26f)
                        var hitIdx = -1
                        var bestD = hitRadius
                        projectedStations.forEachIndexed { idx, (sx, sy) ->
                            val d = hypot((event.x - sx).toDouble(), (event.y - sy).toDouble()).toFloat()
                            if (d < bestD) {
                                bestD = d
                                hitIdx = idx
                            }
                        }
                        if (hitIdx >= 0) {
                            onSelectStation(hitIdx)
                        }
                    }
                }
            }
            return true
        }

        private fun lngToWorldX(lng: Double, z: Int): Double {
            val scale = 256.0 * (1 shl z)
            return (lng + 180.0) / 360.0 * scale
        }

        private fun latToWorldY(lat: Double, z: Int): Double {
            val scale = 256.0 * (1 shl z)
            val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * scale
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val allLats = route.stations.map { it.lat } + buses.map { it.lat }
            val allLngs = route.stations.map { it.lng } + buses.map { it.lng }
            if (allLats.isEmpty()) return

            // 纯净等比 Web Mercator 投影（仅展示线路、站点与车辆，无背景地图瓦片）
            val projZoom = 15
            val xs = allLngs.map { lngToWorldX(it, projZoom) }
            val ys = allLats.map { latToWorldY(it, projZoom) }
            val minWx = xs.minOrNull() ?: return
            val maxWx = xs.maxOrNull() ?: return
            val minWy = ys.minOrNull() ?: return
            val maxWy = ys.maxOrNull() ?: return
            val centerWx = (minWx + maxWx) / 2.0
            val centerWy = (minWy + maxWy) / 2.0
            val spanWx = (maxWx - minWx).coerceAtLeast(180.0)
            val spanWy = (maxWy - minWy).coerceAtLeast(120.0)

            val padX = LiquidGlass.dpF(context, 42f)
            val padY = LiquidGlass.dpF(context, 48f)
            val usableW = (w - padX * 2f).coerceAtLeast(60f)
            val usableH = (h - padY * 2f).coerceAtLeast(60f)
            val baseFitScale = min(usableW / spanWx.toFloat(), usableH / spanWy.toFloat())
            val effectiveScale = baseFitScale * scaleFactor

            fun worldToScreen(wx: Double, wy: Double): Pair<Float, Float> {
                val sx = ((wx - centerWx) * effectiveScale).toFloat() + w / 2f + panX
                val sy = ((wy - centerWy) * effectiveScale).toFloat() + h / 2f + panY
                return sx to sy
            }

            // 1. 线路折线（外描边 + 亮蓝主线）
            projectedStations.clear()
            val path = Path()
            route.stations.forEachIndexed { idx, s ->
                val (sx, sy) = worldToScreen(lngToWorldX(s.lng, projZoom), latToWorldY(s.lat, projZoom))
                projectedStations += sx to sy
                if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            }
            canvas.drawPath(path, routeCasingPaint)
            canvas.drawPath(path, linePaint)

            // 5. 站点圆点与防重叠胶囊站名
            val rNormal = LiquidGlass.dpF(context, 5.2f)
            val rSel = LiquidGlass.dpF(context, 8.8f)
            val placedLabels = mutableListOf<Pair<Float, Float>>()

            // 先绘制普通站点，最后绘制候车站以确保高亮始终在最上层
            route.stations.forEachIndexed { idx, s ->
                if (idx == selectedStationIdx) return@forEachIndexed
                val (sx, sy) = projectedStations[idx]
                canvas.drawCircle(sx, sy, rNormal, stationFill)
                canvas.drawCircle(sx, sy, rNormal, stationStroke)
                val shortLabel = s.name.substringBefore("（").substringBefore("(")
                val minGap = if (scaleFactor >= 1.5f) LiquidGlass.dpF(context, 42f) else LiquidGlass.dpF(context, 56f)
                val tooClose = placedLabels.any { (px, py) ->
                    hypot((sx - px).toDouble(), (sy - py).toDouble()) < minGap
                }
                val selectedPos = projectedStations.getOrNull(selectedStationIdx)
                val nearSelected = selectedPos != null &&
                    hypot((sx - selectedPos.first).toDouble(), (sy - selectedPos.second).toDouble()) < LiquidGlass.dpF(context, 48f)
                if (!tooClose && !nearSelected && (idx == 0 || idx == route.stations.lastIndex || idx % 2 == 0 || scaleFactor >= 1.6f)) {
                    drawLabelPill(canvas, shortLabel, sx, sy + rNormal + LiquidGlass.dpF(context, 13f), selected = false)
                    placedLabels += sx to sy
                }
            }

            if (selectedStationIdx in route.stations.indices) {
                val (sx, sy) = projectedStations[selectedStationIdx]
                val s = route.stations[selectedStationIdx]
                canvas.drawCircle(sx, sy, rSel + LiquidGlass.dpF(context, 6f), selectedHalo)
                canvas.drawCircle(sx, sy, rSel, selectedFill)
                canvas.drawCircle(sx, sy, rSel, selectedRing)
                val selLabel = s.name.substringBefore("（").substringBefore("(")
                drawLabelPill(canvas, selLabel, sx, sy - rSel - LiquidGlass.dpF(context, 10f), selected = true)
            }

            // 3. 在线车辆实时定位胶囊 + 航向箭头
            buses.forEach { bus ->
                val (bx, by) = worldToScreen(lngToWorldX(bus.lng, projZoom), latToWorldY(bus.lat, projZoom))
                // 定位圆点与航向小三角
                canvas.drawCircle(bx, by, LiquidGlass.dpF(context, 5.5f), busBorderPaint)
                canvas.drawCircle(bx, by, LiquidGlass.dpF(context, 4.5f), busDotPaint)
                if (bus.speedKmh >= 3.0 && bus.headingDeg >= 0.0) {
                    canvas.save()
                    canvas.rotate(bus.headingDeg.toFloat(), bx, by)
                    val arrow = Path().apply {
                        val tip = LiquidGlass.dpF(context, 12f)
                        val base = LiquidGlass.dpF(context, 6f)
                        val halfW = LiquidGlass.dpF(context, 4f)
                        moveTo(bx, by - tip)
                        lineTo(bx - halfW, by - base)
                        lineTo(bx + halfW, by - base)
                        close()
                    }
                    canvas.drawPath(arrow, busBgPaint)
                    canvas.restore()
                }
                val tag = "校巴 ${bus.shortNo}"
                val tw = busTextPaint.measureText(tag) + LiquidGlass.dpF(context, 16f)
                val th = LiquidGlass.dpF(context, 22f)
                val lift = LiquidGlass.dpF(context, 10f)
                val rect = RectF(bx - tw / 2f, by - lift - th, bx + tw / 2f, by - lift)
                val rad = th / 2f
                canvas.drawRoundRect(rect, rad, rad, busBgPaint)
                canvas.drawRoundRect(rect, rad, rad, busBorderPaint)
                val fm = busTextPaint.fontMetrics
                val textY = rect.centerY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText(tag, rect.centerX(), textY, busTextPaint)
            }

            // 4. 左下角动态比例尺
            val avgLat = allLats.average()
            val metersPerWorldPx = (156543.03392 * cos(Math.toRadians(avgLat))) / (1 shl projZoom)
            val metersPerScreenPx = metersPerWorldPx / effectiveScale
            val targetBarPx = LiquidGlass.dpF(context, 56f)
            val rawMeters = metersPerScreenPx * targetBarPx
            val niceMeters = when {
                rawMeters < 75 -> 50
                rawMeters < 150 -> 100
                rawMeters < 350 -> 200
                rawMeters < 750 -> 500
                else -> 1000
            }
            val barPx = (niceMeters / metersPerScreenPx).toFloat().coerceIn(LiquidGlass.dpF(context, 28f), LiquidGlass.dpF(context, 92f))
            val margin = LiquidGlass.dpF(context, 10f)
            val barLeft = margin + LiquidGlass.dpF(context, 6f)
            val barBottom = h - margin - LiquidGlass.dpF(context, 5f)
            val scaleBg = RectF(
                margin,
                barBottom - LiquidGlass.dpF(context, 18f),
                barLeft + barPx + LiquidGlass.dpF(context, 6f),
                h - margin,
            )
            canvas.drawRoundRect(scaleBg, LiquidGlass.dpF(context, 8f), LiquidGlass.dpF(context, 8f), hudBgPaint)
            canvas.drawLine(barLeft, barBottom, barLeft + barPx, barBottom, hudLinePaint)
            canvas.drawLine(barLeft, barBottom - LiquidGlass.dpF(context, 4f), barLeft, barBottom, hudLinePaint)
            canvas.drawLine(barLeft + barPx, barBottom - LiquidGlass.dpF(context, 4f), barLeft + barPx, barBottom, hudLinePaint)
            val scaleText = if (niceMeters >= 1000) "${niceMeters / 1000} km" else "$niceMeters m"
            canvas.drawText(scaleText, barLeft + barPx / 2f, barBottom - LiquidGlass.dpF(context, 5f), hudTextPaint)
        }

        private fun drawLabelPill(canvas: Canvas, text: String, cx: Float, cy: Float, selected: Boolean) {
            val paint = if (selected) selectedLabelPaint else labelPaint
            val bg = if (selected) selectedLabelBgPaint else labelBgPaint
            val padH = LiquidGlass.dpF(context, 6f)
            val padV = LiquidGlass.dpF(context, 3f)
            val tw = paint.measureText(text)
            val fm = paint.fontMetrics
            val th = fm.descent - fm.ascent
            val rect = RectF(
                cx - tw / 2f - padH,
                cy - th / 2f - padV,
                cx + tw / 2f + padH,
                cy + th / 2f + padV,
            )
            val r = LiquidGlass.dpF(context, 7f)
            canvas.drawRoundRect(rect, r, r, bg)
            canvas.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, paint)
        }
    }

    // ---------------------------------------------------------------- 主页直观组件：仅显示已关注充电桩空余总数

    private fun buildChargerWidget(context: Context): View {
        val summary = host?.getString(KEY_FAV_SUMMARY, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val favCount = summary?.optInt("count", 0) ?: 0
        if (favCount > 0) {
            val free = summary?.optInt("free_ports", 0) ?: 0
            val total = summary?.optInt("total_ports", 0) ?: 0
            val label = summary?.optString("label").orEmpty().ifBlank { "关注${favCount}桩" }
            val fg = LiquidGlass.readableAccent(context, if (free == 0) accentRed else accentTeal)
            return LiquidGlass.unifiedWidget(
                context = context,
                title = label,
                value = "$free 空余",
                subtitle = "共 $total 孔",
                accentColor = accentTeal,
                valueColor = fg,
            )
        }
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "关注充电桩",
            value = "未关注",
            subtitle = "进入页内关注站点",
            accentColor = accentTeal,
            valueColor = LiquidGlass.textSecondary(context),
        )
    }

    companion object {
        private const val KEY_AREA = "charger_area"
        private const val KEY_WAIT = "charger_wait_minutes"
        private const val KEY_CACHE_CHARGER = "cache_charger"
        private const val KEY_CACHE_ROUTES = "cache_bus_routes"
        private const val KEY_FAV_STATIONS = "fav_stations"
        private const val KEY_FAV_SUMMARY = "fav_charger_summary"
        private const val KEY_BUS_ROUTE_IDX = "bus_route_idx"
        private const val KEY_BUS_STATION = "bus_station_name"
        private const val AUTO_REFRESH_MS = 15_000L
    }
}
