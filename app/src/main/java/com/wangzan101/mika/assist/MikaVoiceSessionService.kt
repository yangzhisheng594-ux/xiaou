// Copyright 2026 wangzan101. Apache-2.0. Adapted from Mika for XiaoU.
package com.wangzan101.mika.assist

import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

class MikaVoiceSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: android.os.Bundle?): VoiceInteractionSession = XiaoUScreenSession(this)
}
