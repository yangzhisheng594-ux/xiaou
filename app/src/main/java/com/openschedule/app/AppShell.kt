package com.openschedule.app

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.animation.core.Animatable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.widget.Toast
import com.openschedule.R
import com.openschedule.app.widget.WidgetUpdater
import com.openschedule.core.data.Announcement
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.InstalledModule
import com.openschedule.core.data.PluginModuleStore
import com.openschedule.core.data.NativePluginRuntime
import com.openschedule.yuketang.YuketangScreen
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
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.abs
import kotlin.math.PI
import kotlinx.coroutines.delay
import com.openschedule.core.ui.LiquidGlassSurface
import com.openschedule.core.ui.LiquidGlassTabBar
import com.openschedule.core.ui.drawLiquidGlassLensBackdrop
import com.openschedule.core.ui.drawLiquidGlassLensRim
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.LocalWallpaperActive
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
import com.openschedule.core.ui.XiaouCream
import com.openschedule.core.ui.XiaouHoney
import com.openschedule.core.ui.XiaouInk
import com.openschedule.core.ui.XiaouYellow
import com.openschedule.core.ui.ScreenHeader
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
    val availableUpdate = (updateState as? UpdateState.Available)?.info
    val showUpdateDot = availableUpdate != null &&
        (availableUpdate.version != ignoredVersion ||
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

    LaunchedEffect(showUpdateDot, updateDialogDismissed, showOnboarding) {
        if (!showOnboarding && showUpdateDot && !updateDialogDismissed) {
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

    LaunchedEffect(requestedDestination) {
        val target = requestedDestination?.trim().orEmpty()
        if (target.isNotBlank() && target !in setOf("assistant", "todos")) {
            selectedId = target
            pluginSettingsId = null
            wallpaperOpen = false
            openModuleId = null
            openNativeId = null
            onDestinationConsumed()
        }
    }

    // Host event bridge: register cleanly per composition lifecycle so Activity recreation never duplicates handlers.
    DisposableEffect(graph.nativePlugins, context) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val pendingAddOutcomes = mutableListOf<AddCourseOutcome>()
        var activeToast: Toast? = null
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
                pendingAddOutcomes += outcome
                mainHandler.removeCallbacks(flushAddToast)
                mainHandler.postDelayed(flushAddToast, 90L)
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
                openNativeId = null
                openModuleId = null
                pluginSettingsId = null
                wallpaperOpen = false
                selectedId = "settings"
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_SYNC_EXAMS) {
                kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                    val res = graph.campusAccountStore.fetchExamsFromLion()
                    res.fold(
                        onSuccess = { arrJson ->
                            val count = runCatching { org.json.JSONArray(arrJson).length() }.getOrDefault(0)
                            graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_EXAMS_UPDATED)
                            WidgetUpdater.refreshAll(context)
                            activeToast?.cancel()
                            activeToast = Toast.makeText(
                                context,
                                if (count > 0) "已同步 $count 门个人考试到校历" else "暂无待考科目，已同步个人考试数据",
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
            mainHandler.removeCallbacks(flushAddToast)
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

    var browserUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var yktOpen by rememberSaveable { mutableStateOf(false) }
    val openDestination: (String) -> Unit = { id ->
        browserUrl = null
        selectedId = id
        pluginSettingsId = null
        wallpaperOpen = false
        openModuleId = null
        openNativeId = null
    }

    // The original widget canvas remains in feature/home. XiaoU uses the campus directory.
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()
    val campusAccount by graph.campusAccountStore.account.collectAsStateWithLifecycle()
    val autoImportPrefs = remember(context) { context.getSharedPreferences("xiaou_auto_import", Context.MODE_PRIVATE) }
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
                        Toast.makeText(context, "已自动导入课表：${imported.courses.size} 门课", Toast.LENGTH_LONG).show()
                    }.onFailure { err ->
                        if (toastOnFailure) {
                            Toast.makeText(context, "登录成功，但课表自动导入失败：${err.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(campusAccount.username, campusAccount.isAuthorized) {
        if (graph.timetableStore.active.courses.isEmpty()) autoImportTimetable(false, false)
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
    val assistant = rememberedViewModel(AssistantState::class.java, "xiaou") {
        AssistantState(context.applicationContext as android.app.Application)
    }
    var showTasks by rememberSaveable { mutableStateOf(false) }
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
    val launchTool: (String) -> Unit = { key ->
        when {
            key.startsWith("hzau.") -> openNativeId = key
            key in listOf("enroll", "evaluate") -> browserUrl = STUDY_URL
            key == "portal" -> browserUrl = PORTAL_URL
            key == "rain" -> yktOpen = true
            key == "card" -> browserUrl = CARD_URL
            key == "phone" -> browserUrl = PHONE_URL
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
                    } }, refreshing, campusStatus, showTasks, scores.unread, { browserUrl = it }) { showTasks = false }
            },
        ),
        PluginDestination(
            id = "guide", label = "办事指南", iconKey = "list", defaultOrder = 7,
            content = { GuideList({ openDestination("home") }, { browserUrl = it }, { assistant.ask(it) }) },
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
                    onOpenImport = { startImport = true; openDestination("manage") },

                    onLogin = { openDestination("settings") },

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
                    onOpenSettings = { selectedId = "settings" },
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
                        selectedId = "settings"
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
                    assistantQuickSettings = { AssistantSettings(assistant, launchTool, quickOnly = true) },
                    assistantAdvancedSettings = { AssistantSettings(assistant, launchTool) },
                    brandHeader = { BrandProfileCard() },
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

    BackHandler(enabled = pluginSettingsId != null) {
        pluginSettingsId = null
    }
    BackHandler(enabled = openModuleId != null) {
        openModuleId = null
    }
    BackHandler(enabled = openNativeId != null) {
        openNativeId = null
    }
    BackHandler(
        enabled = pluginSettingsId == null &&
            navSlots.none { it.id == active.id } &&
            openModuleId == null && openNativeId == null && browserUrl == null && !yktOpen && active.id != "home",
    ) {
        selectedId = if (active.id == "manage") "timetable" else "home"
    }
    BackHandler(enabled = yktOpen) {
        yktOpen = false
    }
    BackHandler(enabled = wallpaperOpen) {
        wallpaperOpen = false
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .liquidBackdropSource(liquidBackdrop)
                    .background(MaterialTheme.colorScheme.background),
            ) {
            // 奶白画布上的暖黄/蜜桃柔光，给玻璃底栏和纸面卡提供品牌氛围
            val ambientDark = LocalIsDarkTheme.current
            Canvas(Modifier.matchParentSize()) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            XiaouYellow.copy(alpha = if (ambientDark) 0.10f else 0.20f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.92f, size.height * 0.06f),
                        radius = size.width * 0.92f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFFB570).copy(alpha = if (ambientDark) 0.05f else 0.10f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.02f, size.height * 0.74f),
                        radius = size.width * 0.95f,
                    ),
                )
            }
            WallpaperBackground(wallpaperFile)
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            ) {
            Scaffold(
                containerColor = Color.Transparent,
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    when {
                        yktOpen -> YuketangScreen { yktOpen = false }
                        browserUrl != null -> CampusBrowser(browserUrl!!) { browserUrl = null }
                        openNativeId != null -> {
                            val plugin = nativePlugins.firstOrNull { it.id == openNativeId }
                            NativePluginScreen(
                                plugin = plugin,
                                onCreateView = { screenId ->
                                    graph.nativePlugins.createScreenView(
                                        openNativeId!!,
                                        screenId,
                                        context,
                                    )
                                },
                                onRetry = { graph.nativePlugins.refresh() },
                                onBack = {
                                    openNativeId = null
                                    WidgetUpdater.refreshAll(context)
                                },
                            )
                        }

                        openModuleId != null -> {
                            ModuleScreen(
                                pluginId = openModuleId!!,
                                screen = openModuleScreen?.screen,
                                onAction = { action ->
                                    graph.pluginRuntime.dispatchAction(openModuleId!!, action)
                                },
                                onBack = { openModuleId = null },
                            )
                        }

                        wallpaperOpen -> {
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

                        pluginSettingsId == "timetable" -> {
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

                        pluginSettingsId == "hotwater" ->
                            HotWaterSettingsScreen(onBack = { pluginSettingsId = null })

                        pluginSettingsId == "scores" ->
                            ScoresSettingsScreen(onBack = { pluginSettingsId = null })
                        else -> active.content()
                    }
                }
            }
            }
            }
            FloatingNav(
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
                    openDestination(id)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
            )


            if (!showOnboarding && active.id != "games") {
                AssistantOverlay(assistant, graph, launchTool)
                SkillControls(assistant, { key -> openDestination("home"); launchTool(key) }, Modifier.align(Alignment.TopCenter))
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
        }
    }

    if (autoUpdateDialogOpen) {
        AutoUpdatePromptDialog(
            state = updateState,
            currentVersion = updateViewModel.currentVersion,
            onDownload = updateViewModel::download,
            onInstall = {
                if (!updateViewModel.install()) {
                    Toast.makeText(context, "无法启动安装器，请允许安装未知应用", Toast.LENGTH_SHORT).show()
                }
            },
            onIgnore = {
                updateViewModel.ignoreCurrentUpdate()
                autoUpdateDialogOpen = false
                updateDialogDismissed = true
            },
            onDismiss = {
                autoUpdateDialogOpen = false
                updateDialogDismissed = true
            },
        )
    }

    announcementToShow?.let { announcement ->
        AnnouncementDialog(
            announcement = announcement,
            openSource = { browserUrl = it },
            onDismiss = {
                graph.announcementStore.markRead(announcement.id)
                announcementToShow = null
            },
        )
    }
}

