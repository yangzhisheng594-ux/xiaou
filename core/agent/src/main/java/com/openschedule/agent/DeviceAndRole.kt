package com.openschedule.agent

import android.content.Context
import android.content.Intent

interface DefaultAssistantRole {
    fun held(context: Context): Boolean
    fun settingsIntent(context: Context): Intent
}

interface DeviceAccess {
    /** 以只读方式核对 shell 服务身份：成功返回 0（Root）或 2000（ADB），否则 null。 */
    suspend fun verifyShellIdentity(context: Context): Int?
}