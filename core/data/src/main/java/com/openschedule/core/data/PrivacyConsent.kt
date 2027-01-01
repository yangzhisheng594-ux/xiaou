package com.openschedule.core.data

import android.content.Context

/**
 * 隐私合规状态：首次启动必须明确点「同意并继续」后，才允许任何埋点/崩溃/静默失败上报；
 * 设置 → 隐私与合规 里可以分别关掉匿名统计与崩溃诊断，也可以整体撤回同意。
 */
object PrivacyConsent {

    /** 隐私政策版本：改动数据处理方式时 +1，旧同意自动失效，下次启动会重新征得同意。 */
    const val POLICY_VERSION = 1

    private const val PREFS = "xiaou_privacy"
    private const val KEY_ACCEPTED = "accepted_policy_version"
    private const val KEY_ANALYTICS = "analytics_enabled"
    private const val KEY_DIAGNOSTICS = "diagnostics_enabled"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAccepted(context: Context): Boolean =
        prefs(context).getInt(KEY_ACCEPTED, 0) >= POLICY_VERSION

    fun accept(context: Context) {
        prefs(context).edit().putInt(KEY_ACCEPTED, POLICY_VERSION).apply()
    }

    /** 撤回同意：清掉同意版本与两个开关，下次启动重新弹首次同意页。 */
    fun revoke(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACCEPTED)
            .remove(KEY_ANALYTICS)
            .remove(KEY_DIAGNOSTICS)
            .apply()
    }

    /** 匿名使用统计（启动/激活/功能名）；未同意时恒为 false。 */
    fun isAnalyticsEnabled(context: Context): Boolean =
        isAccepted(context) && prefs(context).getBoolean(KEY_ANALYTICS, true)

    fun setAnalyticsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ANALYTICS, enabled).apply()
    }

    /** 崩溃与故障诊断上报；未同意时恒为 false。 */
    fun isDiagnosticsEnabled(context: Context): Boolean =
        isAccepted(context) && prefs(context).getBoolean(KEY_DIAGNOSTICS, true)

    fun setDiagnosticsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DIAGNOSTICS, enabled).apply()
    }
}