@Composable
private fun AutoUpdatePromptDialog(
    state: UpdateState,
    currentVersion: String,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onIgnore: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("发现新版本 ${state.info.version}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "当前版本 v$currentVersion",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.info.notes.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = state.info.notes,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = onDownload) { Text("立即下载") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onIgnore) { Text("48h 忽略") }
                    TextButton(onClick = onDismiss) { Text("稍后") }
                }
            },
        )

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("正在下载更新") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "已完成 ${(state.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("后台下载") }
            },
        )

        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("更新包已就绪") },
            text = {
                Text(
                    if (state.verified) "已完成 SHA-256 校验，可立即安装 ${state.info.version}。" else "已下载 ${state.info.version}。",
                )
            },
            confirmButton = {
                Button(onClick = onInstall) { Text("立即安装") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("稍后") }
            },
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("下载失败") },
            text = { Text(state.message) },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("关闭") }
            },
        )

        else -> Unit
    }
}

@Composable
private fun NativePluginScreen(
    plugin: NativePluginRuntime.PluginInfo?,
    onCreateView: (String) -> android.view.View?,
    onRetry: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val screens = plugin?.screens.orEmpty()
    var selected by rememberSaveable(plugin?.id) { mutableStateOf(0) }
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
                .padding(top = 12.dp, bottom = LocalFloatingNavSpace.current + 24.dp),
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
            if (loaded != null) frame = loaded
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
private fun BrandProfileCard() {
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 10.dp)
            .shadow(
                elevation = 8.dp,
                shape = shape,
                clip = false,
                ambientColor = Color(0x24B98A00),
                spotColor = Color(0x2EB98A00),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFFFFE75C), XiaouYellow, Color(0xFFFFCB00))))
            .border(1.dp, Color.White.copy(alpha = 0.55f), shape),
    ) {
        Box(Modifier.matchParentSize()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(170.dp)
                    .offset(x = 46.dp, y = (-62).dp)
                    .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.38f), Color.Transparent))),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.nailong_avatar),
                contentDescription = "小U",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("小U", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, color = XiaouInk)
                Spacer(Modifier.height(2.dp))
                Text("你的华农校园搭子", fontSize = 13.sp, color = XiaouInk.copy(alpha = 0.72f))
            }
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(19.dp), tint = XiaouInk)
            }
        }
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
) {
    val isDark = LocalIsDarkTheme.current
    val accent = LocalBrandAccent.current
    val idleColor = if (isDark) Color.White.copy(alpha = 0.64f) else XiaouInk.copy(alpha = 0.56f)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val backdrop = LocalLiquidBackdrop.current
    val selectedSlot = slots.indexOfFirst { it.id == activeId }
    var prevSlot by remember { mutableIntStateOf(if (selectedSlot >= 0) selectedSlot else 0) }
    var fromSlot by remember { mutableIntStateOf(prevSlot) }
    var toSlot by remember { mutableIntStateOf(prevSlot) }
    val morph = remember { Animatable(1f) }
    val ripple = remember { Animatable(1f) }
    LaunchedEffect(selectedSlot) {
        if (selectedSlot < 0 || selectedSlot == prevSlot) return@LaunchedEffect
        fromSlot = prevSlot
        toSlot = selectedSlot
        prevSlot = selectedSlot
        morph.stop()
        ripple.stop()
        morph.snapTo(0f)
        ripple.snapTo(0f)
        launch { morph.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 560f)) }
        launch {
            delay(90)
            ripple.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        }
    }
    val pillAlpha by animateFloatAsState(
        targetValue = if (selectedSlot >= 0) 1f else 0f,
        animationSpec = tween(160),
        label = "navPillAlpha",
    )
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(170),
        label = "navPress",
    )
    val barRenderer = remember { LiquidFusionRenderer() }
    val pillRenderer = remember { LiquidFusionRenderer() }
    val pillShadowPaint = rememberSoftShadowPaint(6f)
    var barCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val navOpacity = opacity.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val down = event.changes.any { it.pressed }
                        if (down != pressed) pressed = down
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = RoundedCornerShape(32.dp),
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.10f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.38f else 0.16f),
                )
                .onGloballyPositioned { barCoords = it },
        ) {
            val slotW = maxWidth / slots.size.coerceAtLeast(1)
            // 底座：真实采样页面背景 RenderNode，低乳白着色 + 深模糊 + 内沿折射/色散
            Canvas(Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val style = LiquidFusionStyle(
                    blurPx = (3.2f + 2.4f * press).dp.toPx(),
                    lensHeightPx = (21f + 8f * press).dp.toPx(),
                    lensAmountPx = (23f + 10f * press).dp.toPx(),
                    dispersion = 0.15f + 0.06f * press,
                    saturation = 1.38f,
                    depthEffect = 0.42f + 0.12f * press,
                    paddingPx = 24.dp.toPx(),
                    fusionPx = 0f,
                    tintAlpha = (0.015f + 0.045f * navOpacity).coerceIn(0.015f, 0.06f),
                    rimAlpha = 0.96f,
                    glow = 0.18f + 0.16f * press,
                )
                drawFusedLiquidGlass(
                    backdrop = backdrop,
                    renderer = barRenderer,
                    owner = barCoords,
                    lobes = listOf(LiquidLobe(w / 2f, h / 2f, w / 2f, h / 2f)),
                    style = style,
                    fallbackAlpha = (0.52f + 0.26f * navOpacity).coerceIn(0.52f, 0.78f),
                )
            }
            // 选中胶囊：提前融合（尾滴+smooth-min 液桥）→ 弹簧回弹 → 统一折射
            Canvas(Modifier.matchParentSize()) {
                val alpha = pillAlpha
                if (alpha <= 0.01f) return@Canvas
                val sw = slotW.toPx()
                val cy = size.height / 2f
                val restW = sw - 6.dp.toPx()
                val restH = 50.dp.toPx()
                val startCx = sw * (fromSlot + 0.5f)
                val endCx = sw * (toSlot + 0.5f)
                val switching = fromSlot != toSlot
                val rawT = morph.value
                val progress = rawT.coerceIn(0f, 1f)
                val travelT = if (switching) {
                    val clamped = rawT.coerceIn(0f, 1.25f)
                    if (clamped <= 1f) clamped else 1f + (clamped - 1f) * 0.55f
                } else 1f

                val rp = ripple.value
                if (switching && rp > 0.002f && rp < 0.998f) {
                    val r0 = restH * 0.55f
                    for (k in 0..1) {
                        val pk = (rp * 1.22f - k * 0.22f).coerceIn(0f, 1f)
                        if (pk <= 0.01f || pk >= 0.99f) continue
                        val rr = r0 * (0.72f + 1.34f * pk)
                        val a = (1f - pk) * (if (k == 0) 0.38f else 0.16f) * alpha
                        val stroke = (1f - k * 0.2f).dp.toPx()
                        drawCircle(
                            color = Color(0xFFFFE08A).copy(alpha = a * 0.55f),
                            radius = rr,
                            center = Offset(endCx, cy),
                            style = Stroke(width = stroke * 2.4f),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = a * 0.92f),
                            radius = rr,
                            center = Offset(endCx, cy),
                            style = Stroke(width = stroke),
                        )
                    }
                }

                val cx = startCx + (endCx - startCx) * travelT
                val stretchEnv = if (switching) sin(progress * PI.toFloat()).coerceAtLeast(0f) else 0f
                val overshoot = if (switching) (rawT - 1f).coerceAtLeast(0f) else 0f
                val cw = restW * (1f + 0.16f * stretchEnv + 0.80f * overshoot) * (1f + 0.018f * press)
                val ch = restH * (1f - 0.080f * stretchEnv - 0.35f * overshoot) * (1f + 0.012f * press)
                val left = cx - cw / 2f
                val top = cy - ch / 2f
                val radius = ch / 2f

                val tailScale = if (switching) liquidTailScale(progress) else 0f
                val tailHalfW = restW * 0.5f * tailScale
                val tailHalfH = restH * 0.5f * tailScale
                val tailActive = switching && tailScale > 0.08f
                val maxTrail = restW * 0.82f
                val tailCx = if (endCx >= startCx) maxOf(startCx, cx - maxTrail) else minOf(startCx, cx + maxTrail)
                val gap = abs(cx - tailCx) - (cw * 0.5f + tailHalfW)
                val fusionK = if (tailActive) {
                    liquidFusionK(gapPx = gap, minPx = 14.dp.toPx(), maxPx = 34.dp.toPx())
                } else 0f
                val lobes = buildList {
                    add(LiquidLobe(cx, cy, cw * 0.5f, ch * 0.5f))
                    if (tailActive) add(LiquidLobe(tailCx, cy, tailHalfW, tailHalfH))
                }

                drawLiquidSoftShadow(
                    paint = pillShadowPaint,
                    x = left, y = top, w = cw, h = ch, radiusPx = radius,
                    offsetY = (2.2f + 0.8f * press).dp.toPx(),
                    alpha = alpha * (0.18f + 0.10f * press),
                )

                val style = LiquidFusionStyle(
                    blurPx = (0.6f + 0.8f * press).dp.toPx(),
                    lensHeightPx = (19f + 8f * press).dp.toPx(),
                    lensAmountPx = (22f + 10f * press).dp.toPx(),
                    dispersion = 0.22f + 0.08f * press,
                    saturation = 1.56f,
                    depthEffect = 0.50f + 0.15f * press,
                    paddingPx = 24.dp.toPx(),
                    fusionPx = fusionK,
                    tintAlpha = (0.012f + 0.022f * navOpacity + 0.03f * press) * alpha,
                    rimAlpha = 1.0f * alpha,
                    glow = (0.30f + 0.22f * press) * alpha,
                )
                drawFusedLiquidGlass(
                    backdrop = backdrop,
                    renderer = pillRenderer,
                    owner = barCoords,
                    lobes = lobes,
                    style = style,
                    fallbackAlpha = 0.66f * alpha,
                    layerAlpha = alpha,
                )
                // 选中态覆一层极淡的奶龙黄釉光，呼应 Logo 品牌色
                drawRoundRect(
                    color = if (isDark) Color(0xFFFFD84D).copy(alpha = 0.15f)
                    else XiaouYellow.copy(alpha = 0.26f),
                    topLeft = Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(cw, ch),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(slots.map { it.id }, activeId, maxWidth) {
                        if (slots.size <= 1) return@pointerInput
                        val sw = with(density) { maxWidth.toPx() / slots.size }
                        val baseCx = sw * ((if (selectedSlot >= 0) selectedSlot else 0) + 0.5f)
                        var dragTotal = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragTotal = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                dragTotal += amount
                            },
                            onDragEnd = {
                                val target = ((baseCx + dragTotal) / sw).roundToInt().coerceIn(0, slots.lastIndex)
                                if (target != selectedSlot && slots.getOrNull(target) != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(slots[target].id)
                                }
                            },
                            onDragCancel = {},
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                slots.forEach { slot ->
                    val destination = destinations.firstOrNull { it.id == slot.id }
                    val selected = slot.id == activeId
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) accent else idleColor,
                        animationSpec = tween(durationMillis = 240),
                        label = "navContent",
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.05f else 1f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "navIconScale",
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(interactionSource = interactionSource, indication = null) {
                                if (!selected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(slot.id)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box {
                            Icon(
                                imageVector = NavIcons.icon(
                                    slot.iconKey.ifBlank { destination?.iconKey ?: "apps" },
                                ),
                                contentDescription = buildString {
                                    append(slot.label.ifBlank { destination?.label ?: slot.id })
                                    if (slot.id in badgedIds) append("，有可用更新")
                                },
                                tint = contentColor,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                        translationY = if (selected) -1.dp.toPx() else 0f
                                    },
                            )
                            if (slot.id in badgedIds) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-2).dp)
                                        .size(7.dp)
                                        .background(MaterialTheme.colorScheme.error, CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = slot.label.ifBlank { destination?.label ?: slot.id },
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
            }
        }
    }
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
    val effectiveSemStartStr = active.semesterStart.ifBlank { payloadSemStart }
    val semStart = runCatching { LocalDate.parse(effectiveSemStartStr) }.getOrNull()
        ?: LocalDate.of(2026, 8, 31)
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
    val targetDate = runCatching { LocalDate.parse(dateStr) }.getOrNull()
    val targetWeek = if (targetDate != null && active.semesterStart.isNotBlank()) {
        val semStart = runCatching { LocalDate.parse(active.semesterStart) }.getOrNull()
        if (semStart != null && !targetDate.isBefore(semStart)) {
            ((ChronoUnit.DAYS.between(semStart, targetDate) / 7).toInt() + 1).takeIf { it in 1..active.totalWeeks }
        } else {
            null
        }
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
