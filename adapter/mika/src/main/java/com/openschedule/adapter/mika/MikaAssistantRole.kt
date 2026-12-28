package com.openschedule.adapter.mika

import android.content.Context
import android.content.Intent
import com.openschedule.agent.DefaultAssistantRole
import com.openschedule.agent.DeviceAccess
import com.wangzan101.mika.assistant.AssistantRole

object MikaAssistantRole : DefaultAssistantRole {
    override fun held(context: Context): Boolean = AssistantRole.held(context)

    override fun settingsIntent(context: Context): Intent = AssistantRole.settingsIntent(context)
}

object MikaDeviceAccess : DeviceAccess {
    override suspend fun verifyShellIdentity(context: Context): Int? =
        checkShizukuIdentity(context.applicationContext)
}