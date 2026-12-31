package com.openschedule.plugin.hzau.shared

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.openschedule.plugin.sdk.PluginHost

/**
 * Apple Liquid Glass (液态玻璃) Android 原生视图工具集。
 *
 * 高对比度双层磨砂玻璃基底 + 左上高光折射渐变 + 暗色自动提亮强调色，
 * 兼容深浅色主题与各类自定义壁纸。
 */
object LiquidGlass {

    val mainHandler = Handler(Looper.getMainLooper())

    fun isDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun dpF(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density

    fun textPrimary(context: Context): Int =
        if (isDark(context)) Color.parseColor("#F5F7FA") else Color.parseColor("#1D1D1F")

    fun textSecondary(context: Context): Int =
        if (isDark(context)) Color.parseColor("#CBD5E1") else Color.parseColor("#475569")

    fun textMuted(context: Context): Int =
        if (isDark(context)) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")

    fun dividerColor(context: Context): Int =
        if (isDark(context)) Color.parseColor("#2AFFFFFF") else Color.parseColor("#180F172A")

    /** 暗色模式下自动将强调色提亮为高可读亮色，避免在深色磨砂底上发暗。 */
    fun readableAccent(context: Context, accentColor: Int): Int {
        if (!isDark(context)) return accentColor
        val hsv = FloatArray(3)
        Color.colorToHSV(accentColor, hsv)
        hsv[1] = (hsv[1] * 0.72f).coerceAtLeast(0.45f)
        hsv[2] = hsv[2].coerceAtLeast(0.95f)
        return Color.HSVToColor(hsv)
    }

    /** 为原生 Android 视图添加 Material 水波纹反馈。 */
    fun rippleWrap(
        context: Context,
        contentDrawable: Drawable,
        rippleColor: Int? = null,
    ): Drawable {
        val color = rippleColor ?: if (isDark(context)) {
            Color.parseColor("#33FFFFFF")
        } else {
            Color.parseColor("#240F172A")
        }
        return RippleDrawable(ColorStateList.valueOf(color), contentDrawable, contentDrawable)
    }

    /**
     * 高辨识度亚克力（Acrylic）背景：
     * 1. 高不透明度磨砂亚克力基底，在绿色/深色/花色壁纸上文字与矩阵清晰锐利；
     * 2. 克制的色调叠加（避免把壁纸绿或暗色渗进文字区）；
     * 3. 1dp 亚克力高光描边 + 柔和顶部光泽。
     */
    fun glassBackground(
        context: Context,
        radiusDp: Float = 16f,
        tintColor: Int? = null,
    ): Drawable {
        val dark = isDark(context)
        val radius = dpF(context, radiusDp)
        val strokePx = dp(context, 1).coerceAtLeast(1)

        val baseTop = if (dark) Color.parseColor("#F0171B24") else Color.parseColor("#F5FFFFFF")
        val baseBottom = if (dark) Color.parseColor("#EB131720") else Color.parseColor("#EFF3F7FC")
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(baseTop, baseBottom)).apply {
            cornerRadius = radius
            val defaultStroke = if (dark) Color.parseColor("#42FFFFFF") else Color.parseColor("#38475569")
            setStroke(strokePx, defaultStroke)
        }

        val layers = mutableListOf<Drawable>(base)
        if (tintColor != null) {
            val r = Color.red(tintColor)
            val g = Color.green(tintColor)
            val b = Color.blue(tintColor)
            val tintLayer = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(if (dark) 28 else 18, r, g, b),
                    Color.argb(if (dark) 10 else 6, r, g, b),
                ),
            ).apply {
                cornerRadius = radius
                setStroke(strokePx, Color.argb(if (dark) 115 else 75, r, g, b))
            }
            layers += tintLayer
        }

        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                if (dark) Color.parseColor("#12FFFFFF") else Color.parseColor("#2AFFFFFF"),
                Color.TRANSPARENT,
            ),
        ).apply {
            cornerRadius = radius
        }
        layers += sheen
        return LayerDrawable(layers.toTypedArray())
    }

    /** 统一交给宿主 LiquidGlassSurface 绘制外框，内部保持透明以免双重边框割裂感。 */
    fun widgetBackground(context: Context, tintColor: Int? = null): Drawable =
        GradientDrawable().apply { setColor(Color.TRANSPARENT) }

    /** 安卓 Material 3 按钮/筛选标签背景。 */
    fun pillBackground(
        context: Context,
        selected: Boolean,
        accentColor: Int,
        radiusDp: Float = 10f,
    ): Drawable {
        val dark = isDark(context)
        val radius = dpF(context, radiusDp)
        val strokePx = dp(context, 1).coerceAtLeast(1)
        val r = Color.red(accentColor)
        val g = Color.green(accentColor)
        val b = Color.blue(accentColor)
        return if (selected) {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(245, r, g, b),
                    Color.argb(228, (r * 0.88f).toInt(), (g * 0.88f).toInt(), (b * 0.94f).toInt()),
                ),
            ).apply {
                cornerRadius = radius
                setStroke(strokePx, Color.argb(95, 255, 255, 255))
            }
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    if (dark) Color.parseColor("#E0232834") else Color.parseColor("#F0F4F7FC"),
                    if (dark) Color.parseColor("#DA1B1F2A") else Color.parseColor("#E8EAEFF6"),
                ),
            ).apply {
                cornerRadius = radius
                setStroke(
                    strokePx,
                    if (dark) Color.parseColor("#38FFFFFF") else Color.parseColor("#3864748B"),
                )
            }
        }
    }

    fun attachSpringPress(view: View) {
        view.isClickable = true
        view.isFocusable = true
    }

    fun pageRoot(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(context, 2), 0, dp(context, 16))
    }

    fun card(
        context: Context,
        tintColor: Int? = null,
        radiusDp: Float = 16f,
        padH: Int = 16,
        padV: Int = 14,
        bottomMarginDp: Int = 12,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = glassBackground(context, radiusDp, tintColor)
        elevation = dpF(context, if (tintColor != null) 4f else 3f)
        setPadding(dp(context, padH), dp(context, padV), dp(context, padH), dp(context, padV))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(context, bottomMarginDp)
        }
    }

    fun widgetCard(
        context: Context,
        accentColor: Int,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
    }

    /**
     * 与首页原生内置组件（今日课程/热水/GPA）完全统一的外观结构：
     * 顶部：彩色圆点 + 标题；中间弹性留白；底部：大号关键数值 + 副行状态。
     */
    fun unifiedWidget(
        context: Context,
        title: String,
        value: String,
        subtitle: String = "",
        accentColor: Int,
        valueColor: Int? = null,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))

        val fg = readableAccent(context, accentColor)
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotSize = dp(context, 8)
        topRow.addView(
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(fg)
                }
            },
        )
        topRow.addView(
            text(context, title, 13.5f, textPrimary(context), bold = true, maxLines = 1).apply {
                setPadding(dp(context, 6), 0, 0, 0)
            },
        )
        addView(topRow)

        addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) })

        addView(
            text(
                context,
                value,
                21f,
                valueColor ?: textPrimary(context),
                bold = true,
                maxLines = 1,
            ),
        )
        if (subtitle.isNotBlank()) {
            addView(
                text(context, subtitle, 12f, textSecondary(context), maxLines = 1).apply {
                    setPadding(0, dp(context, 2), 0, 0)
                },
            )
        }
    }

    fun text(
        context: Context,
        value: String,
        sizeSp: Float,
        color: Int? = null,
        bold: Boolean = false,
        maxLines: Int = Int.MAX_VALUE,
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color ?: textPrimary(context))
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        if (maxLines != Int.MAX_VALUE) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }
        setLineSpacing(dpF(context, 2.5f), 1f)
    }

    fun sectionTitle(context: Context, title: String): TextView =
        text(context, title, 12.5f, textPrimary(context), bold = true).apply {
            val dark = isDark(context)
            background = GradientDrawable().apply {
                cornerRadius = dpF(context, 8f)
                setColor(if (dark) Color.parseColor("#DB171B24") else Color.parseColor("#EBFFFFFF"))
                setStroke(
                    dp(context, 1).coerceAtLeast(1),
                    if (dark) Color.parseColor("#32FFFFFF") else Color.parseColor("#30475569"),
                )
            }
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(context, 6)
                bottomMargin = dp(context, 8)
            }
        }

    fun badge(
        context: Context,
        label: String,
        accentColor: Int,
    ): TextView {
        val fg = readableAccent(context, accentColor)
        val dark = isDark(context)
        val r = Color.red(fg)
        val g = Color.green(fg)
        val b = Color.blue(fg)
        return TextView(context).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(fg)
            background = GradientDrawable().apply {
                cornerRadius = dpF(context, 8f)
                setColor(Color.argb(if (dark) 56 else 30, r, g, b))
                setStroke(dp(context, 1).coerceAtLeast(1), Color.argb(if (dark) 125 else 75, r, g, b))
            }
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
        }
    }

    fun pillButton(
        context: Context,
        label: String,
        accentColor: Int,
        primary: Boolean = true,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        text = label
        textSize = 13.5f
        gravity = Gravity.CENTER
        minHeight = dp(context, 42)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(if (primary) Color.WHITE else textPrimary(context))
        val baseBg = pillBackground(context, selected = primary, accentColor = accentColor, radiusDp = 12f)
        background = rippleWrap(context, baseBg, if (primary) Color.parseColor("#44FFFFFF") else null)
        setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
        attachSpringPress(this)
        setOnClickListener { onClick() }
    }

    fun chipRow(
        context: Context,
        items: List<String>,
        selectedIndex: Int,
        accentColor: Int,
        onSelect: (Int) -> Unit,
    ): HorizontalScrollView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 2), 0, dp(context, 6))
        }
        items.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            val chip = TextView(context).apply {
                text = label
                textSize = 12.5f
                typeface = Typeface.create(
                    Typeface.DEFAULT,
                    if (selected) Typeface.BOLD else Typeface.NORMAL,
                )
                setTextColor(if (selected) Color.WHITE else textPrimary(context))
                val baseBg = pillBackground(context, selected = selected, accentColor = accentColor, radiusDp = 10f)
                background = rippleWrap(context, baseBg, if (selected) Color.parseColor("#44FFFFFF") else null)
                setPadding(dp(context, 13), dp(context, 7), dp(context, 13), dp(context, 7))
                attachSpringPress(this)
                setOnClickListener { onSelect(idx) }
            }
            row.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginEnd = dp(context, 8)
                },
            )
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    /** 原生液态玻璃下拉框（适配楼栋/楼层/房间等大量选项选择）。 */
    fun dropdown(
        context: Context,
        items: List<String>,
        selectedIndex: Int,
        onSelected: (Int) -> Unit,
    ): View {
        val box = FrameLayout(context).apply {
            background = glassBackground(context, radiusDp = 14f)
            setPadding(dp(context, 6), dp(context, 2), dp(context, 6), dp(context, 2))
        }
        val safeItems = items.ifEmpty { listOf("暂无可选项") }
        val spinner = Spinner(context, Spinner.MODE_DROPDOWN)
        val dark = isDark(context)
        val adapter = object : ArrayAdapter<String>(
            context,
            android.R.layout.simple_spinner_item,
            safeItems,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = super.getView(position, convertView, parent) as TextView
                tv.setTextColor(textPrimary(context))
                tv.textSize = 14f
                tv.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = super.getDropDownView(position, convertView, parent) as TextView
                tv.setTextColor(if (dark) Color.parseColor("#F5F7FA") else Color.parseColor("#1D1D1F"))
                tv.setBackgroundColor(if (dark) Color.parseColor("#1E2430") else Color.WHITE)
                tv.textSize = 14f
                tv.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                return tv
            }
        }
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        val clamped = selectedIndex.coerceIn(0, safeItems.lastIndex)
        spinner.setSelection(clamped, false)
        var initialized = false
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (!initialized) {
                    initialized = true
                    return
                }
                if (items.isNotEmpty() && pos in items.indices) {
                    onSelected(pos)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        box.addView(
            spinner,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        return box
    }

    fun input(
        context: Context,
        hint: String,
        initial: String = "",
        password: Boolean = false,
    ): EditText = EditText(context).apply {
        this.hint = hint
        setText(initial)
        textSize = 14f
        setTextColor(textPrimary(context))
        setHintTextColor(textMuted(context))
        background = glassBackground(context, radiusDp = 14f)
        setPadding(dp(context, 13), dp(context, 10), dp(context, 13), dp(context, 10))
        if (password) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            isSingleLine = true
        }
    }

    fun metricGrid(
        context: Context,
        metrics: List<Triple<String, String, Int>>,
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        metrics.forEachIndexed { idx, (label, value, rawColor) ->
            val color = readableAccent(context, rawColor)
            val dark = isDark(context)
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dpF(context, 12f)
                    setColor(if (dark) Color.parseColor("#FF222836") else Color.parseColor("#FFEBF0F7"))
                    setStroke(
                        dp(context, 1).coerceAtLeast(1),
                        Color.argb(if (dark) 115 else 80, Color.red(rawColor), Color.green(rawColor), Color.blue(rawColor)),
                    )
                }
                setPadding(dp(context, 11), dp(context, 10), dp(context, 11), dp(context, 10))
            }
            tile.addView(text(context, label, 11.5f, textSecondary(context), maxLines = 1))
            tile.addView(
                text(context, value, 18f, color, bold = true, maxLines = 1).apply {
                    setPadding(0, dp(context, 3), 0, 0)
                },
            )
            row.addView(
                tile,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(context, 8)
                },
            )
        }
        return row
    }

    fun progressBar(
        context: Context,
        progress: Float,
        accentColor: Int,
    ): View {
        val clamped = progress.coerceIn(0f, 1f)
        val heightPx = dp(context, 10)
        val track = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx,
            )
            background = GradientDrawable().apply {
                cornerRadius = heightPx / 2f
                setColor(if (isDark(context)) Color.parseColor("#32FFFFFF") else Color.parseColor("#1E0F172A"))
            }
        }
        val fg = readableAccent(context, accentColor)
        val fill = View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(accentColor, fg),
            ).apply {
                cornerRadius = heightPx / 2f
            }
        }
        track.addView(fill, FrameLayout.LayoutParams(0, heightPx))
        track.post {
            val w = (track.width * clamped).toInt().coerceAtLeast(if (clamped > 0f) heightPx else 0)
            fill.layoutParams = FrameLayout.LayoutParams(w, heightPx)
        }
        return track
    }

    fun divider(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(context, 1).coerceAtLeast(1),
        ).apply {
            topMargin = dp(context, 8)
            bottomMargin = dp(context, 8)
        }
        setBackgroundColor(dividerColor(context))
    }

    fun spacer(context: Context, dpHeight: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(context, dpHeight),
        )
    }

    /** 跳转至宿主「设置」统一登录（不在插件内放登录框）。 */
    fun openSettingsLogin(context: Context, host: PluginHost?) {
        host?.emit("host.open_settings", "{}")
        Toast.makeText(context, "请在设置登录华农统一账号", Toast.LENGTH_SHORT).show()
    }

    /** 未登录统一账号提示卡（带一键跳转设置按钮，无多余文字）。 */
    fun accountMissingCard(
        context: Context,
        accentColor: Int,
        host: PluginHost? = null,
    ): LinearLayout {
        val c = card(context, tintColor = accentColor)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            text(context, "需登录校园账号", 14.5f, readableAccent(context, accentColor), bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (host != null) {
            row.addView(
                pillButton(context, "前往设置登录", accentColor) {
                    openSettingsLogin(context, host)
                },
            )
        }
        c.addView(row)
        return c
    }

    /** 富文本 HTML + 图片展示器（用于生活指南等含图内容）。仅用于独立窗口，禁止固定高度嵌进可滚动页面。 */
    fun richHtmlView(
        context: Context,
        rawHtml: String,
        baseUrl: String = "https://lion.hzau.edu.cn/",
        heightDp: Int = 440,
    ): WebView {
        return buildRichHtmlWebView(context, rawHtml, baseUrl).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, heightDp),
            )
        }
    }

    private fun buildRichHtmlWebView(
        context: Context,
        rawHtml: String,
        baseUrl: String,
    ): WebView {
        val dark = isDark(context)
        val bgHex = if (dark) "#171B24" else "#F8FAFD"
        val fgHex = if (dark) "#F1F5F9" else "#1D1D1F"
        val linkHex = if (dark) "#60A5FA" else "#1F5EFF"
        val htmlDoc = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <style>
                * { box-sizing: border-box; }
                body { background: $bgHex; color: $fgHex; font-size: 14.5px; line-height: 1.65; margin: 0; padding: 6px 4px; word-break: break-word; }
                img { max-width: 100% !important; height: auto !important; border-radius: 10px; display: block; margin: 10px 0; }
                a { color: $linkHex; }
                table { width: 100% !important; border-collapse: collapse; margin: 8px 0; font-size: 13px; }
                th, td { border: 1px solid rgba(148,163,184,0.35); padding: 6px; text-align: left; }
              </style>
            </head>
            <body>$rawHtml</body>
            </html>
        """.trimIndent()
        return WebView(context).apply {
            setBackgroundColor(Color.parseColor(bgHex))
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.blockNetworkImage = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadDataWithBaseURL(baseUrl, htmlDoc, "text/html", "UTF-8", null)
        }
    }

    /**
     * 全屏富文本阅读窗。
     * 不要在宿主 verticalScroll 页面里固定高度嵌 WebView：WebView 会吃掉纵向手势，外层页面就滑不动了。
     */
    fun showRichHtmlDialog(
        context: Context,
        title: String,
        rawHtml: String,
        baseUrl: String = "https://lion.hzau.edu.cn/",
    ) {
        openFullScreenWebDialog(
            context = context,
            title = title,
            web = buildRichHtmlWebView(context, rawHtml, baseUrl),
            browserUrl = null,
        )
    }

    /** 全屏内嵌官方网页窗（取代固定高度嵌在页面卡片里的 WebView）。自动注入 Cookie。 */
    fun showEmbeddedWebDialog(
        context: Context,
        title: String,
        url: String,
        cookiesByDomain: Map<String, List<String>> = emptyMap(),
        browserUrl: String? = url,
    ) {
        openFullScreenWebDialog(
            context = context,
            title = title,
            web = buildEmbeddedWebView(context, url, cookiesByDomain),
            browserUrl = browserUrl,
        )
    }

    /**
     * 全屏内嵌学校官方网页，自动复用「设置」里已保存的校园账号：
     * 先注入 CAS TGC 免密直达；TGC 失效跳到统一认证页时，自动填学号密码并提交；
     * 登录成功后把新的 TGC 回写给宿主，其他卡片也能继续免密。
     */
    fun showCasWebDialog(
        context: Context,
        host: PluginHost?,
        title: String,
        url: String,
        cookiesByDomain: Map<String, List<String>> = emptyMap(),
        browserUrl: String? = url,
    ) {
        val username = host?.getString("campus.username", "").orEmpty()
        val password = host?.getString("campus.password", "").orEmpty()
        val casTgc = host?.getString("campus.cas_tgc", "").orEmpty()
        openFullScreenWebDialog(
            context = context,
            title = title,
            web = buildEmbeddedWebView(
                context = context,
                url = url,
                cookiesByDomain = cookiesByDomain,
                username = username,
                password = password,
                casTgc = casTgc,
                onCasTgc = { fresh -> if (fresh.isNotBlank()) host?.putString("campus.cas_tgc", fresh) },
            ),
            browserUrl = browserUrl,
        )
    }

    private fun openFullScreenWebDialog(
        context: Context,
        title: String,
        web: WebView,
        browserUrl: String?,
    ) {
        val dark = isDark(context)
        val bg = if (dark) Color.parseColor("#12151C") else Color.WHITE
        var dialogRef: Dialog? = null
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(context, 18), dp(context, 8), dp(context, 8), dp(context, 8))
        }
        bar.addView(
            text(context, title.ifBlank { "详情" }, 18f, textPrimary(context), bold = true, maxLines = 1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val actionColor = readableAccent(context, Color.parseColor("#0071E3"))
        bar.addView(
            text(context, "关闭浏览器", 14.5f, actionColor, bold = true).apply {
                setPadding(dp(context, 10), dp(context, 8), dp(context, 6), dp(context, 8))
                setOnClickListener { dialogRef?.dismiss() }
            },
        )
        root.addView(
            bar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            web,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        // 全屏沉浸：背景与标题栏铺到状态栏后面，去掉系统灰色/黑色遮条；WebView 撑满剩余全屏区域。
        root.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
                )
                top = bars.top
                bottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
            }
            bar.setPadding(dp(context, 18), dp(context, 8) + top, dp(context, 8), dp(context, 8))
            v.setPadding(0, 0, 0, bottom)
            insets
        }
        val dialog = Dialog(context, android.R.style.Theme_NoTitleBar_Fullscreen).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(false)
            setContentView(root)
            setOnDismissListener { runCatching { web.destroy() } }
        }
        dialogRef = dialog
        dialog.show()
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(bg))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = bg
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setDecorFitsSystemWindows(false)
                insetsController?.setSystemBarsAppearance(
                    if (dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                )
            } else {
                @Suppress("DEPRECATION")
                decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    (if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
            }
        }
        root.requestApplyInsets()
    }

    /** 安全持久化（避免超过宿主 PluginDataStore 16 KB 单值限制引发异常）。 */
    fun safePut(host: PluginHost?, key: String, value: String) {
        if (host == null || value.length > 15_000) return
        runCatching { host.putString(key, value) }
    }

    /** 应用内嵌入式官方 WebView，自动注入 CAS Cookie 并拦截支付宝/微信/企微调起链接。 */
    @SuppressLint("SetJavaScriptEnabled")
    fun embeddedWebView(
        context: Context,
        url: String,
        cookiesByDomain: Map<String, List<String>> = emptyMap(),
        heightDp: Int = 460,
    ): WebView {
        return buildEmbeddedWebView(context, url, cookiesByDomain).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, heightDp),
            )
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildEmbeddedWebView(
        context: Context,
        url: String,
        cookiesByDomain: Map<String, List<String>>,
        username: String = "",
        password: String = "",
        casTgc: String = "",
        onCasTgc: (String) -> Unit = {},
    ): WebView {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        injectCasCookie(cm, casTgc)
        cookiesByDomain.forEach { (domain, cookieList) ->
            cookieList.forEach { cookie ->
                cm.setCookie(domain, cookie)
            }
        }
        cm.flush()

        return WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setGeolocationEnabled(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?,
                ) {
                    callback?.invoke(origin, true, false)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val target = request?.url?.toString().orEmpty()
                    if (target.isNotBlank() && !target.startsWith("http://") && !target.startsWith("https://")) {
                        openUrl(context, target)
                        return true
                    }
                    return false
                }

                override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                    val liveTgc = readCasTgc(cm)
                    if (liveTgc.isNotBlank()) onCasTgc(liveTgc)
                    val uri = Uri.parse(finishedUrl.orEmpty())
                    val isHzau = uri.host.orEmpty().endsWith("hzau.edu.cn")
                    val isCasLogin = isHzau && uri.path.orEmpty().contains("/cas/login")
                    if (isCasLogin && username.isNotBlank() && password.isNotBlank()) {
                        view?.evaluateJavascript(casAutofillScript(username, password), null)
                    }
                    if (uri.host.orEmpty().equals("sdgl.hzau.edu.cn", ignoreCase = true)) {
                        view?.evaluateJavascript(SDGL_ROOM_MEMORY_JS, null)
                    }
                }
            }
            loadUrl(url)
        }
    }

    fun copyText(context: Context, label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "已复制 $label", Toast.LENGTH_SHORT).show()
    }

    fun openUrl(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            copyText(context, "链接", url)
        }
    }

    fun <T> runAsync(
        work: () -> T,
        onSuccess: (T) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        Thread {
            try {
                val res = work()
                mainHandler.post { onSuccess(res) }
            } catch (t: Throwable) {
                mainHandler.post { onError(t) }
            }
        }.start()
    }
}

/**
 * 宿舍电控官方移动页每次打开都把房间重置成 roomList[0]（“账户房产”列表第一间），
 * 用户手选荟9栋并缴费后，下次进来又变回默认房间。
 * 这里在 WebView 里记住用户最后一次确认的房间：拦截 myRoom 组件的 selectconfirm 写入 localStorage，
 * 下次页面加载后找到同一个 Vue 组件，直接把 NowRoom 恢复成已记住的房间并重新拉取该房间余额。
 */
private const val SDGL_ROOM_MEMORY_JS = """
(function() {
  if (window.__xiaouRoomMemoryTimer) return;
  var KEY = 'xiaou_sdgl_selected_room_v1';
  function readSaved() {
    try {
      var raw = localStorage.getItem(KEY);
      if (!raw) return null;
      var obj = JSON.parse(raw);
      return obj && obj.value ? obj : null;
    } catch (e) { return null; }
  }
  function findRoomVm() {
    var seeds = [];
    var app = document.querySelector('#app');
    if (app && app.__vue__) seeds.push(app.__vue__);
    if (!seeds.length) {
      var nodes = document.querySelectorAll('uni-app, uni-page, uni-page-body, .myRoom, .zhanghu');
      for (var i = 0; i < nodes.length; i++) {
        if (nodes[i].__vue__) { seeds.push(nodes[i].__vue__); break; }
      }
    }
    if (!seeds.length && document.body) {
      var all = document.body.getElementsByTagName('*');
      for (var j = 0; j < all.length; j++) {
        if (all[j].__vue__) { seeds.push(all[j].__vue__); break; }
      }
    }
    var seen = [];
    function walk(vm, depth) {
      if (!vm || depth > 32) return null;
      for (var s = 0; s < seen.length; s++) if (seen[s] === vm) return null;
      seen.push(vm);
      if (vm.roomList && vm.NowRoom && typeof vm.selectconfirm === 'function') return vm;
      var kids = vm['${'$'}children'] || [];
      for (var k = 0; k < kids.length; k++) {
        var hit = walk(kids[k], depth + 1);
        if (hit) return hit;
      }
      return null;
    }
    for (var r = 0; r < seeds.length; r++) {
      var found = walk(seeds[r], 0);
      if (found) return found;
    }
    return null;
  }
  function hook(vm) {
    if (vm.__xiaouRoomHooked) return;
    var orig = vm.selectconfirm;
    if (typeof orig !== 'function') return;
    vm.__xiaouRoomHooked = true;
    vm.selectconfirm = function(list) {
      try {
        var picked = list && list[0];
        if (picked && picked.value !== undefined && picked.value !== null && String(picked.value) !== '') {
          localStorage.setItem(KEY, JSON.stringify({label: picked.label || '', value: String(picked.value)}));
        }
      } catch (e) {}
      return orig.apply(this, arguments);
    };
  }
  function restore(vm) {
    var list = vm.roomList;
    if (!list || !list.length) return;
    var saved = readSaved();
    if (!saved) return;
    var hit = null;
    for (var i = 0; i < list.length; i++) {
      if (String(list[i].roomId) === String(saved.value)) { hit = list[i]; break; }
    }
    if (!hit && saved.label) {
      for (var j = 0; j < list.length; j++) {
        if (String(list[j].accountAddress || '') === String(saved.label)) { hit = list[j]; break; }
      }
    }
    if (!hit) return;
    if (vm.NowRoom && String(vm.NowRoom.value) === String(hit.roomId)) return;
    try {
      vm.selectconfirm([{label: hit.accountAddress || saved.label || '', value: hit.roomId}]);
    } catch (e) {}
  }
  function tick() {
    var vm = findRoomVm();
    if (!vm) return;
    hook(vm);
    restore(vm);
  }
  window.__xiaouRoomMemoryTimer = window.setInterval(tick, 300);
  tick();
})();
"""

private const val CAS_COOKIE_URL = "https://cas-paas.hzau.edu.cn/cas/"
private const val CAS_COOKIE_FALLBACK_URL = "https://cas-paas.hzau.edu.cn/"

/** 与宿主 CampusBrowser 保持同一套 CAS 免密逻辑：注入 TGC，失效时自动填学号密码。 */
private fun injectCasCookie(cookieManager: CookieManager, tgc: String) {
    cookieManager.setCookie(CAS_COOKIE_FALLBACK_URL, "TGC=; Path=/; Max-Age=0")
    cookieManager.setCookie(CAS_COOKIE_URL, "TGC=; Path=/cas/; Max-Age=0")
    if (tgc.isNotBlank()) {
        cookieManager.setCookie(CAS_COOKIE_URL, "TGC=$tgc; Path=/cas")
    }
    cookieManager.flush()
}

private fun readCasTgc(cookieManager: CookieManager): String {
    val all = cookieManager.getCookie(CAS_COOKIE_URL).orEmpty()
    return Regex("(?:^|;\\s*)TGC=([^;]+)").find(all)?.groupValues?.getOrNull(1).orEmpty()
}

/**
 * 华农统一认证页是 Vue 微前端渲染：输入框异步出现，提交入口是页面自带的 _passwordLogin()。
 * 这里用原生 value setter + input/change 事件写值，等微前端就绪后调用 _passwordLogin() 并短时重试。
 */
private fun casAutofillScript(username: String, password: String): String {
    val userLit = org.json.JSONObject.quote(username)
    val passLit = org.json.JSONObject.quote(password)
    return """
(function() {
  var USER = $userLit;
  var PASS = $passLit;
  var attempts = 0;
  function visible(el) {
    if (!el) return false;
    var rect = el.getBoundingClientRect();
    if (rect.width < 2 || rect.height < 2) return false;
    var style = window.getComputedStyle(el);
    return style.display !== 'none' && style.visibility !== 'hidden' && style.opacity !== '0';
  }
  function setValue(el, value) {
    var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) { desc.set.call(el, value); } else { el.value = value; }
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  function findFields() {
    var inputs = document.querySelectorAll('input');
    var user = null, pass = null, fallback = null;
    for (var i = 0; i < inputs.length; i++) {
      var el = inputs[i];
      if (!visible(el) || el.disabled || el.readOnly) continue;
      var type = (el.getAttribute('type') || el.type || 'text').toLowerCase();
      if (type === 'password') { if (!pass) pass = el; continue; }
      if (type === 'hidden' || type === 'checkbox' || type === 'radio' || type === 'submit' || type === 'button' || type === 'file' || type === 'image') continue;
      if (!fallback) fallback = el;
      var hint = [el.placeholder, el.name, el.id, el.autocomplete, el.getAttribute('aria-label')].join(' ');
      if (/学号|工号|账号|帐号|用户名|统一身份|username|account|netid|phone|mobile|手机|邮箱|email/i.test(hint)) { user = el; }
    }
    if (!user) user = fallback;
    return { user: user, pass: pass };
  }
  function submitHidden() {
    var hu = document.querySelector('#fm1 #username');
    var hp = document.querySelector('#fm1 #password');
    if (!hu || !hp) return false;
    if (hu.value !== USER) setValue(hu, USER);
    if (hp.value !== PASS) setValue(hp, PASS);
    if (window.__xiaouAutoSubmitted) return true;
    if (typeof window._passwordLogin !== 'function') return false;
    try {
      window._passwordLogin();
      window.__xiaouAutoSubmitted = true;
      return true;
    } catch (e) {
      window.__xiaouAutoSubmitted = false;
      return false;
    }
  }
  function submit() {
    if (submitHidden()) return true;
    if (window.__xiaouAutoSubmitted) return true;
    try {
      var btn = document.querySelector('button.login-btn, .login-btn, button[type="submit"], input[type="submit"]');
      if (btn && !btn.disabled) {
        btn.click();
        window.__xiaouAutoSubmitted = true;
        return true;
      }
    } catch (e) {
      window.__xiaouAutoSubmitted = false;
    }
    return false;
  }
  function tick() {
    // 最快路径：CAS 自带 #fm1 隐藏表单和 _passwordLogin() 已就绪时，填完直接提交，不等 Vue 输入框渲染完成。
    if (submitHidden()) return;
    var fields = findFields();
    var u = fields.user, p = fields.pass;
    var done = true;
    if (u) {
      if (u.value !== USER) setValue(u, USER);
      if (u.value !== USER) done = false;
    } else { done = false; }
    if (p) {
      if (p.value !== PASS) setValue(p, PASS);
      if (p.value !== PASS) done = false;
    } else { done = false; }
    if (done && submit()) return;
    attempts++;
    if (attempts < 60) window.setTimeout(tick, 100);
  }
  tick();
})();
""".trimIndent()
}
