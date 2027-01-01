package com.openschedule.adapter.xiaou

import android.content.Context
import android.content.Intent
import com.openschedule.agent.AgentRuntimeStatus
import com.openschedule.agent.DefaultAssistantRole
import com.openschedule.agent.DeviceAccess
import com.wangzan101.mika.XiaouRuntimeBridge
import com.wangzan101.mika.assistant.AssistantRole

object XiaouAssistantRole : DefaultAssistantRole {
    override fun held(context: Context): Boolean = AssistantRole.held(context)

    override fun settingsIntent(context: Context): Intent = AssistantRole.settingsIntent(context)
}

object XiaouDeviceAccess : DeviceAccess {
    override suspend fun verifyShellIdentity(context: Context): Int? =
        checkShizukuIdentity(context.applicationContext)

    override fun runtimeStatus(context: Context): AgentRuntimeStatus {
        val s = XiaouRuntimeBridge.status(context.applicationContext)
        return AgentRuntimeStatus(s.state, s.percent, s.detail, s.installed, s.totalBytes)
    }

    override fun startRuntimeDownload(context: Context): Boolean =
        XiaouRuntimeBridge.start(context.applicationContext)
}