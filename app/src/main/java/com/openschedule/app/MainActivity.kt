package com.openschedule.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.BuildConfig
import com.openschedule.core.data.PrivacyConsent
import com.openschedule.core.model.ThemeMode
import com.openschedule.core.ui.OpenScheduleTheme

class MainActivity : ComponentActivity() {

    private val requestedTab = mutableStateOf<String?>(null)
    private val requestedScreenshot = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 只在首次创建时消费启动 Intent；旋转、深色切换或进程恢复不应重复打开待办/助理，或复用已失效截图。
        if (savedInstanceState == null) {
            requestedTab.value = intent?.getStringExtra(EXTRA_OPEN_TAB)?.takeIf { it.isNotBlank() }
            requestedScreenshot.value = intent?.getStringExtra(EXTRA_ASSIST_SCREENSHOT)
        }

        val graph = (application as OpenScheduleApp).graph
        if (BuildConfig.ASSISTANT_FORM == "pocket") {
            val prefs = getSharedPreferences("xiaou_floating", MODE_PRIVATE)
            if (prefs.getBoolean("outside", false) && android.provider.Settings.canDrawOverlays(this)) {
                PocketOverlayService.start(this)
            }
        }

        setContent {
            val settings by graph.settingsStore.settings.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }

            OpenScheduleTheme(
                themeMode = settings.themeMode,
                accentLightHex = settings.customAccentLight,
                accentDarkHex = settings.customAccentDark,
                reducedEffects = settings.reducedEffects,
                flatSurface = settings.flatSurface,
            ) {
                // 隐私合规：首次启动先征得同意，同意后才进入主界面并开始匿名统计
                var consented by remember { mutableStateOf(PrivacyConsent.isAccepted(this@MainActivity)) }
                if (!consented) {
                    PrivacyConsentScreen(
                        onAgree = {
                            PrivacyConsent.accept(applicationContext)
                            Telemetry.install(applicationContext)
                            Thread({ CrashReporter.uploadPending(applicationContext) }, "xiaou-crash-upload").start()
                            consented = true
                        },
                        onExit = { finishAffinity() },
                    )
                } else {
                    AppShell(
                        graph = graph,
                        requestedDestination = requestedTab.value,
                        requestedScreenshotPath = requestedScreenshot.value,
                        onDestinationConsumed = { requestedTab.value = null; requestedScreenshot.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 新 Intent 完全取代上一次请求：只带待办入口的新通知不应复用上一张截图路径。
        requestedTab.value = intent.getStringExtra(EXTRA_OPEN_TAB)?.takeIf { it.isNotBlank() }
        requestedScreenshot.value = intent.getStringExtra(EXTRA_ASSIST_SCREENSHOT)
    }

    companion object {
        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_ASSIST_SCREENSHOT = "assist_screen_path"
    }
}
