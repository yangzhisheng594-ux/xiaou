package com.openschedule.plugin.hzau.affairs

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauCasSession
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject

/**
 * 华农「学工请假与狮山指南」原生液态玻璃插件。
 * - 自动读取设置里的统一校园账号；
 * - 正确解析新学工 applylist.zf (data.rows) 与指南正文 context；
 * - 零冗余解释性小字。
 */
class AffairsAndGuidePlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentRose = Color.parseColor("#E11D48")
    private val accentBlue = Color.parseColor("#0071E3")
    private val accentGreen = Color.parseColor("#16A34A")

    private val logisticsLinks = listOf(
        "新学工请假大厅" to "https://bkxgxt.hzau.edu.cn/",
        "校园维修报修" to "https://bx.hzau.edu.cn/wxweb/",
        "学生公寓服务" to "https://gyxc.hzau.edu.cn/homedl/sso-client/index",
        "西苑速购商城" to "https://shop.hzau.edu.cn/",
        "智慧食安公示" to "https://zhsa.hzau.edu.cn/Easy7/#/",
    )

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("leave", "请假与后勤", "list") { ctx -> buildLeaveLogisticsScreen(ctx) },
        NativeScreen("repair", "宿舍报修", "bolt") { ctx -> buildRepairScreen(ctx) },
        NativeScreen("guides", "生活指南", "book") { ctx -> buildGuidesScreen(ctx) },
        NativeScreen("clubs", "社团广场", "apps") { ctx -> buildClubsScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("affairs_quick", "请假事务", "list", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun casTgc(): String = host?.getString("campus.cas_tgc", "").orEmpty()

    private fun hasCasAuth(): Boolean {
        val (u, p) = credentials()
        return casTgc().isNotBlank() || (u.isNotBlank() && p.isNotBlank())
    }

    // ---------------------------------------------------------------- 页面：宿舍报修 (bx.hzau.edu.cn)

    private fun buildRepairScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val blueFg = LiquidGlass.readableAccent(context, accentBlue)

        if (!hasCasAuth()) {
            root.addView(LiquidGlass.accountMissingCard(context, accentBlue, host))
        }

        val hero = LiquidGlass.card(context, tintColor = accentBlue)
        hero.addView(LiquidGlass.text(context, "宿舍报修与进度", 15.5f, blueFg, bold = true))
        hero.addView(LiquidGlass.spacer(context, 8))
        val status = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context))

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            LiquidGlass.pillButton(context, "我的报修", accentBlue) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                status.text = "查询报修记录..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        HzauParsers.parseRepairTickets(cas.fetchMyRepairs(u))
                    },
                    onSuccess = { tickets ->
                        status.text = "共 ${tickets.size} 条报修单"
                        resultBox.removeAllViews()
                        if (tickets.isEmpty()) {
                            val empty = LiquidGlass.card(context)
                            empty.addView(LiquidGlass.text(context, "暂无宿舍报修记录", 13.5f, LiquidGlass.textSecondary(context)))
                            resultBox.addView(empty)
                            return@runAsync
                        }
                        tickets.forEach { t ->
                            val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                            val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                            top.addView(
                                LiquidGlass.text(context, t.content, 14.5f, bold = true),
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                            )
                            top.addView(
                                LiquidGlass.badge(
                                    context,
                                    t.statusLabel,
                                    if (t.statusLabel.contains("完成") || t.statusLabel.contains("结")) accentGreen else accentBlue,
                                ),
                            )
                            card.addView(top)
                            val meta = listOf(t.location, t.submitTime)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            if (meta.isNotBlank()) {
                                card.addView(
                                    LiquidGlass.text(context, meta, 12.5f, LiquidGlass.textSecondary(context))
                                        .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                                )
                            }
                            resultBox.addView(card)
                        }
                    },
                    onError = { err -> status.text = "查询失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
        btnRow.addView(
            LiquidGlass.pillButton(context, "发起报修", accentGreen, primary = false) {
                LiquidGlass.showCasWebDialog(context, host, "宿舍报修", "https://bx.hzau.edu.cn/wxweb/")
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        hero.addView(btnRow)
        hero.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(hero)
        root.addView(resultBox)
        return root
    }

    // ---------------------------------------------------------------- 页面 1：学工请假 + 后勤入口

    private fun buildLeaveLogisticsScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val roseFg = LiquidGlass.readableAccent(context, accentRose)
        if (!hasCasAuth()) {
            root.addView(LiquidGlass.accountMissingCard(context, accentRose, host))
        }

        val card = LiquidGlass.card(context, tintColor = accentRose)
        card.addView(LiquidGlass.text(context, "新学工请假与审批", 15.5f, roseFg, bold = true))
        card.addView(LiquidGlass.spacer(context, 8))
        val kwEdit = LiquidGlass.input(context, "服务关键词（留空查全部）", "请假")
        val status = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context))
        card.addView(kwEdit)
        card.addView(LiquidGlass.spacer(context, 10))

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            LiquidGlass.pillButton(context, "学工服务", accentRose) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                val kw = kwEdit.text.toString().trim()
                status.text = "查询中..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        cas.fetchXgxtServices(kw)
                    },
                    onSuccess = { arr ->
                        status.text = "共 ${arr.length()} 项服务"
                        resultBox.removeAllViews()
                        val listCard = LiquidGlass.card(context)
                        for (i in 0 until arr.length().coerceAtMost(30)) {
                            val item = arr.optJSONObject(i) ?: continue
                            if (i > 0) listCard.addView(LiquidGlass.divider(context))
                            listCard.addView(LiquidGlass.text(context, item.optString("fwmc"), 14.5f, bold = true))
                            val sub = listOf(item.optString("fwjc"), item.optString("kfsj"))
                                .filter { it.isNotBlank() && it != "null" }
                                .joinToString(" · ")
                            if (sub.isNotBlank()) listCard.addView(LiquidGlass.text(context, sub, 12.5f, LiquidGlass.textSecondary(context)))
                        }
                        if (arr.length() == 0) {
                            listCard.addView(LiquidGlass.text(context, "未匹配到相关学工服务", 13.5f, LiquidGlass.textSecondary(context)))
                        }
                        resultBox.addView(listCard)
                    },
                    onError = { err -> status.text = "查询失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
        btnRow.addView(
            LiquidGlass.pillButton(context, "审批进度", accentBlue, primary = false) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                status.text = "加载中..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        cas.fetchXgxtApplications()
                    },
                    onSuccess = { obj ->
                        val rows = obj.optJSONObject("data")?.optJSONArray("rows")
                            ?: obj.optJSONArray("items")
                            ?: obj.optJSONArray("list")
                            ?: JSONArray()
                        status.text = "审批记录 ${rows.length()} 条"
                        resultBox.removeAllViews()
                        val listCard = LiquidGlass.card(context)
                        if (rows.length() == 0) {
                            listCard.addView(LiquidGlass.text(context, "当前无在办审批记录", 13.5f, LiquidGlass.textSecondary(context)))
                        } else {
                            for (i in 0 until rows.length()) {
                                val itObj = rows.optJSONObject(i) ?: continue
                                if (i > 0) listCard.addView(LiquidGlass.divider(context))
                                val name = itObj.optString("BIZ_NAME")
                                    .ifBlank { itObj.optString("fwmc") }
                                    .ifBlank { "事务申请" }
                                val st = itObj.optString("FLOWSTATUS").ifBlank { "进行中" }
                                val act = itObj.optString("ACTNAME")
                                val time = itObj.optString("CREATE_TIME").ifBlank { itObj.optString("sqsj") }
                                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                                row.addView(
                                    LiquidGlass.text(context, name, 14.5f, bold = true),
                                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                                )
                                row.addView(LiquidGlass.badge(context, st, accentBlue))
                                listCard.addView(row)
                                val sub = listOf(itObj.optString("GROUP_NAME"), act, time)
                                    .filter { s -> s.isNotBlank() && s != "null" }
                                    .joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    listCard.addView(LiquidGlass.text(context, sub, 12.5f, LiquidGlass.textSecondary(context)))
                                }
                            }
                        }
                        resultBox.addView(listCard)
                    },
                    onError = { err -> status.text = "加载失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        card.addView(btnRow)
        card.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(card)
        root.addView(resultBox)

        root.addView(LiquidGlass.sectionTitle(context, "校园服务直达"))
        val linksCard = LiquidGlass.card(context)
        logisticsLinks.forEachIndexed { idx, (title, url) ->
            if (idx > 0) linksCard.addView(LiquidGlass.divider(context))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(
                LiquidGlass.text(context, title, 14.5f, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(
                LiquidGlass.pillButton(context, "进入", accentBlue, primary = false) {
                    LiquidGlass.showCasWebDialog(context, host, title, url)
                },
            )
            linksCard.addView(row)
        }
        root.addView(linksCard)
        return root
    }

    // ---------------------------------------------------------------- 页面 2：免登录校园生活指南

    private fun buildGuidesScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var guides: JSONArray? = host?.getString(KEY_CACHE_GUIDES, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var status = ""
        val greenFg = LiquidGlass.readableAccent(context, accentGreen)

        lateinit var render: () -> Unit

        fun load() {
            status = "加载中..."
            render()
            LiquidGlass.runAsync(
                work = { HzauLionClient.getGuides() },
                onSuccess = { arr ->
                    guides = arr
                    LiquidGlass.safePut(host, KEY_CACHE_GUIDES, arr.toString())
                    status = ""
                    render()
                },
                onError = { err ->
                    status = "加载失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val top = LiquidGlass.card(context, tintColor = accentGreen)
            top.addView(LiquidGlass.text(context, "狮山生活指南", 15.5f, greenFg, bold = true))
            if (status.isNotBlank()) {
                top.addView(LiquidGlass.text(context, status, 12.5f, LiquidGlass.textSecondary(context)))
            }
            top.addView(LiquidGlass.spacer(context, 8))
            top.addView(LiquidGlass.pillButton(context, "刷新指南", accentGreen) { load() })
            holder.addView(top)

            val arr = guides
            if (arr != null && arr.length() > 0) {
                for (i in 0 until arr.length().coerceAtMost(30)) {
                    val g = arr.optJSONObject(i) ?: continue
                    val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                    val title = g.optString("name").ifBlank { g.optString("title") }
                    val id = g.optString("id")
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    row.addView(
                        LiquidGlass.text(context, title, 15f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    if (id.isNotBlank()) {
                        row.addView(
                            LiquidGlass.pillButton(context, "阅读", accentGreen, primary = false) {
                                Toast.makeText(context, "正文加载中…", Toast.LENGTH_SHORT).show()
                                LiquidGlass.runAsync(
                                    work = { HzauLionClient.getGuideDetail(id) },
                                    onSuccess = { d ->
                                        val rawBody = d.optString("context")
                                            .ifBlank { d.optString("content") }
                                            .ifBlank { d.optString("detail") }
                                        val extraImgs = buildString {
                                            listOf("img", "image", "pic", "cover", "imageUrl").forEach { key ->
                                                val imgUrl = d.optString(key).trim()
                                                if (imgUrl.startsWith("http") && !rawBody.contains(imgUrl)) {
                                                    append("<img src=\"").append(imgUrl).append("\" />")
                                                }
                                            }
                                            val imgsArr = d.optJSONArray("images")
                                            if (imgsArr != null) {
                                                for (k in 0 until imgsArr.length()) {
                                                    val u = imgsArr.optString(k).trim()
                                                    if (u.startsWith("http") && !rawBody.contains(u)) {
                                                        append("<img src=\"").append(u).append("\" />")
                                                    }
                                                }
                                            }
                                        }
                                        val combined = (extraImgs + rawBody).trim()
                                        if (combined.isBlank()) {
                                            Toast.makeText(context, "暂无正文", Toast.LENGTH_SHORT).show()
                                        } else {
                                            // 全屏阅读窗：页面内固定高度嵌 WebView 会吃掉竖向手势，导致整个指南列表滑不动。
                                            LiquidGlass.showRichHtmlDialog(
                                                context = context,
                                                title = title,
                                                rawHtml = combined,
                                                baseUrl = "https://lion.hzau.edu.cn/",
                                            )
                                        }
                                    },
                                    onError = { err ->
                                        Toast.makeText(context, "加载失败：${err.message}", Toast.LENGTH_SHORT).show()
                                    },
                                )
                            },
                        )
                    }
                    card.addView(row)
                    holder.addView(card)
                }
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 3：免登录华农社团广场

    private fun buildClubsScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var clubsRaw: JSONArray? = host?.getString(KEY_CACHE_CLUBS, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var status = ""
        val blueFg = LiquidGlass.readableAccent(context, accentBlue)
        val details = mutableMapOf<String, JSONObject>()
        val expandedIntros = mutableSetOf<String>()
        var detailLoadGeneration = 0

        lateinit var render: () -> Unit

        fun detailKey(id: String) = "cache_club_detail_$id"

        fun findClubId(c: JSONObject): String =
            c.optString("id").ifBlank { c.optString("clubId") }.trim()

        fun flatClubs(raw: JSONArray?): List<JSONObject> {
            val flat = mutableListOf<JSONObject>()
            if (raw != null) {
                for (i in 0 until raw.length()) {
                    val elem = raw.opt(i)
                    if (elem is JSONArray) {
                        for (j in 0 until elem.length()) elem.optJSONObject(j)?.let { flat += it }
                    } else if (elem is JSONObject) {
                        flat += elem
                    }
                }
            }
            return flat
        }

        fun parseContacts(d: JSONObject): List<String> {
            val out = mutableListOf<String>()
            val arr = d.optJSONArray("contact")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotBlank()) out += s
                }
            } else {
                val s = d.optString("contact").trim()
                if (s.isNotBlank()) out += s
            }
            return out
        }

        fun splitContact(raw: String): Pair<String, String> {
            val s = raw.trim()
            val idx = s.indexOfFirst { it == ':' || it == '：' }
            if (idx <= 0) return "QQ群" to s
            val label = s.substring(0, idx).trim().ifBlank { "QQ群" }
            val value = s.substring(idx + 1).trim()
            return label to value
        }

        fun prefetchDetails(raw: JSONArray) {
            val gen = ++detailLoadGeneration
            val pending = flatClubs(raw).map { findClubId(it) }.filter { it.isNotBlank() }.distinct()
            for (id in pending) {
                if (!details.containsKey(id)) {
                    host?.getString(detailKey(id), null)?.let { cached ->
                        runCatching { JSONObject(cached) }.getOrNull()?.let { details[id] = it }
                    }
                }
            }
            val missing = pending.filter { it !in details }
            if (missing.isEmpty()) return
            val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
            val remaining = java.util.concurrent.atomic.AtomicInteger(missing.size)
            val batch = java.util.concurrent.atomic.AtomicInteger(0)
            for (id in missing) {
                pool.execute {
                    val d = runCatching { HzauLionClient.getClubDetail(id) }.getOrNull() ?: JSONObject()
                    LiquidGlass.mainHandler.post {
                        if (gen != detailLoadGeneration) return@post
                        details[id] = d
                        if (d.length() > 0) LiquidGlass.safePut(host, detailKey(id), d.toString())
                        val left = remaining.decrementAndGet()
                        if (left == 0 || batch.incrementAndGet() % 16 == 0) render()
                    }
                }
            }
            pool.shutdown()
        }

        fun load() {
            status = "加载中..."
            render()
            LiquidGlass.runAsync(
                work = { HzauLionClient.getClubs() },
                onSuccess = { arr ->
                    clubsRaw = arr
                    LiquidGlass.safePut(host, KEY_CACHE_CLUBS, arr.toString())
                    status = ""
                    prefetchDetails(arr)
                    render()
                },
                onError = { err ->
                    status = "加载失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val flat = flatClubs(clubsRaw)
            val top = LiquidGlass.card(context, tintColor = accentBlue)
            top.addView(LiquidGlass.text(context, "华农社团", 15.5f, blueFg, bold = true))
            if (status.isNotBlank()) {
                top.addView(LiquidGlass.text(context, status, 13f, LiquidGlass.textSecondary(context)))
            }
            if (flat.isNotEmpty()) {
                top.addView(
                    LiquidGlass.text(
                        context,
                        "共 ${flat.size} 个社团 · 含 Logo、招新时间与介绍 · 点群号可复制",
                        13f,
                        LiquidGlass.textSecondary(context),
                    ).apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                )
            }
            top.addView(LiquidGlass.spacer(context, 8))
            top.addView(LiquidGlass.pillButton(context, "刷新社团", accentBlue) { load() })
            holder.addView(top)

            if (flat.isNotEmpty()) {
                flat.forEach { c ->
                    val id = findClubId(c)
                    val name = c.optString("name").ifBlank { c.optString("clubName") }
                    val detail = details[id]
                    val card = LiquidGlass.card(context, tintColor = accentBlue, padV = 12, bottomMarginDp = 8)
                    val header = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val logoSize = LiquidGlass.dp(context, 58)
                    val dark = LiquidGlass.isDark(context)
                    val initial = LiquidGlass.text(
                        context,
                        name.trim().take(1).ifBlank { "社" },
                        22f,
                        blueFg,
                        bold = true,
                        maxLines = 1,
                    ).apply {
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                    }
                    val logoBox = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(logoSize, logoSize)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(if (dark) Color.parseColor("#223247") else Color.parseColor("#EAF2FB"))
                            setStroke(
                                LiquidGlass.dp(context, 1).coerceAtLeast(1),
                                if (dark) Color.parseColor("#38FFFFFF") else Color.parseColor("#264A6E9E"),
                            )
                        }
                        clipToOutline = true
                    }
                    logoBox.addView(initial, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    val avatarUrl = c.optString("avatar").trim().ifBlank {
                        detail?.optString("avatar")?.trim().orEmpty()
                    }
                    if (avatarUrl.isNotBlank()) {
                        val logo = ImageView(context).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            contentDescription = "$name 社团 Logo"
                        }
                        logoBox.addView(logo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        ClubLogoLoader.load(context, avatarUrl, logo) { initial.visibility = View.GONE }
                    }
                    header.addView(logoBox)
                    val info = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(LiquidGlass.dp(context, 12), 0, 0, 0)
                    }
                    info.addView(LiquidGlass.text(context, name, 16f, bold = true, maxLines = 1))
                    info.addView(
                        LiquidGlass.text(
                            context,
                            "招新时间：一般在秋季学期（百团大战/社团文化节期间），以社团群通知为准",
                            12f,
                            LiquidGlass.textSecondary(context),
                            maxLines = 2,
                        ).apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                    )
                    header.addView(
                        info,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    card.addView(header)

                    val intro = detail?.optString("introduction")?.trim().orEmpty()
                    if (intro.isNotBlank()) {
                        val longIntro = intro.length > 110
                        val expanded = id in expandedIntros
                        val introView = LiquidGlass.text(
                            context,
                            intro,
                            13.5f,
                            LiquidGlass.textSecondary(context),
                            maxLines = if (!longIntro || expanded) Int.MAX_VALUE else 4,
                        ).apply { setPadding(0, LiquidGlass.dp(context, 10), 0, 0) }
                        card.addView(introView)
                        if (longIntro) {
                            val toggle = LiquidGlass.text(
                                context,
                                if (expanded) "收起" else "展开全文",
                                12.5f,
                                blueFg,
                                bold = true,
                                maxLines = 1,
                            ).apply {
                                setPadding(0, LiquidGlass.dp(context, 4), 0, 0)
                                setOnClickListener {
                                    val nowExpanded = if (id in expandedIntros) {
                                        expandedIntros.remove(id)
                                        false
                                    } else {
                                        expandedIntros.add(id)
                                        true
                                    }
                                    introView.maxLines = if (nowExpanded) Int.MAX_VALUE else 4
                                    introView.ellipsize = if (nowExpanded) null else TextUtils.TruncateAt.END
                                    text = if (nowExpanded) "收起" else "展开全文"
                                    introView.requestLayout()
                                }
                            }
                            card.addView(toggle)
                        }
                    } else if (detail == null) {
                        card.addView(
                            LiquidGlass.text(
                                context,
                                "正在加载社团介绍…",
                                13f,
                                LiquidGlass.textSecondary(context),
                            ).apply { setPadding(0, LiquidGlass.dp(context, 10), 0, 0) },
                        )
                    } else {
                        card.addView(
                            LiquidGlass.text(
                                context,
                                "暂无社团介绍",
                                13f,
                                LiquidGlass.textSecondary(context),
                            ).apply { setPadding(0, LiquidGlass.dp(context, 10), 0, 0) },
                        )
                    }
                    val contacts = detail?.let { parseContacts(it) }.orEmpty()
                    if (contacts.isNotEmpty()) {
                        val contactBox = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(0, LiquidGlass.dp(context, 8), 0, 0)
                        }
                        contacts.forEach { rawContact ->
                            val (label, value) = splitContact(rawContact)
                            val chip = LiquidGlass.badge(
                                context,
                                if (value.isNotBlank() && value != rawContact) "$label $value" else rawContact,
                                accentBlue,
                            ).apply {
                                textSize = 13f
                                setOnClickListener {
                                    LiquidGlass.copyText(context, "QQ群号", value.ifBlank { rawContact })
                                }
                            }
                            contactBox.addView(
                                chip,
                                LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                ).apply { topMargin = LiquidGlass.dp(context, 4) },
                            )
                        }
                        card.addView(contactBox)
                    }
                    holder.addView(card)
                }
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    private fun buildWidget(context: Context): View =
        LiquidGlass.unifiedWidget(
            context = context,
            title = "校园事务",
            value = "请假 · 报修",
            subtitle = "指南 · 百团",
            accentColor = accentRose,
            valueColor = LiquidGlass.readableAccent(context, accentRose),
        )

    companion object {
        private const val KEY_CACHE_GUIDES = "cache_guides"
        private const val KEY_CACHE_CLUBS = "cache_clubs"
    }
}
