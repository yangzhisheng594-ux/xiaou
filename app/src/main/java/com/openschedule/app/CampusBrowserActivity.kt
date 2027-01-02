package com.openschedule.app

import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.R
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.model.ThemeMode
import com.openschedule.core.ui.OpenScheduleTheme

/**
 * 校园网页独立 Activity：WebView 有自己的 window/ViewRootImpl，彻底脱离主页面
 * liquidBackdropSource 的 RenderNode 录制子树，避免真实 Android View 被整页反复录制导致闪屏。
 */
class CampusBrowserActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_OPEN,
                R.anim.campus_browser_enter,
                R.anim.campus_browser_open_exit,
            )
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                R.anim.campus_browser_close_enter,
                R.anim.campus_browser_exit,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.campus_browser_enter, R.anim.campus_browser_open_exit)
        }
        val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
        if (url.isBlank()) {
            finish()
            return
        }
        val graph = (application as OpenScheduleApp).graph
        val initial = graph.settingsStore.settings.value
        val darkNow = when (initial.themeMode) {
            ThemeMode.SYSTEM -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        // 首帧背景跟主题走，避免启动瞬间白闪。
        window.setBackgroundDrawable(ColorDrawable(if (darkNow) 0xFF000000.toInt() else 0xFFF7F7F7.toInt()))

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
                val account by graph.campusAccountStore.account.collectAsStateWithLifecycle()
                CampusBrowser(
                    start = campusEntryUrl(url),
                    close = { closeWithTransition() },
                    autofillUsername = account.username,
                    autofillPassword = account.password,
                    casTgc = account.casTgc,
                    onCasTgc = { graph.campusAccountStore.putSharedKey(CampusAccountStore.KEY_CAS_TGC, it) },
                    onNeedTgc = { graph.campusAccountStore.ensureCasTgc() },
                )
            }
        }
    }

    private fun closeWithTransition() {
        finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.campus_browser_close_enter, R.anim.campus_browser_exit)
        }
    }

    companion object {
        const val EXTRA_URL = "campus_browser_url"
    }
}
