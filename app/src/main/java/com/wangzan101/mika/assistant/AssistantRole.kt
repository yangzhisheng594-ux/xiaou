// Copyright 2026 wangzan101. Apache-2.0. Adapted from Mika for XiaoU.
package com.wangzan101.mika.assistant

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.provider.Settings

object AssistantRole {
    fun held(context: Context): Boolean = runCatching {
        context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
    }.getOrDefault(false)

    /**
     * 系统里选默认数字助理的那一页:先「辅助与语音输入」,没有就「默认应用」,都没有打开设置首页。
     * 各家把这一项放的位置不同,能打开哪一页就打开哪一页。
     */
    fun settingsIntent(context: Context): Intent = listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)
        .map { Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        .first { it.resolveActivity(context.packageManager) != null || it.action == Settings.ACTION_SETTINGS }
}
