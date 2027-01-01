package com.openschedule.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.widget.Toast
import android.os.SystemClock
import com.openschedule.R
import com.openschedule.app.newyear.FireworksAutoTrigger
import com.openschedule.app.newyear.FireworksOverlay
import com.openschedule.app.newyear.MomentShareDialog
import com.openschedule.app.newyear.MomentShareRequest
import com.openschedule.app.newyear.NewYearCards
import com.openschedule.app.newyear.NewYearShare
import com.openschedule.app.newyear.fireworksAutoTrigger
import com.openschedule.app.widget.WidgetUpdater
import com.openschedule.core.data.Announcement
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.InstalledModule
import com.openschedule.core.data.PluginModuleStore
import com.openschedule.core.data.NativePluginRuntime
import com.openschedule.yuketang.YuketangQrLoginActivity
import com.openschedule.yuketang.YuketangScreen
import com.openschedule.yuketang.YktSessionStore
import com.openschedule.core.data.PluginRuntime
import com.openschedule.core.data.SettingsStore
import com.openschedule.core.model.Course
import com.openschedule.core.model.MAX_NAV_SLOTS
import com.openschedule.core.model.NavSlot
import com.openschedule.core.model.Period
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.TimetableExamDedup
import com.openschedule.core.plugin.PluginDestination
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.abs
import kotlin.math.PI
import kotlinx.coroutines.delay
import com.openschedule.core.ui.LiquidGlassNavBar
import com.openschedule.core.ui.LiquidGlassSurface
import com.openschedule.core.ui.LiquidGlassTabBar
import com.openschedule.core.ui.LiquidNavItem
import com.openschedule.core.ui.drawLiquidGlassLensBackdrop
import com.openschedule.core.ui.drawLiquidGlassLensRim
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.LocalWallpaperActive
import com.openschedule.core.ui.CardZoomOrigins
import com.openschedule.core.ui.NativePluginView
import com.openschedule.core.ui.NativePluginWidgetView
import com.openschedule.core.ui.NavIcons
import com.openschedule.core.ui.PluginViewContent
import com.openschedule.core.ui.rememberLiquidBackdrop
import com.openschedule.core.ui.liquidBackdropSource
import com.openschedule.core.ui.liquidTailScale
import com.openschedule.core.ui.liquidFusionK
import com.openschedule.core.ui.rememberSoftShadowPaint
import com.openschedule.core.ui.drawLiquidSoftShadow
import com.openschedule.core.ui.drawFusedLiquidGlass
import com.openschedule.core.ui.LiquidLobe
import com.openschedule.core.ui.LiquidFusionStyle
import com.openschedule.core.ui.LiquidFusionRenderer
import com.openschedule.core.ui.LocalLiquidBackdrop
import com.openschedule.core.ui.LocalBrandAccent
import com.openschedule.core.ui.XiaouBlue
import com.openschedule.core.ui.XiaouInk
import com.openschedule.core.ui.XiaouLine
import com.openschedule.core.ui.ScreenHeader
import com.openschedule.core.ui.liquidGlassFill
import com.openschedule.feature.home.HomeAppEntry
import com.openschedule.feature.home.HomeScreen
import com.openschedule.feature.home.HomeShortcut
import com.openschedule.feature.home.HomeViewModel
import com.openschedule.feature.home.HomeWidgetSpec
import com.openschedule.feature.plugins.BuiltInPluginUi
import com.openschedule.feature.plugins.PluginMarketViewModel
import com.openschedule.feature.plugins.PluginsScreen
import com.openschedule.feature.plugins.PluginsViewModel
import com.openschedule.feature.settings.AnnouncementDialog
import com.openschedule.feature.settings.SettingsScreen
import com.openschedule.feature.settings.SettingsViewModel
import com.openschedule.feature.settings.UpdateState
import com.openschedule.feature.settings.UpdateSheet
import com.openschedule.feature.settings.UpdateViewModel
import com.openschedule.feature.settings.WallpaperSettingsScreen
import com.openschedule.feature.timetable.TimetableScreen
import com.openschedule.feature.timetable.TimetableSettingsScreen
import com.openschedule.feature.timetable.TimetableViewModel
import com.openschedule.plugin.hotwater.HotWaterHomeWidget
import com.openschedule.plugin.hotwater.HotWaterScreen
import com.openschedule.plugin.hotwater.HotWaterSettingsScreen
import com.openschedule.plugin.scores.ScoresHomeWidget
import com.openschedule.plugin.scores.ScoresScreen
import com.openschedule.plugin.scores.ScoresSettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AppShell(
    graph: AppGraph,
    requestedDestination: String? = null,
    requestedScreenshotPath: String? = null,
    onDestinationConsumed: () -> Unit = {},
) {
    val settings by graph.settingsStore.settings.collectAsStateWithLifecycle()
    val announcements by graph.announcementStore.announcements.collectAsStateWithLifecycle()
    val announcementReadIds by graph.announcementStore.readIds.collectAsStateWithLifecycle()
    val unreadAnnouncements = announcements.count { it.id !in announcementReadIds }
    var announcementToShow by remember { mutableStateOf<Announcement?>(null) }
    val context = LocalContext.current
    // 主动气泡只报未读公告；置顶公告会自动弹详情，弹着时不重复冒泡。
    val proactiveNotice = remember(announcements, announcementReadIds, announcementToShow) {
        if (announcementToShow != null) null
        else announcements
            .asSequence()
            .filter { it.id !in announcementReadIds }
            .sortedWith(compareByDescending<Announcement> { it.pinned }.thenByDescending { it.date })
            .firstOrNull()
            ?.let { item ->
                ProactiveNotice(
                    id = item.id,
                    title = item.title,
                    url = item.linkUrl.ifBlank { item.sourceUrl },
                )
            }
    }

    val updateViewModel = rememberedViewModel(UpdateViewModel::class.java, "update") {
        UpdateViewModel(context.applicationContext)
    }
    val autoMarketViewModel = rememberedViewModel(PluginMarketViewModel::class.java, "market_auto") {
        PluginMarketViewModel(
            context = context.applicationContext,
            moduleStore = graph.moduleStore,
            autoRefresh = false,
        )
    }
    LaunchedEffect(graph) { graph.installCampusPlugins(context.applicationContext) }
    LaunchedEffect(autoMarketViewModel) {
        autoMarketViewModel.onModulesChanged = {
            graph.nativePlugins.refresh()
            WidgetUpdater.refreshAll(context)
        }
    }
    val currentVersionCode = remember(context) { appVersionCode(context) }
    LaunchedEffect(settings.autoUpdatePlugins, currentVersionCode) {
        if (settings.autoUpdatePlugins) {
            autoMarketViewModel.autoUpgradeInstalledIfNeeded(
                currentVersionCode = currentVersionCode,
                enabled = true,
                onUpgraded = { upgraded ->
                    graph.nativePlugins.refresh()
                    WidgetUpdater.refreshAll(context)
                    Toast.makeText(
                        context,
                        "已自动更新 ${upgraded.size} 个插件",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        }
    }
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val ignoredVersion by updateViewModel.ignoredVersion.collectAsStateWithLifecycle()
    val ignoredUntil by updateViewModel.ignoredUntil.collectAsStateWithLifecycle()
    val availableUpdate = when (val state = updateState) {
        is UpdateState.Available -> state.info
        is UpdateState.DownloadFailed -> state.info
        else -> null
    }
    val showUpdateDot = availableUpdate != null &&
        (availableUpdate.forced || availableUpdate.version != ignoredVersion ||
            System.currentTimeMillis() >= ignoredUntil)
    var updateDialogDismissed by rememberSaveable(availableUpdate?.version) { mutableStateOf(false) }
    var autoUpdateDialogOpen by rememberSaveable { mutableStateOf(false) }
    var autoAnnouncementChecked by rememberSaveable { mutableStateOf(false) }
    var onboardingReplayOpen by rememberSaveable { mutableStateOf(false) }
    val showOnboarding = !settings.onboardingCompleted || onboardingReplayOpen

    LaunchedEffect(Unit) {
        graph.announcementStore.refresh(manual = false)
        updateViewModel.autoCheck()
    }
    LaunchedEffect(Unit) { graph.hotUpdates.refresh() }

    LaunchedEffect(showUpdateDot, updateDialogDismissed, showOnboarding) {
        if (!showOnboarding && showUpdateDot && !updateDialogDismissed) {
            autoUpdateDialogOpen = true
        }
    }

    // 下载在后台完成时，即使用户之前关过弹层，也要重新弹出「继续安装」，避免更新包下完却没人提示。
    LaunchedEffect(updateState, showOnboarding) {
        if (!showOnboarding && updateState is UpdateState.Ready) {
            updateDialogDismissed = false
            autoUpdateDialogOpen = true
        }
    }

    LaunchedEffect(announcements, announcementReadIds, autoUpdateDialogOpen, showOnboarding) {
        if (!showOnboarding && !autoAnnouncementChecked && !autoUpdateDialogOpen && announcementToShow == null) {
            val unreadPinned = announcements.firstOrNull { it.pinned && it.id !in announcementReadIds }
            if (unreadPinned != null) {
                announcementToShow = unreadPinned
            }
            if (announcements.isNotEmpty()) {
                autoAnnouncementChecked = true
            }
        }
    }

    var selectedId by rememberSaveable { mutableStateOf("timetable") }
    var pluginSettingsId by rememberSaveable { mutableStateOf<String?>(null) }
    var wallpaperOpen by rememberSaveable { mutableStateOf(false) }
    var openModuleId by rememberSaveable { mutableStateOf<String?>(null) }
    var openNativeId by rememberSaveable { mutableStateOf<String?>(null) }
    var nativeInitialScreen by rememberSaveable { mutableStateOf<String?>(null) }

    // ── 跨年烟花：不设手动入口；19:00–01:00 打开 App 自动触发，最多两次（晚间一次 + 23:55–00:05 零点窗口一次） ──
    val newYearFireworksPrefs = remember(context) { context.getSharedPreferences("xiaou_newyear", Context.MODE_PRIVATE) }
    var autoFireworksTick by remember { mutableStateOf(0) }
    var autoFireworksVisible by remember { mutableStateOf(false) }
    var fireworksShareRequest by remember { mutableStateOf<MomentShareRequest?>(null) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        val trigger = fireworksAutoTrigger(
            now = LocalDateTime.now(),
            eveningDone = newYearFireworksPrefs.getBoolean("auto_fireworks_evening_done", false),
            midnightDone = newYearFireworksPrefs.getBoolean("auto_fireworks_midnight_done", false),
        )
        if (trigger != null) {
            newYearFireworksPrefs.edit().apply {
                when (trigger) {
                    FireworksAutoTrigger.EVENING -> putBoolean("auto_fireworks_evening_done", true)
                    FireworksAutoTrigger.MIDNIGHT -> putBoolean("auto_fireworks_midnight_done", true)
                }
            }.apply()
            autoFireworksTick += 1
            autoFireworksVisible = true
        }
        onPauseOrDispose {}
    }

    LaunchedEffect(requestedDestination) {
        val target = requestedDestination?.trim().orEmpty()
        if (target.isNotBlank() && target !in setOf("assistant", "todos")) {
            if (selectedId != target) CardZoomOrigins.requestDirectSwitch()
            selectedId = target
            pluginSettingsId = null
            wallpaperOpen = false
            openModuleId = null
            openNativeId = null
            nativeInitialScreen = null
            onDestinationConsumed()
        }
    }

    // Host event bridge: register cleanly per composition lifecycle so Activity recreation never duplicates handlers.
    DisposableEffect(graph.nativePlugins, context) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val bridgeScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate,
        )
        val pendingAddOutcomes = mutableListOf<AddCourseOutcome>()
        var activeToast: Toast? = null
        var syncingExams = false
        val flushAddToast = Runnable {
            val batch = pendingAddOutcomes.toList()
            pendingAddOutcomes.clear()
            if (batch.isEmpty()) return@Runnable
            val message = if (batch.size == 1) {
                batch.first().message
            } else {
                val added = batch.count { it.action == TimetableExamDedup.Action.ADDED }
                val updated = batch.count { it.action == TimetableExamDedup.Action.UPDATED }
                val skipped = batch.count { it.action == TimetableExamDedup.Action.DUPLICATE }
                buildList {
                    if (added > 0) add("已加入 $added 项")
                    if (updated > 0) add("已更新 $updated 项")
                    if (skipped > 0) add("${skipped} 项已在课表中未重复添加")
                }.joinToString("，").ifBlank { batch.last().message }
            }
            activeToast?.cancel()
            activeToast = Toast.makeText(context, message, Toast.LENGTH_SHORT).also { it.show() }
        }

        val disposers = listOf(
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_ADD_COURSE) { payloadJson ->
                val outcome = addCourseFromPlugin(payloadJson, graph.timetableStore)
                mainHandler.post {
                    pendingAddOutcomes += outcome
                    mainHandler.removeCallbacks(flushAddToast)
                    mainHandler.postDelayed(flushAddToast, 90L)
                }
                if (outcome.action == TimetableExamDedup.Action.ADDED ||
                    outcome.action == TimetableExamDedup.Action.UPDATED
                ) {
                    WidgetUpdater.refreshAll(context)
                }
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_MERGE_CALENDAR) { payloadJson ->
                val result = mergeCalendarIntoTimetable(payloadJson, graph.timetableStore)
                activeToast?.cancel()
                activeToast = Toast.makeText(context, result, Toast.LENGTH_LONG).also { it.show() }
                WidgetUpdater.refreshAll(context)
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_OPEN_SETTINGS) {
                val stayingOnSettings = selectedId == "settings" && pluginSettingsId == null &&
                    !wallpaperOpen && openModuleId == null && openNativeId == null
                if (!stayingOnSettings) CardZoomOrigins.requestDirectSwitch()
                openNativeId = null
                nativeInitialScreen = null
                openModuleId = null
                pluginSettingsId = null
                wallpaperOpen = false
                selectedId = "settings"
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_SYNC_EXAMS) {
                if (syncingExams) return@onPluginEvent
                syncingExams = true
                bridgeScope.launch {
                    try {
                        val res = graph.campusAccountStore.fetchExamsFromLion()
                        res.fold(
                            onSuccess = { arrJson ->
                                val count = runCatching { org.json.JSONArray(arrJson).length() }.getOrDefault(0)
                                val added = syncExamsIntoTimetable(arrJson, graph.timetableStore)
                                graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_EXAMS_UPDATED)
                                WidgetUpdater.refreshAll(context)
                                activeToast?.cancel()
                                activeToast = Toast.makeText(
                                    context,
                                    if (count > 0) "已同步 $count 门个人考试，课表更新 $added 项" else "暂无待考科目，已同步个人考试数据",
                                    Toast.LENGTH_SHORT,
                                ).also { it.show() }
                            },
                            onFailure = { err ->
                                activeToast?.cancel()
                                activeToast = Toast.makeText(
                                    context,
                                    err.message ?: "同步个人考试失败",
                                    Toast.LENGTH_LONG,
                                ).also { it.show() }
                            },
                        )
                    } finally {
                        syncingExams = false
                    }
                }
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_REMOVE_CALENDAR) { payloadJson ->
                val result = removeCalendarFromTimetable(payloadJson, graph.timetableStore)
                activeToast?.cancel()
                activeToast = Toast.makeText(context, result, Toast.LENGTH_SHORT).also { it.show() }
                WidgetUpdater.refreshAll(context)
            },
        )
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            bridgeScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            activeToast?.cancel()
            disposers.forEach { it() }
        }
    }

    LaunchedEffect(Unit) {
        graph.timetableStore.timetable.collect {
            graph.pluginRuntime.emitHostEvent("timetable.updated")
            graph.nativePlugins.emitHostEvent("timetable.updated")
            WidgetUpdater.refreshAll(context)
        }
    }

    val pluginStates by graph.pluginRuntime.states.collectAsStateWithLifecycle()
    val moduleWidgets by graph.pluginRuntime.homeWidgets.collectAsStateWithLifecycle()
    val nativePlugins by graph.nativePlugins.plugins.collectAsStateWithLifecycle()
    val moduleScreens by graph.pluginRuntime.screens.collectAsStateWithLifecycle()
    val openModuleScreen = openModuleId?.let { moduleScreens[it] }

    var yktOpen by rememberSaveable { mutableStateOf(false) }
    var enrollOpen by rememberSaveable { mutableStateOf(false) }
    val yktSessionStore = remember(context) { com.openschedule.yuketang.YktSessionStore(context) }
    // 去微信扫码返回时 Activity 可能被系统回收重建：有未完成授权或后台刚完成登录，自动回到雨课堂页。
    // 同一个 pending token 只自动拉回一次，用户按返回离开后不再每次回前台都被强行拽回雨课堂。
    var yktAutoOpenedKey by remember { mutableStateOf<String?>(null) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        val pending = yktSessionStore.pendingLogin()
        val autoKey = pending?.second ?: if (yktSessionStore.hasUnseenLogin()) "unseen" else null
        if (!yktOpen && autoKey != null && autoKey != yktAutoOpenedKey) {
            yktAutoOpenedKey = autoKey
            yktOpen = true
        }
        onPauseOrDispose {}
    }
    val openDestination: (String) -> Unit = { id ->
        yktOpen = false
        enrollOpen = false
        selectedId = id
        pluginSettingsId = null
        wallpaperOpen = false
        openModuleId = null
        openNativeId = null
        nativeInitialScreen = null
    }
    // 底部导航切 Tab：走直切，不能拿上一页的卡片起点做缩回动画。
    val switchTab: (String) -> Unit = { id ->
        val sameRootPage = selectedId == id && !yktOpen &&
            pluginSettingsId == null && !wallpaperOpen && openModuleId == null && openNativeId == null
            && !enrollOpen
        if (!sameRootPage) CardZoomOrigins.requestDirectSwitch()
        // 功能渗透率：只记大功能块的真实切换，同一个 Tab 反复点不重复计数
        if (!sameRootPage) Telemetry.feature(context, "tab_$id")
        openDestination(id)
    }

    // The original widget canvas remains in feature/home. XiaoU uses the campus directory.
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()
    val campusAccount by graph.campusAccountStore.account.collectAsStateWithLifecycle()
    val autoImportPrefs = remember(context) { context.getSharedPreferences("xiaou_auto_import", Context.MODE_PRIVATE) }
    val examSyncMutex = remember { kotlinx.coroutines.sync.Mutex() }
    val syncExamsNow: () -> Unit = {
        val acc = graph.campusAccountStore.account.value
        if (acc.isConfigured && acc.isAuthorized) {
            uiScope.launch {
                if (examSyncMutex.tryLock()) {
                    try {
                        graph.campusAccountStore.fetchExamsFromLion().onSuccess { json ->
                            val changed = syncExamsIntoTimetable(json, graph.timetableStore)
                            if (changed > 0) WidgetUpdater.refreshAll(context)
                        }
                    } finally {
                        examSyncMutex.unlock()
                    }
                }
            }
        }
    }
    val autoImportTimetable: (Boolean, Boolean) -> Unit = { force, toastOnFailure ->
        val acc = graph.campusAccountStore.account.value
        if (acc.isConfigured && acc.isAuthorized) {
            val (year, term) = CampusAccountStore.currentAcademicTerm()
            val key = "attempt_${acc.username}_${year}_$term"
            if (force || !autoImportPrefs.getBoolean(key, false)) {
                autoImportPrefs.edit().putBoolean(key, true).apply()
                uiScope.launch {
                    val result = graph.campusAccountStore.importCurrentTimetableInto(graph.timetableStore)
                    result.onSuccess { imported ->
                        Toast.makeText(context, "已自动导入课表：${imported.courses.size} 门课（含考试安排自动同步）", Toast.LENGTH_LONG).show()
                        syncExamsNow()
                    }.onFailure { err ->
                        if (toastOnFailure) {
                            Toast.makeText(context, "登录成功，但课表自动导入失败：${err.message}", Toast.LENGTH_LONG).show()
                        }
                        syncExamsNow()
                    }
                }
            } else {
                syncExamsNow()
            }
        }
    }
    LaunchedEffect(campusAccount.username, campusAccount.isAuthorized) {
        if (graph.timetableStore.active.courses.isEmpty()) autoImportTimetable(false, false) else syncExamsNow()
    }
    val campusStatus by graph.announcementStore.campusStatus.collectAsStateWithLifecycle()
    val refreshing by graph.announcementStore.refreshing.collectAsStateWithLifecycle()
    val timetable by graph.timetableStore.timetable.collectAsStateWithLifecycle()
    val scores by graph.campusAccountStore.scores.collectAsStateWithLifecycle()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, selectedId, scores.enabled, settings.disabledPlugins) {
        if (selectedId == "home" && scores.enabled && "scores" !in settings.disabledPlugins) {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                graph.campusAccountStore.checkScoreUpdates()
            }
        }
    }
    val assistant = remember { AssistantState.shared(context.applicationContext as android.app.Application) }
    var showTasks by rememberSaveable { mutableStateOf(false) }
    var campusImmersive by remember { mutableStateOf(false) }
    var profileAllSettingsOpen by remember { mutableStateOf(false) }
    var navDockRect by remember { mutableStateOf<Rect?>(null) }
    var assistantCoversDock by remember { mutableStateOf(false) }
    // 学堂首页滚动位置提升到 CardZoomHost 外层：转场时页面内容会在 displayed/behind 两个槽位间换位，
    // 留在页面里的 rememberScrollState 会被重建成 0，返回时页面回到顶部而原卡替身还飞向旧位置（错位残影）。
    val campusHomeScroll = rememberScrollState()
    LaunchedEffect(requestedDestination, requestedScreenshotPath, showOnboarding) {
        if (requestedDestination == "todos" && !showOnboarding) {
            openDestination("home")
            assistant.panel = ""
            showTasks = true
            onDestinationConsumed()
        }
        if (requestedDestination == "assistant" && !showOnboarding) {
            if (requestedScreenshotPath == null) assistant.ask()
            else assistant.attachScreenScreenshot(requestedScreenshotPath)
            onDestinationConsumed()
        }
    }
    val activity = remember(context) { context.findActivity() }
    // 校内域名（统一认证、门户、教务、校园卡等）走 App 内置校园浏览器：注入 CAS TGC 免密，TGC 失效时自动填学号密码；
    // 校外第三方网页仍交系统浏览器（优先夸克）。
    val openInSystemBrowser: (String) -> Unit = { url ->
        if (!openSchoolUrl(context, url)) {
            Toast.makeText(context, "没有可用浏览器，请先安装夸克或系统浏览器", Toast.LENGTH_SHORT).show()
        }
    }
    var campusNetGateUrl by remember { mutableStateOf<String?>(null) }
    var campusNetChecking by remember { mutableStateOf(false) }
    val campusNetAction = remember { mutableStateOf<(() -> Unit)?>(null) }

    fun openResolvedUrl(url: String) {
        Log.w("CampusBrowser", "openExternal url=$url")
        val uri = Uri.parse(url)
        val scheme = uri.scheme.orEmpty().lowercase()
        if (scheme == "http" || scheme == "https") {
            CardZoomOrigins.discardPending()
            val host = uri.host.orEmpty().lowercase()
            val isHzau = host == "hzau.edu.cn" || host.endsWith(".hzau.edu.cn")
            if (isHzau) {
                val intent = Intent(context, CampusBrowserActivity::class.java)
                    .putExtra(CampusBrowserActivity.EXTRA_URL, url)
                if (activity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(intent) }.isFailure) openInSystemBrowser(url)
            } else {
                openInSystemBrowser(url)
            }
        } else {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                Toast.makeText(context, "该链接无法在网页或系统应用中打开", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 仅少数确实只允许校内网直连的入口先探测；其余校内网站直接打开，登录/打不开由页面与浏览器兜底。 */
    fun openCampusGate(url: String, onReachable: () -> Unit) {
        campusNetGateUrl = url
        campusNetChecking = true
        campusNetAction.value = onReachable
        uiScope.launch {
            val ok = withContext(Dispatchers.IO) { campusUrlReachable(url) }
            if (campusNetGateUrl != url) return@launch
            campusNetChecking = false
            if (ok) {
                campusNetGateUrl = null
                val action = campusNetAction.value
                campusNetAction.value = null
                action?.invoke()
            }
        }
    }

    fun openCampusIntranet(url: String) {
        openCampusGate(url) { openResolvedUrl(url) }
    }

    val openExternal: (String) -> Unit = { url ->
        if (needsCampusIntranetUrl(url)) openCampusIntranet(url) else openResolvedUrl(url)
    }
    val openProactiveNotice: (ProactiveNotice) -> Unit = { notice ->
        graph.announcementStore.markRead(notice.id)
        val item = graph.announcementStore.announcements.value.firstOrNull { it.id == notice.id }
        val url = notice.url.ifBlank { item?.linkUrl.orEmpty().ifBlank { item?.sourceUrl.orEmpty() } }
        if (url.isNotBlank()) {
            openExternal(url)
        } else if (item != null) {
            announcementToShow = item
        }
    }
    campusNetGateUrl?.let { gateUrl ->
        CampusNetDialog(
            title = campusGateTitle(gateUrl),
            checking = campusNetChecking,
            onDismiss = { campusNetGateUrl = null; campusNetChecking = false; campusNetAction.value = null },
            onRetry = {
                if (!campusNetChecking) {
                    val action = campusNetAction.value
                    if (action != null) openCampusGate(gateUrl, action) else openCampusIntranet(gateUrl)
                }
            },
            onGuide = { campusNetGateUrl = null; campusNetChecking = false; campusNetAction.value = null; openDestination("guide") },
        )
    }
    val launchTool: (String) -> Unit = { key ->
        when {
            key.startsWith("hzau.") -> {
                nativeInitialScreen = null
                openNativeId = key
            }
            key == "enroll" -> enrollOpen = true
            key == "courseQuery" -> {
                nativeInitialScreen = "rub"
                openNativeId = "hzau.exams"
            }
            key == "evaluate" -> openExternal(graph.hotUpdates.link("evaluate", STUDY_URL))
            key == "portal" -> openExternal(graph.hotUpdates.link("portal", PORTAL_URL))
            key == "rain" -> {
                val yktStore = YktSessionStore(context)
                if (yktStore.loggedIn || yktStore.hasUnseenLogin()) {
                    yktOpen = true
                } else {
                    // 未登录直接拉起原生扫码登录页；不用 WebView，避开网页登录的跳转与 Cookie 竞态。
                    CardZoomOrigins.discardPending()
                    val intent = Intent(context, YuketangQrLoginActivity::class.java)
                    if (runCatching { context.startActivity(intent) }.isFailure) {
                        yktOpen = true
                    }
                }
            }
            key == "card" -> openExternal(graph.hotUpdates.link("card", CARD_URL))
            key == "phone" -> openExternal(graph.hotUpdates.link("phone", PHONE_URL))
            key in settings.disabledPlugins -> {
                Toast.makeText(context, "已停用，可在插件管理中恢复", Toast.LENGTH_LONG).show()
                openDestination("plugins")
            }
            else -> openDestination(key)
        }
    }

    var startImport by rememberSaveable { mutableStateOf(false) }
    val destinations = listOf(
        PluginDestination(
            id = "home",
            label = "学堂",
            iconKey = "home",
            defaultOrder = 0,
            content = {
                CampusHome(timetable, announcements, announcementReadIds, { announcementToShow = it }, { assistant.skills.observe(it); launchTool(it) },
                    { assistant.ask(it) }, { uiScope.launch {
                        if (!graph.announcementStore.refresh()) Toast.makeText(context, "刷新失败，已保留缓存，请检查网络", Toast.LENGTH_SHORT).show()
                    } }, refreshing, campusStatus, showTasks, scores.unread, openExternal, { showTasks = false },
                    onImmersiveChange = { campusImmersive = it }, pageBackground = if (campusImmersive) Color(0xFFF0F1F2) else MaterialTheme.colorScheme.background,
                    homeScroll = campusHomeScroll)
            },
        ),
        PluginDestination(
            id = "guide", label = "办事指南", iconKey = "list", defaultOrder = 7,
            content = { GuideList({ openDestination("home") }, openExternal, { assistant.ask(it) }) },
        ),
        PluginDestination(
            id = "materials", label = "资料库", iconKey = "list", defaultOrder = 8,
            content = { Materials { openDestination("home") } },
        ),
        PluginDestination(
            id = "games", label = "小游戏", iconKey = "list", defaultOrder = 8,
            visibleByDefault = false,
            content = { GamesScreen { openDestination("home") } },
        ),
        PluginDestination(
            id = "timetable", label = "课表", iconKey = "calendar", defaultOrder = 1,
            content = {
                XiaouTimetablePage(
                    table = timetable,
                    settings = settings,
                    store = graph.timetableStore,
                    defaultShareName = campusAccount.displayName.ifBlank { campusAccount.username },
                    campusAccountStore = graph.campusAccountStore,
                    onCampusLoggedIn = {
                        graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_ACCOUNT_UPDATED)
                        autoImportTimetable(true, true)
                    },
                    onCampusSyncRequested = { autoImportTimetable(true, true) },
                )
            },
        ),
        PluginDestination(
            id = "manage", label = "课表管理", iconKey = "calendar", defaultOrder = 9,
            content = {
                val viewModel = rememberedViewModel(TimetableViewModel::class.java, "timetable") {
                    TimetableViewModel(
                        timetableStore = graph.timetableStore,
                        settingsStore = graph.settingsStore,
                        builtInImporters = graph.builtInImporters,
                        externalAdapters = graph.externalAdapters,
                        moduleStore = graph.moduleStore,
                        campusAccountStore = graph.campusAccountStore,
                    )
                }
                TimetableScreen(
                    viewModel = viewModel,
                    importInitially = startImport,
                    onOpenSettings = { pluginSettingsId = "timetable" },
                    onOpenAccountSettings = { openDestination("settings") },
                    onImportApplied = {
                        startImport = false
                        openDestination("timetable")
                    },
                )
            },
        ),
        PluginDestination(
            id = "hotwater",
            label = "热水",
            iconKey = "water",
            defaultOrder = 2,
            pluginId = "hotwater",
            content = { HotWaterScreen() },
        ),
        PluginDestination(
            id = "scores",
            label = "成绩",
            iconKey = "school",
            defaultOrder = 5,
            visibleByDefault = false,
            pluginId = "scores",
            content = {
                ScoresScreen(
                    campusAccountStore = graph.campusAccountStore,
                    onOpenSettings = { switchTab("settings") },
                )
            },
        ),
        PluginDestination(
            id = "plugins",
            label = "插件",
            iconKey = "extension",
            defaultOrder = 3,
            content = {
                val viewModel = rememberedViewModel(PluginsViewModel::class.java, "plugins") {
                    PluginsViewModel(graph.builtInImporters, graph.externalAdapters)
                }
                PluginsRoute(
                    viewModel = viewModel,
                    settingsStore = graph.settingsStore,
                    moduleStore = graph.moduleStore,
                    pluginStates = pluginStates,
                    onOpenPlugin = { id ->
                        selectedId = id
                        pluginSettingsId = null
                        wallpaperOpen = false
                        openModuleId = null
                    },
                    onOpenModule = { id ->
                        val destId = "mod:$id"
                        if (settings.nav.any { it.id == destId && it.visible }) {
                            openDestination(destId)
                        } else {
                            openModuleId = id
                        }
                    },
                    onCanOpenModule = { id -> moduleScreens.containsKey(id) },
                    nativePlugins = nativePlugins,
                    onToggleNative = { id, enabled ->
                        graph.nativePlugins.setEnabled(id, enabled)
                        if (!enabled) {
                            val destId = "native:$id"
                            graph.settingsStore.update { current ->
                                current.copy(
                                    nav = current.nav.map { slot ->
                                        if (slot.id == destId) slot.copy(visible = false) else slot
                                    },
                                )
                            }
                        }
                    },
                    onOpenNative = { id ->
                        val destId = "native:$id"
                        if (settings.nav.any { it.id == destId && it.visible }) {
                            openDestination(destId)
                        } else {
                            openNativeId = id
                        }
                    },
                    onRefreshNative = { graph.nativePlugins.refresh() },
                    onOpenPluginSettings = { pluginSettingsId = it },
                    onOpenSettings = {
                        switchTab("settings")
                        pluginSettingsId = null
                    },
                )
            },
        ),
        PluginDestination(
            id = "settings",
            label = "我的",
            iconKey = "settings",
            defaultOrder = 4,
            content = {
                val viewModel = rememberedViewModel(SettingsViewModel::class.java, "settings") {
                    SettingsViewModel(graph.settingsStore)
                }
                val activeDynamicIds = buildSet {
                    nativePlugins
                        .filter { it.status == NativePluginRuntime.Status.Active && it.screens.isNotEmpty() }
                        .forEach { add("native:${it.id}") }
                    moduleScreens.keys.forEach { add("mod:$it") }
                }
                val inactiveDynamicNavIds = settings.nav
                    .map { it.id }
                    .filter { (it.startsWith("native:") || it.startsWith("mod:")) && it !in activeDynamicIds }
                SettingsScreen(
                    viewModel = viewModel,
                    hiddenPluginIds = settings.disabledPlugins + inactiveDynamicNavIds,
                    announcementStore = graph.announcementStore,
                    updateViewModel = updateViewModel,
                    campusAccountStore = graph.campusAccountStore,
                    onCampusAccountChanged = {
                        graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_ACCOUNT_UPDATED)
                    },
                    onCampusLoggedIn = {
                        graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_ACCOUNT_UPDATED)
                        autoImportTimetable(true, true)
                    },
                    onReplayOnboarding = { onboardingReplayOpen = true },
                    onOpenImport = { startImport = true; openDestination("manage") },
                    assistantAdvancedSettings = { AssistantSettings(assistant, launchTool) },
                    profileLogoRes = R.drawable.xiaou_brand,
                    onAllSettingsChange = { profileAllSettingsOpen = it },
                )
            },
        ),
    ) + nativePlugins
        .filter { it.status == NativePluginRuntime.Status.Active && it.screens.isNotEmpty() }
        .mapIndexed { idx, plugin ->
            val destId = "native:${plugin.id}"
            PluginDestination(
                id = destId,
                label = defaultPluginNavLabel(plugin.id, plugin.label),
                iconKey = plugin.iconKey.ifBlank { "extension" },
                defaultOrder = 10 + idx,
                visibleByDefault = false,
                pluginId = destId,
                content = {
                    NativePluginScreen(
                        plugin = plugin,
                        onCreateView = { screenId ->
                            graph.nativePlugins.createScreenView(
                                plugin.id,
                                screenId,
                                context,
                            )
                        },
                        onRetry = { graph.nativePlugins.refresh() },
                        onBack = null,
                    )
                },
            )
        } + moduleScreens.entries
        .sortedBy { it.key }
        .mapIndexed { idx, (modId, modScreen) ->
            val destId = "mod:$modId"
            PluginDestination(
                id = destId,
                label = modScreen.screen.title.ifBlank { modId }.take(6),
                iconKey = "extension",
                defaultOrder = 100 + idx,
                visibleByDefault = false,
                pluginId = destId,
                content = {
                    ModuleScreen(
                        pluginId = modId,
                        screen = modScreen.screen,
                        onAction = { action ->
                            graph.pluginRuntime.dispatchAction(modId, action)
                        },
                        onBack = null,
                    )
                },
            )
        }

    val navSlots = listOf(
        NavSlot("timetable", "课表", iconKey = "calendar"),
        NavSlot("home", "学堂", iconKey = "school"),
        NavSlot("settings", "我的", iconKey = "person"),
    )

    val selectedDestination = destinations.firstOrNull { it.id == selectedId }
    val selectedAvailable = selectedDestination != null &&
        (selectedDestination.pluginId == null || selectedDestination.pluginId !in settings.disabledPlugins)
    val active = if (selectedAvailable) {
        selectedDestination
    } else {
        destinations.first { it.id == "home" }
    }

    var exitArmedAt by remember { mutableLongStateOf(0L) }
    var showExitHint by remember { mutableStateOf(false) }
    var exitHintSwipe by remember { mutableStateOf(true) }
    val atRootPage = pluginSettingsId == null &&
        !wallpaperOpen &&
        openModuleId == null &&
        openNativeId == null &&
        !yktOpen &&
        !showOnboarding &&
        !assistantCoversDock &&
        navSlots.any { it.id == active.id }
    val armExit: (Boolean) -> Unit = { fromSwipe ->
        val now = SystemClock.uptimeMillis()
        if (exitArmedAt > 0L && now - exitArmedAt in 0..2_200L) {
            exitArmedAt = 0L
            showExitHint = false
            activity?.finish()
        } else {
            exitArmedAt = now
            exitHintSwipe = fromSwipe
            showExitHint = true
        }
    }
    val armExitState = rememberUpdatedState(armExit)
    LaunchedEffect(showExitHint) {
        if (showExitHint) {
            delay(1_900L)
            showExitHint = false
            exitArmedAt = 0L
        }
    }
    // 切页/切底栏/进入子页后，上一页的“再按一次退出”状态必须失效，避免回来时一按就退。
    LaunchedEffect(active.id, atRootPage) {
        if (exitArmedAt > 0L || showExitHint) {
            exitArmedAt = 0L
            showExitHint = false
        }
    }

    BackHandler(enabled = pluginSettingsId != null) {
        pluginSettingsId = null
    }
    BackHandler(enabled = openModuleId != null) {
        openModuleId = null
    }
    BackHandler(enabled = openNativeId != null) {
        openNativeId = null
        nativeInitialScreen = null
    }
    BackHandler(
        enabled = pluginSettingsId == null &&
            navSlots.none { it.id == active.id } &&
            openModuleId == null && openNativeId == null && !yktOpen && active.id != "home",
    ) {
        selectedId = if (active.id == "manage") "timetable" else "home"
    }
    BackHandler(enabled = yktOpen) {
        yktOpen = false
    }
    BackHandler(enabled = wallpaperOpen) {
        wallpaperOpen = false
    }
    // 根页面按返回：非首页先回学堂，学堂再按第一次提示、2 秒内第二次才退出，防误触直接退 App。
    BackHandler(enabled = atRootPage) {
        if (active.id != "home") {
            selectedId = "home"
        } else {
            armExit(false)
        }
    }

    val wallpaperFile = remember(active.id, settings.appWallpaper, settings.pageWallpapers, context) {
        val pageWallpaper = settings.pageWallpapers[active.id]
        val appWallpaper = settings.appWallpaper
        listOfNotNull(pageWallpaper, appWallpaper).firstOrNull { fileName ->
            File(context.filesDir, fileName).exists()
        }
    }

    val liquidBackdrop = rememberLiquidBackdrop()

    CompositionLocalProvider(
        LocalFloatingNavSpace provides 92.dp,
        LocalWallpaperActive provides (wallpaperFile != null),
        LocalLiquidBackdrop provides liquidBackdrop,
    ) {
        // 岱宗盒子式页底：学堂、课表浅色下与「我的」一致用 #F0F1F2 中性浅灰，白卡和玻璃圆钮才有明暗层级。
        val dzhzPageBg = Color(0xFFF0F1F2)
        val shellBg = when {
            campusImmersive -> dzhzPageBg
            !LocalIsDarkTheme.current && (active.id == "home" || active.id == "timetable") -> dzhzPageBg
            else -> MaterialTheme.colorScheme.background
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(shellBg)
                .then(
                    if (atRootPage) {
                        Modifier.pointerInput(atRootPage) {
                            // 根页面顶部下滑：第一次提示，2 秒内再下滑一次退出（抖音式防误退）。
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial,
                                )
                                if (down.position.y > 180.dp.toPx()) return@awaitEachGesture
                                var last = down
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    last = change
                                    if (!change.pressed) break
                                }
                                val dy = last.position.y - down.position.y
                                val dx = abs(last.position.x - down.position.x)
                                if (dy > 140.dp.toPx() && dy > dx * 1.6f) {
                                    armExitState.value(true)
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .liquidBackdropSource(liquidBackdrop)
                    .background(shellBg),
            ) {
            if (!campusImmersive) WallpaperBackground(wallpaperFile)
            if (active.id == "settings" || pluginSettingsId != null) {
                // 岱宗设置页：浅灰页底 + 白色卡片；不再铺彩色玻璃背板。
                val pageBg = when {
                    LocalIsDarkTheme.current -> Color.Black
                    active.id == "settings" && !profileAllSettingsOpen -> Color(0xFFF0F1F2)
                    else -> Color(0xFFF7F7F7)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(pageBg),
                )
            }
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            ) {
            Scaffold(
                containerColor = Color.Transparent,
            ) { innerPadding ->
                val currentPage = when {
                    yktOpen -> ShellPageState(key = "ykt", depth = 2, yktOpen = true)
                    openNativeId != null -> ShellPageState(key = "native:$openNativeId", depth = 2, openNativeId = openNativeId)
                    openModuleId != null -> ShellPageState(key = "module:$openModuleId", depth = 2, openModuleId = openModuleId)
                    wallpaperOpen -> ShellPageState(key = "wallpaper", depth = 2, wallpaperOpen = true)
                    pluginSettingsId != null -> ShellPageState(
                        key = "pluginSettings:$pluginSettingsId",
                        depth = 2,
                        pluginSettingsId = pluginSettingsId,
                    )
                    else -> ShellPageState(
                        key = "dest:${active.id}",
                        depth = if (active.id != "home" && active.id != "timetable" && active.id != "settings") 1 else 0,
                        destId = active.id,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                ) {
                  val darkTheme = LocalIsDarkTheme.current
                  val settingsWindowBg = if (darkTheme) Color.Black
                  else if (!profileAllSettingsOpen) Color(0xFFF0F1F2) else Color(0xFFF7F7F7)
                  com.openschedule.core.ui.CardZoomHost(
                    targetState = currentPage,
                    stateKey = { it.key },
                    depthOf = { it.depth },
                    modifier = Modifier.fillMaxSize(),
                    pageBackground = shellBg,
                    pageBackgroundOf = { page ->
                        when {
                            page.destId == "settings" -> settingsWindowBg
                            page.pluginSettingsId != null ->
                                if (darkTheme) Color.Black else Color(0xFFF7F7F7)
                            else -> shellBg
                        }
                    },
                  ) { page ->
                    Box(Modifier.fillMaxSize().padding(innerPadding)) {
                    when {
                        page.yktOpen -> YuketangScreen { yktOpen = false }
                        page.openNativeId != null -> {
                            val plugin = nativePlugins.firstOrNull { it.id == page.openNativeId }
                            NativePluginScreen(
                                plugin = plugin,
                                initialScreenId = if (page.openNativeId == "hzau.exams") nativeInitialScreen else null,
                                onCreateView = { screenId ->
                                    graph.nativePlugins.createScreenView(
                                        page.openNativeId,
                                        screenId,
                                        context,
                                    )
                                },
                                onRetry = { graph.nativePlugins.refresh() },
                                onBack = {
                                    openNativeId = null
                                    nativeInitialScreen = null
                                    WidgetUpdater.refreshAll(context)
                                },
                            )
                        }

                        page.openModuleId != null -> {
                            val pageModuleScreen = moduleScreens[page.openModuleId] ?: openModuleScreen
                            ModuleScreen(
                                pluginId = page.openModuleId,
                                screen = pageModuleScreen?.screen,
                                onAction = { action ->
                                    graph.pluginRuntime.dispatchAction(page.openModuleId, action)
                                },
                                onBack = { openModuleId = null },
                            )
                        }

                        page.wallpaperOpen -> {
                            val viewModel = rememberedViewModel(
                                SettingsViewModel::class.java,
                                "settings",
                            ) { SettingsViewModel(graph.settingsStore) }
                            WallpaperSettingsScreen(
                                viewModel = viewModel,
                                hiddenPluginIds = settings.disabledPlugins,
                                onBack = { wallpaperOpen = false },
                            )
                        }

                        page.pluginSettingsId == "timetable" -> {
                            val viewModel = rememberedViewModel(
                                TimetableViewModel::class.java,
                                "timetable",
                            ) {
                                TimetableViewModel(
                                    timetableStore = graph.timetableStore,
                                    settingsStore = graph.settingsStore,
                                    builtInImporters = graph.builtInImporters,
                                    externalAdapters = graph.externalAdapters,
                                    moduleStore = graph.moduleStore,
                                    campusAccountStore = graph.campusAccountStore,
                                )
                            }
                            TimetableSettingsScreen(
                                viewModel = viewModel,
                                onBack = { pluginSettingsId = null },
                                onOpenWallpaper = { wallpaperOpen = true },
                            )
                        }

                        page.pluginSettingsId == "hotwater" ->
                            HotWaterSettingsScreen(onBack = { pluginSettingsId = null })

                        page.pluginSettingsId == "scores" ->
                            ScoresSettingsScreen(onBack = { pluginSettingsId = null })
                        else -> {
                            val destination = destinations.firstOrNull { it.id == page.destId } ?: destinations.first()
                            destination.content()
                        }
                    }
                    }
                  }
                }
            }
            }
            } // 背景采样层只包页面内容：底栏与助手浮层留在外层，避免把遮罩/收起中的输入卡片录进底栏玻璃
            if (!campusImmersive) {
            FloatingNav(
                onDockBounds = { navDockRect = it },
                slots = navSlots,
                destinations = destinations,
                activeId = when {
                    active.id == "manage" -> "timetable"
                    navSlots.none { it.id == active.id } -> "home"
                    else -> active.id
                },
                opacity = settings.navOpacity,
                badgedIds = if (showUpdateDot) setOf("settings") else emptySet(),
                onSelect = { id ->
                    if (openNativeId != null || active.id.startsWith("native:")) {
                        WidgetUpdater.refreshAll(context)
                    }
                    switchTab(id)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp)
                    // 和岱宗 ElementAnchor/CoverWhile 一样：面板盖住底栏时只把 alpha 置 0，
                    // 不把 FloatingNav 移出组合。条件移除再重建会让液态玻璃 RenderNode 在首帧闪出白条。
                    .graphicsLayer { alpha = if (assistantCoversDock || com.openschedule.core.ui.CardZoomActivity.active) 0f else 1f },
            )
            }


            if (!showOnboarding && active.id != "games" && !campusImmersive) {
                AssistantOverlay(
                    assistant, graph, launchTool,
                    dockBounds = { navDockRect },
                    onDockCoverChange = { assistantCoversDock = it },
                    proactiveNotice = proactiveNotice,
                    onOpenProactiveNotice = openProactiveNotice,
                    proactiveSuppressed = autoUpdateDialogOpen || announcementToShow != null || enrollOpen,
                )
                SkillControls(assistant, { key -> openDestination("home"); launchTool(key) }, Modifier.align(Alignment.TopCenter))
            }
            if (showExitHint) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 132.dp)
                        .background(Color(0xE6222222), RoundedCornerShape(24.dp))
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = if (exitHintSwipe) "再下滑一次退出小U" else "再按一次返回退出小U",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (showOnboarding) {
                WelcomeSteps(
                    onFinish = { destination ->
                        if (destination != null) openDestination(destination)
                        onboardingReplayOpen = false
                        if (!settings.onboardingCompleted) {
                            graph.settingsStore.update { it.copy(onboardingCompleted = true) }
                        }
                        graph.nativePlugins.refresh()
                        WidgetUpdater.refreshAll(context)
                    },
                )
            }
            if (autoFireworksVisible) {
                FireworksOverlay(
                    trigger = autoFireworksTick,
                    onFinished = {
                        autoFireworksVisible = false
                        fireworksShareRequest = null
                    },
                    onShare = {
                        fireworksShareRequest = MomentShareRequest(
                            fileName = "小U-2027跨年烟花.png",
                            hint = "海报带你的署名和下载二维码，文案带官网链接；点按钮直接拉起微信发朋友圈",
                            makeCard = { nick -> NewYearCards.fireworksCard(nick) },
                            makeCaption = { nick -> NewYearShare.captionForFireworks(nick) },
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            fireworksShareRequest?.let { request ->
                MomentShareDialog(
                    request = request,
                    defaultNickname = NewYearShare.displayName(context),
                    onDismiss = { fireworksShareRequest = null },
                )
            }
        }
    }

    if (autoUpdateDialogOpen) {
        UpdateSheet(
            state = updateState,
            currentVersion = updateViewModel.currentVersion,
            onCheck = updateViewModel::check,
            onDownload = updateViewModel::download,
            onInstall = {
                val ok = updateViewModel.install()
                if (!ok) {
                    Toast.makeText(context, "无法启动安装器，请允许安装未知应用", Toast.LENGTH_SHORT).show()
                }
                ok
            },
            onCanInstall = updateViewModel::canInstall,
            onRequestInstallPermission = {
                updateViewModel.requestInstallPermission()
                Toast.makeText(context, "允许安装后，返回并点击「继续安装」", Toast.LENGTH_SHORT).show()
            },
            onOpenRelease = updateViewModel::openReleasePage,
            onDismiss = {
                autoUpdateDialogOpen = false
                updateDialogDismissed = true
                updateViewModel.ignoreCurrentUpdate()
            },
        )
    }

    announcementToShow?.let { announcement ->
        AnnouncementDialog(
            announcement = announcement,
            openSource = openExternal,
            onDismiss = {
                graph.announcementStore.markRead(announcement.id)
                announcementToShow = null
            },
        )
    }

    if (enrollOpen) {
        EnrollDialog(
            onDismiss = { enrollOpen = false },
            onOpenSelection = {
                enrollOpen = false
                openExternal(STUDY_URL)
            },
        )
    }
}

@Composable
private fun NativePluginScreen(
    plugin: NativePluginRuntime.PluginInfo?,
    initialScreenId: String? = null,
    onCreateView: (String) -> android.view.View?,
    onRetry: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val screens = plugin?.screens.orEmpty()
    val initialIndex = screens.indexOfFirst { it.id == initialScreenId }.let { if (it >= 0) it else 0 }
    var selected by rememberSaveable(plugin?.id, initialScreenId) { mutableStateOf(initialIndex) }
    val index = selected.coerceIn(0, (screens.size - 1).coerceAtLeast(0))

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = plugin?.label ?: "原生插件",
            leading = onBack?.let { back ->
                {
                    IconButton(onClick = back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            },
        )
        if (plugin?.id?.startsWith("hzau.") == true) {
        }
        if (screens.size > 1) {
            LiquidGlassTabBar(
                titles = screens.map { it.title },
                selectedIndex = index,
                onSelect = { selected = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp),
        ) {
            if (screens.isEmpty()) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = when (plugin?.status) {
                                null -> "插件不存在"
                                NativePluginRuntime.Status.Active -> "该插件没有注册页面"
                                NativePluginRuntime.Status.Disabled -> "插件已停用"
                                NativePluginRuntime.Status.Incompatible -> "插件与当前应用版本不兼容"
                                NativePluginRuntime.Status.Error -> "插件加载失败"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (plugin != null) {
                            if (plugin.message.isNotBlank()) {
                                Text(
                                    text = plugin.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            Text(
                                text = "${plugin.id} · v${plugin.version} · 来源：${plugin.sourceLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        if (plugin?.status == NativePluginRuntime.Status.Error) {
                            Button(
                                onClick = onRetry,
                                modifier = Modifier.padding(top = 10.dp),
                            ) {
                                Text("重试加载")
                            }
                        }
                    }
                }
            } else {
                // Keyed on plugin + screen id so switching tabs or plugins rebuilds a fresh view.
                androidx.compose.runtime.key(plugin?.id, screens[index].id) {
                    NativePluginView(
                        factory = { onCreateView(screens[index].id) },
                        modifier = Modifier.fillMaxSize(),
                        contentBottomPadding = LocalFloatingNavSpace.current + 24.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModuleScreen(
    pluginId: String,
    screen: com.openschedule.core.plugin.PluginScreen?,
    onAction: (String) -> Unit,
    onBack: (() -> Unit)?,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = screen?.title?.ifBlank { null } ?: "插件页面",
            leading = onBack?.let { back ->
                {
                    IconButton(onClick = back) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                }
            },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = LocalFloatingNavSpace.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (screen == null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "「$pluginId」没有提供页面。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                PluginViewContent(node = screen.view, onAction = onAction)
            }
        }
    }
}

@Composable
private fun PluginsRoute(
    viewModel: PluginsViewModel,
    settingsStore: SettingsStore,
    moduleStore: PluginModuleStore,
    pluginStates: Map<String, PluginRuntime.PluginState>,
    onOpenPlugin: (String) -> Unit,
    onOpenPluginSettings: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModule: (String) -> Unit,
    onCanOpenModule: (String) -> Boolean,
    nativePlugins: List<NativePluginRuntime.PluginInfo>,
    onToggleNative: (String, Boolean) -> Unit,
    onOpenNative: (String) -> Unit,
    onRefreshNative: () -> Unit,
) {
    val settings by settingsStore.settings.collectAsStateWithLifecycle()
    val modules by moduleStore.modules.collectAsStateWithLifecycle()
    val catalog = listOf(
        Triple("timetable", "课程表", "课表、作息与导入") to "calendar",
        Triple("hotwater", "热水", "宿舍热水控制") to "water",
        Triple("scores", "成绩", "GPA 与体测算分") to "school",
    )
    val plugins = catalog.map { (info, iconKey) ->
        val (id, name, description) = info
        BuiltInPluginUi(
            id = id,
            name = name,
            description = description,
            iconKey = iconKey,
            installed = id !in settings.disabledPlugins,
            inNav = settings.nav.any { it.id == id && it.visible },
            hasSettings = true,
        )
    }

    PluginsScreen(
        viewModel = viewModel,
        plugins = plugins,
        moduleStore = moduleStore,
        modules = modules,
        moduleStates = pluginStates,
        onInstall = { id ->
            settingsStore.update { it.copy(disabledPlugins = it.disabledPlugins - id) }
        },
        onUninstall = { id ->
            settingsStore.update { current ->
                current.copy(
                    disabledPlugins = current.disabledPlugins + id,
                    nav = current.nav.map { slot ->
                        if (slot.id == id) slot.copy(visible = false) else slot
                    },
                )
            }
        },
        onOpenPlugin = onOpenPlugin,
        onOpenPluginSettings = onOpenPluginSettings,
        onOpenSettings = onOpenSettings,
        canOpenModule = onCanOpenModule,
        onOpenModule = onOpenModule,
        nativePlugins = nativePlugins,
        onToggleNative = onToggleNative,
        onOpenNative = onOpenNative,
        onRefreshNative = onRefreshNative,
    )
}

@Composable
private fun WallpaperBackground(fileName: String?) {
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(fileName) {
        if (fileName == null) {
            frame = null
        } else {
            val loaded = withContext(Dispatchers.IO) {
                WallpaperCache.load(context, fileName)
            }
            if (loaded != null) frame = loaded else frame = null
        }
    }

    Crossfade(
        targetState = frame,
        animationSpec = tween(durationMillis = 280),
        label = "wallpaper",
        modifier = Modifier.fillMaxSize(),
    ) { image ->
        if (image == null) {
            Box(Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize()) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (dark) {
                                Color.Black.copy(alpha = 0.34f)
                            } else {
                                Color.White.copy(alpha = 0.18f)
                            },
                        ),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.78f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
        }
    }
}

private object WallpaperCache {
    private val cache = object : LruCache<String, ImageBitmap>(3) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = 1
    }

    fun load(context: Context, fileName: String): ImageBitmap? {
        cache.get(fileName)?.let { return it }
        val file = File(context.filesDir, fileName)
        if (!file.isFile) return null
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?.asImageBitmap()
            ?: return null
        cache.put(fileName, bitmap)
        return bitmap
    }
}

@Composable
private fun FloatingNav(
    slots: List<NavSlot>,
    destinations: List<PluginDestination>,
    activeId: String,
    opacity: Float,
    badgedIds: Set<String> = emptySet(),
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    onDockBounds: (Rect) -> Unit = {},
) {
    val items = remember(slots, destinations, badgedIds) {
        slots.map { slot ->
            val destination = destinations.firstOrNull { it.id == slot.id }
            LiquidNavItem(
                label = slot.label.ifBlank { destination?.label ?: slot.id },
                icon = NavIcons.icon(slot.iconKey.ifBlank { destination?.iconKey ?: "apps" }),
                badge = slot.id in badgedIds,
            )
        }
    }
    val selectedIndex = slots.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
    LiquidGlassNavBar(
        items = items,
        selectedIndex = selectedIndex,
        onSelect = { index ->
            slots.getOrNull(index)?.let { slot -> if (slot.id != activeId) onSelect(slot.id) }
        },
        modifier = modifier.fillMaxWidth().padding(horizontal = 44.dp),
        opacity = opacity,
        onDockBounds = onDockBounds,
    )
}
@Composable
private fun <T : ViewModel> rememberedViewModel(modelClass: Class<T>, key: String, create: () -> T): T {
    val factory = remember(key) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
        }
    }
    return viewModel(modelClass = modelClass, key = key, factory = factory)
}

private fun defaultPluginNavLabel(pluginId: String, fullLabel: String): String = when (pluginId) {
    "hzau.health" -> "健康云"
    "hzau.utilities" -> "水电网"
    "hzau.mobility" -> "出行充电"
    "hzau.calendar" -> "校历"
    "hzau.exams" -> "考试成绩"
    "hzau.venues" -> "智慧场馆"
    "hzau.library" -> "图书馆"
    "hzau.freeroom" -> "空教室"
    "hzau.affairs" -> "生活指南"
    else -> fullLabel.trim().take(6).ifBlank { pluginId }
}

private fun appVersionCode(context: Context): Long = runCatching {
    val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.PackageInfoFlags.of(0),
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
}.getOrDefault(0L)

private data class AddCourseOutcome(
    val action: TimetableExamDedup.Action?,
    val message: String,
)

private val EXAM_TIME_RE = Regex(
    """(\d{4})-(\d{1,2})-(\d{1,2})\s*[（(]?\s*(\d{1,2})[:：](\d{2})\s*[-—–~～至]\s*(\d{1,2})[:：](\d{2})""",
)

/** 解析智慧狮山考试 JSON 为可加入课表的 payload；只保留当前学期范围内（若有 semesterStart）。 */
internal fun examPayloadsFromJson(examsJson: String, semesterStart: String = ""): List<JSONObject> {
    val arr = runCatching { org.json.JSONArray(examsJson) }.getOrNull() ?: return emptyList()
    val semStart = runCatching { LocalDate.parse(semesterStart) }.getOrNull()
    val semEnd = semStart?.plusWeeks(30)
    val out = mutableListOf<JSONObject>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val rawTime = o.optString("kssj").trim()
        if (rawTime.isBlank()) continue
        val m = EXAM_TIME_RE.find(rawTime) ?: continue
        val date = runCatching {
            LocalDate.of(
                m.groupValues[1].toInt(),
                m.groupValues[2].toInt(),
                m.groupValues[3].toInt(),
            )
        }.getOrNull() ?: continue
        if (semStart != null && semEnd != null && (date.isBefore(semStart) || date.isAfter(semEnd))) continue
        val start = "%02d:%02d".format(m.groupValues[4].toInt(), m.groupValues[5].toInt())
        val end = "%02d:%02d".format(m.groupValues[6].toInt(), m.groupValues[7].toInt())
        val courseName = o.optString("kcmc").trim().ifBlank { "未知考试" }
        val room = o.optString("cdmc").trim()
        val seat = o.optString("zwh").trim()
        out += JSONObject()
            .put("name", TimetableExamDedup.canonicalExamName(courseName))
            .put(
                "location",
                listOf(room, if (seat.isNotBlank()) "座$seat" else "")
                    .filter { it.isNotBlank() }
                    .joinToString(" "),
            )
            .put("teacher", o.optString("ksmc").trim().ifBlank { "考试" })
            .put("note", "考试时间 $rawTime")
            .put("date", date.toString())
            .put("startTime", start)
            .put("endTime", end)
    }
    return out
}

/** 把智慧狮山考试 JSON 自动并进当前课表（按考试名+日期去重），返回新增/更新条数。 */
internal fun syncExamsIntoTimetable(
    examsJson: String,
    store: com.openschedule.core.data.TimetableStore,
): Int {
    if (store.active.semesterStart.isBlank()) {
        val (year, term) = CampusAccountStore.currentAcademicTerm()
        CampusAccountStore.semesterStartFor(year, term)?.let { start ->
            store.update { it.copy(semesterStart = start) }
        }
    }
    val table = store.active
    var changed = 0
    for (payload in examPayloadsFromJson(examsJson, table.semesterStart)) {
        val outcome = addCourseFromPlugin(payload.toString(), store)
        if (outcome.action == TimetableExamDedup.Action.ADDED ||
            outcome.action == TimetableExamDedup.Action.UPDATED
        ) {
            changed += 1
        }
    }
    return changed
}

private fun addCourseFromPlugin(
    payloadJson: String,
    store: com.openschedule.core.data.TimetableStore,
): AddCourseOutcome {
    val obj = runCatching { JSONObject(payloadJson) }.getOrNull()
        ?: return AddCourseOutcome(null, "无效的日程数据")
    val incomingName = obj.optString("name").trim()
    if (incomingName.isBlank()) return AddCourseOutcome(null, "缺少日程名称")
    val dateStr = obj.optString("date").trim()
    val startStr = obj.optString("startTime").trim()
    val endStr = obj.optString("endTime").trim()
    val location = obj.optString("location").trim()
    val teacher = obj.optString("teacher").trim()
    val rawNote = obj.optString("note").trim()

    val isExam = TimetableExamDedup.isExamEntry(incomingName, teacher, rawNote)
    val rawName = if (isExam) {
        TimetableExamDedup.canonicalExamName(incomingName)
    } else {
        incomingName
    }
    val note = if (isExam && dateStr.isNotBlank() && !rawNote.contains(dateStr)) {
        if (rawNote.isBlank()) "考试日期 $dateStr" else "$rawNote · $dateStr"
    } else {
        rawNote
    }

    val timetable = store.active
    val examDate = runCatching { LocalDate.parse(dateStr) }.getOrNull()
    val day = examDate?.dayOfWeek?.value ?: 1
    var targetTotalWeeks = timetable.totalWeeks
    val weeks = if (examDate != null && timetable.semesterStart.isNotBlank()) {
        val semStart = runCatching { LocalDate.parse(timetable.semesterStart) }.getOrNull()
        if (semStart != null && !examDate.isBefore(semStart)) {
            val w = (ChronoUnit.DAYS.between(semStart, examDate) / 7).toInt() + 1
            if (w in 1..30) {
                if (w > targetTotalWeeks) targetTotalWeeks = maxOf(20, w).coerceAtMost(30)
                setOf(w)
            } else {
                emptySet()
            }
        } else {
            emptySet()
        }
    } else {
        emptySet()
    }

    val (startPeriod, endPeriod) = matchPeriods(timetable, startStr, endStr)
    val candidate = Course(
        id = if (isExam) {
            "exam_${java.util.UUID.randomUUID().toString().take(8)}"
        } else {
            "plg_${java.util.UUID.randomUUID().toString().take(8)}"
        },
        name = rawName,
        teacher = teacher,
        location = location,
        day = day,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weeks = weeks,
        color = if (isExam) 13 else 14,
        note = note,
    )

    val upsert = TimetableExamDedup.upsertCourse(
        existingCourses = timetable.courses,
        incoming = candidate,
        incomingDate = dateStr,
    )
    return when (upsert.action) {
        TimetableExamDedup.Action.DUPLICATE -> AddCourseOutcome(
            action = TimetableExamDedup.Action.DUPLICATE,
            message = "「$rawName」已在课表中，未重复添加",
        )
        TimetableExamDedup.Action.UPDATED -> {
            store.update {
                it.copy(
                    totalWeeks = maxOf(it.totalWeeks, targetTotalWeeks),
                    courses = upsert.courses,
                )
            }
            AddCourseOutcome(
                action = TimetableExamDedup.Action.UPDATED,
                message = "已更新课表中的「$rawName」",
            )
        }
        TimetableExamDedup.Action.ADDED -> {
            store.update {
                it.copy(
                    totalWeeks = maxOf(it.totalWeeks, targetTotalWeeks),
                    courses = upsert.courses,
                )
            }
            val weekHint = if (weeks.isNotEmpty()) "第${weeks.first()}周 " else ""
            AddCourseOutcome(
                action = TimetableExamDedup.Action.ADDED,
                message = "已加入课表：$rawName（${weekHint}第$startPeriod-${endPeriod}节）",
            )
        }
    }
}

private fun matchPeriods(
    timetable: Timetable,
    startTime: String,
    endTime: String,
): Pair<Int, Int> {
    val periods = timetable.periods.ifEmpty { Timetable.defaultPeriods() }
    val startMin = parseHmMinutes(startTime) ?: return 1 to 2.coerceAtMost(periods.size)
    val endMin = parseHmMinutes(endTime) ?: (startMin + 90)
    val overlapped = periods.filter { p ->
        val ps = parseHmMinutes(p.start) ?: return@filter false
        val pe = parseHmMinutes(p.end) ?: return@filter false
        pe > startMin && ps < endMin
    }
    if (overlapped.isNotEmpty()) {
        return overlapped.first().index to overlapped.last().index
    }
    val nearestStart = periods.minByOrNull { p ->
        kotlin.math.abs((parseHmMinutes(p.start) ?: 0) - startMin)
    }?.index ?: 1
    val endIdx = (nearestStart + 1).coerceAtMost(periods.last().index)
    return nearestStart to endIdx
}

private fun mergeCalendarIntoTimetable(
    payloadJson: String,
    store: com.openschedule.core.data.TimetableStore,
): String {
    val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return "无效的校历数据"
    val mode = obj.optString("mode", "new_table")
    val requestedTableName = obj.optString("tableName", "").trim()
    val payloadSemStart = obj.optString("semesterStart", "2026-08-31").trim()
    val payloadWeeks = obj.optInt("totalWeeks", 20).coerceIn(1, 30)
    val eventsArr = obj.optJSONArray("events") ?: return "缺少校历事件"

    val active = store.active
    val effectiveSemStartStr = sequenceOf(active.semesterStart, payloadSemStart)
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() && runCatching { LocalDate.parse(it) }.isSuccess }
        ?: LocalDate.of(2026, 8, 31).toString()
    val semStart = LocalDate.parse(effectiveSemStartStr)
    val effectiveTotalWeeks = maxOf(active.totalWeeks, payloadWeeks)

    data class GroupKey(
        val name: String,
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val color: Int,
        val note: String,
        val location: String,
    )
    val groupedWeeks = linkedMapOf<GroupKey, MutableSet<Int>>()

    for (i in 0 until eventsArr.length()) {
        val ev = eventsArr.optJSONObject(i) ?: continue
        val startDate = runCatching { LocalDate.parse(ev.optString("startDate")) }.getOrNull() ?: continue
        val endDate = runCatching { LocalDate.parse(ev.optString("endDate")) }.getOrNull() ?: startDate
        val title = ev.optString("title").trim()
        if (title.isBlank()) continue
        val detail = ev.optString("detail").trim()
        val category = ev.optString("category", "TEACHING")
        val startTime = ev.optString("startTime").trim()
        val endTime = ev.optString("endTime").trim()

        val (prefix, colorIdx, noteTag) = when (category) {
            "HOLIDAY" -> Triple("[放假] ", 1, "校历同步·放假")
            "EXAM" -> Triple("【考试】", 13, "校历同步·考试")
            "TEACHING" -> Triple("[校历] ", 5, "校历同步")
            else -> Triple("[校历] ", 0, "校历同步")
        }
        val keyBase = if (category == "EXAM") {
            TimetableExamDedup.canonicalExamName(title)
        } else if (title.startsWith("[") || title.startsWith("【")) {
            title
        } else {
            "$prefix$title"
        }
        val effectiveNoteTag = if (category == "EXAM" && startDate == endDate) {
            "$noteTag · $startDate"
        } else {
            noteTag
        }
        val loc = detail.ifBlank { "校历安排" }
        val (pStart, pEnd) = if (startTime.isNotBlank()) {
            matchPeriods(active, startTime, endTime)
        } else {
            val maxP = if (category == "EXAM") 2.coerceAtMost(active.periods.size.coerceAtLeast(1)) else 1
            1 to maxP
        }

        var cur = startDate
        while (!cur.isAfter(endDate)) {
            if (!cur.isBefore(semStart)) {
                val week = (ChronoUnit.DAYS.between(semStart, cur) / 7).toInt() + 1
                if (week in 1..effectiveTotalWeeks) {
                    val key = GroupKey(
                        name = keyBase,
                        day = cur.dayOfWeek.value,
                        startPeriod = pStart,
                        endPeriod = pEnd,
                        color = colorIdx,
                        note = effectiveNoteTag,
                        location = loc,
                    )
                    groupedWeeks.getOrPut(key) { linkedSetOf() }.add(week)
                }
            }
            cur = cur.plusDays(1)
        }
    }

    val existingPlusAccepted = active.courses.toMutableList()
    val generated = mutableListOf<Course>()
    groupedWeeks.forEach { (key, weeks) ->
        val candidate = Course(
            id = "cal_${java.util.UUID.randomUUID().toString().take(8)}",
            name = key.name,
            teacher = "华农校历",
            location = key.location,
            day = key.day,
            startPeriod = key.startPeriod,
            endPeriod = key.endPeriod,
            weeks = weeks.toSet(),
            color = key.color,
            note = key.note,
        )
        val dupIdx = TimetableExamDedup.findDuplicateIndex(existingPlusAccepted, candidate)
        if (dupIdx < 0) {
            generated += candidate
            existingPlusAccepted += candidate
        }
    }

    return if (mode == "new_table") {
        val mergedTimetable = active.copy(
            semesterStart = effectiveSemStartStr,
            totalWeeks = effectiveTotalWeeks,
            courses = active.courses + generated,
        )
        val created = store.add(
            name = requestedTableName.ifBlank { "${active.name}·含校历" },
            timetable = mergedTimetable,
        )
        "已生成并切换至新日程表「${created.name}」（含 ${generated.size} 项校历安排）"
    } else {
        if (generated.isEmpty()) {
            "当前课表已包含全部所选校历安排"
        } else {
            store.update {
                it.copy(
                    semesterStart = it.semesterStart.ifBlank { effectiveSemStartStr },
                    totalWeeks = maxOf(it.totalWeeks, effectiveTotalWeeks),
                    courses = it.courses + generated,
                )
            }
            "已向当前课表追加 ${generated.size} 项校历安排"
        }
    }
}

private fun removeCalendarFromTimetable(
    payloadJson: String,
    store: com.openschedule.core.data.TimetableStore,
): String {
    val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: JSONObject()
    val scope = obj.optString("scope", "all")
    val deleteTable = obj.optBoolean("deleteTable", false)
    val active = store.active

    fun isCalendarCourse(c: Course): Boolean =
        c.id.startsWith("cal_") || c.note.startsWith("校历")

    if (scope == "all") {
        if (deleteTable && active.name.contains("校历") && store.collection.value.items.size > 1) {
            val tableName = active.name
            if (store.delete(active.id)) {
                return "已删除含校历课表「$tableName」并切回原课表"
            }
        }
        val removedCount = active.courses.count { isCalendarCourse(it) }
        if (removedCount == 0) {
            return "当前课表中没有已同步的校历日程"
        }
        store.update { it.copy(courses = it.courses.filterNot(::isCalendarCourse)) }
        return "已从当前课表移除 $removedCount 项校历日程"
    }

    val dateStr = obj.optString("date").trim()
    val targetTitle = obj.optString("title").trim()
    val targetDate = if (dateStr.isBlank()) null else runCatching { LocalDate.parse(dateStr) }.getOrNull()
    if (dateStr.isNotBlank() && targetDate == null) return "日期格式无效：$dateStr"
    val targetWeek = if (targetDate != null) {
        val semStart = runCatching { LocalDate.parse(active.semesterStart) }.getOrNull()
            ?: return "当前课表未设置有效的学期开始日期，无法按周移除"
        if (targetDate.isBefore(semStart)) return "该日期早于当前学期，无法从课表移除"
        ((ChronoUnit.DAYS.between(semStart, targetDate) / 7).toInt() + 1)
            .takeIf { it in 1..active.totalWeeks }
            ?: return "该日期不在当前课表周次范围内"
    } else {
        null
    }
    val targetDay = targetDate?.dayOfWeek?.value

    var removed = 0
    val nextCourses = active.courses.mapNotNull { c ->
        val matchesItem = if (targetTitle.isNotBlank()) {
            (isCalendarCourse(c) || c.id.startsWith("exam_")) &&
                (c.name == targetTitle || c.name.endsWith(targetTitle))
        } else {
            isCalendarCourse(c)
        }
        if (!matchesItem) return@mapNotNull c
        if (targetDay != null && c.day != targetDay) return@mapNotNull c
        if (targetWeek != null && c.weeks.isNotEmpty() && targetWeek !in c.weeks) return@mapNotNull c

        if (targetWeek != null && c.weeks.size > 1 && targetWeek in c.weeks) {
            removed++
            c.copy(weeks = c.weeks - targetWeek)
        } else {
            removed++
            null
        }
    }
    if (removed == 0) return "当前日期暂无已同步到课表的校历/考试项"
    store.update { it.copy(courses = nextCourses) }
    return "已从当前课表移除 $removed 项日程"
}

private fun parseHmMinutes(hm: String): Int? {
    val parts = hm.split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return h * 60 + m
}

/** 当前整页状态快照：AnimatedContent 退出动画期间用它保持上一页仍按原内容渲染。 */
private data class ShellPageState(
    val key: String,
    val depth: Int,
    val destId: String = "",
    val yktOpen: Boolean = false,
    val openNativeId: String? = null,
    val openModuleId: String? = null,
    val wallpaperOpen: Boolean = false,
    val pluginSettingsId: String? = null,
)

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * 只对校外直连会超时的少数内网系统做前置提示。
 * 教育教学在线、门户、选课、考试、空教室、图书馆、校车、场馆、缴费、请假报修、健康运动等均可校外直接访问。
 */
private val campusIntranetOnlyHosts = setOf(
    "ykt.hzau.edu.cn",     // 校园卡
    "libroom.hzau.edu.cn", // 研讨间预约
    "zhsa.hzau.edu.cn",    // 智慧食安
)

private fun needsCampusIntranetUrl(url: String): Boolean {
    val uri = Uri.parse(url)
    val scheme = uri.scheme.orEmpty().lowercase()
    if (scheme != "http" && scheme != "https") return false
    val host = uri.host.orEmpty().lowercase()
    return host in campusIntranetOnlyHosts
}

private fun campusGateTitle(url: String): String {
    val host = Uri.parse(url).host.orEmpty().lowercase()
    return when {
        host == "ykt.hzau.edu.cn" -> "校园卡打不开"
        host == "portal-paas.hzau.edu.cn" -> "校园门户打不开"
        host == "jyjx.hzau.edu.cn" -> "教育教学在线打不开"
        host == "libseat.hzau.edu.cn" || host == "libroom.hzau.edu.cn" -> "图书馆系统打不开"
        host == "zhcg.hzau.edu.cn" -> "场馆预约打不开"
        host == "zizhu.hzau.edu.cn" || host == "sdgl.hzau.edu.cn" || host == "jccpay.hzau.edu.cn" -> "缴费系统打不开"
        host == "bx.hzau.edu.cn" || host == "bkxgxt.hzau.edu.cn" -> "学工系统打不开"
        host == "tygl.hzau.edu.cn" -> "健康运动打不开"
        host == "car.hzau.edu.cn" || host == "bus.hzau.edu.cn" -> "校车服务打不开"
        host == "lion.hzau.edu.cn" -> "空教室打不开"
        else -> "校内网站打不开"
    }
}

/** 内网入口连通性探测：能收到 HTTP 响应即视为可达；超时/连不上/403 视为校外不可达。 */
private fun campusUrlReachable(url: String): Boolean = runCatching {
    val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 3_000
        readTimeout = 3_000
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
    }
    try {
        val code = conn.responseCode
        code in 100..599 && code != 403
    } finally {
        conn.disconnect()
    }
}.getOrDefault(false)
