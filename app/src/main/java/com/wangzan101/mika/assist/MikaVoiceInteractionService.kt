// Copyright 2026 wangzan101. Apache-2.0. Adapted from Mika for XiaoU.
package com.wangzan101.mika.assist

import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession

class MikaVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() { super.onReady(); active = this }
    override fun onShutdown() { if (active === this) active = null; super.onShutdown() }
    companion object {
        @Volatile private var active: MikaVoiceInteractionService? = null
        fun showScreenAssist(): Boolean = active?.let { service ->
            runCatching { service.showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT) }.isSuccess
        } ?: false
    }
}
