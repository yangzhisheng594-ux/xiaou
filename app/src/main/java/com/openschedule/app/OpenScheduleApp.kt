package com.openschedule.app

import android.content.Context
import com.openschedule.BuildConfig
import com.openschedule.adapter.xiaou.XiaouHostApplication
import com.openschedule.adapter.xiaou.XiaouPersona
import com.openschedule.adapter.xiaou.XiaouPlatform
import com.openschedule.adapter.zhengfang.ZhengfangImporter
import com.openschedule.agent.AgentHost
import com.openschedule.agent.AgentPlatform
import com.openschedule.core.data.AnnouncementStore
import com.openschedule.core.data.AppLog
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.ExternalAdapterCatalog
import com.openschedule.core.data.NativePluginCatalog
import com.openschedule.core.data.NativePluginRuntime
import com.openschedule.core.data.PluginDataStore
import com.openschedule.core.data.PluginModuleStore
import com.openschedule.core.data.PluginRuntime
import com.openschedule.core.data.SettingsStore
import com.openschedule.core.data.TimetableStore
import com.openschedule.core.model.TimetableImporter
import com.openschedule.feature.home.WeatherStore
import java.io.File

class OpenScheduleApp : XiaouHostApplication() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        XiaouPersona.migrateLegacy(this)
        AgentHost.install(XiaouPlatform.create(this))
        AppLog.install(this)
        CrashReporter.install(this)
        graph = AppGraph(this)
        XiaouAppContext.install(this, graph)
        Thread({ CrashReporter.uploadPending(applicationContext) }, "xiaou-crash-upload").start()
        // 运营埋点：只报启动/激活/功能使用，后台线程发送，不参与启动关键路径
        Telemetry.install(this)
    }
}

/**
 * Hand-rolled dependency graph, for the same reason the hot-water client used
 * one: there are few objects and a long lifetime, and wiring them by hand keeps
 * the path from a screen to a file readable in one sitting.
 */
class AppGraph(context: Context) {

    /** 助手能力端口（由 :adapter:mika 实现）。 */
    val agent: AgentPlatform = AgentHost.of(context)
    val timetableStore = TimetableStore(context)
    val settingsStore = SettingsStore(context)
    val weatherStore = WeatherStore(context)
    val announcementStore = AnnouncementStore(context)
    internal val hotUpdates = HotUpdateStore(context)
    val campusAccountStore = CampusAccountStore(context)
    val moduleStore = PluginModuleStore(context)
    val externalAdapters = ExternalAdapterCatalog(context)

    /** Host for API v2 app modules; observes the module store and applies changes. */
    val pluginRuntime = PluginRuntime(
        dataDirectory = File(context.filesDir, "plugin-data"),
        modules = moduleStore.modules,
    ).also { it.start() }

    /** Loads third-party native plugin APKs and packaged DEX modules. */
    val nativePluginCatalog = NativePluginCatalog(context)
    val nativePlugins = NativePluginRuntime(
        context = context,
        catalog = nativePluginCatalog,
        dataStore = PluginDataStore(File(context.filesDir, "native-plugin-data")),
        hostVersion = BuildConfig.VERSION_NAME,
        modules = moduleStore.modules,
        moduleToggle = moduleStore::setEnabled,
        campusAccountStore = campusAccountStore,
    ).also {
        it.refresh()
        it.start()
    }

    /** Adapters compiled into this APK. Runtime ones come from [externalAdapters]. */
    val builtInImporters: List<TimetableImporter> = listOf(
        ZhengfangImporter(),
    )
}