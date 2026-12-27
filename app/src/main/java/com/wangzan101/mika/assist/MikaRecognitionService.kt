// Copyright 2026 wangzan101. Apache-2.0. Adapted from Mika for XiaoU.
package com.wangzan101.mika.assist

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

class MikaRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, listener: Callback) {
        runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
    }
    override fun onStopListening(listener: Callback) = Unit
    override fun onCancel(listener: Callback) = Unit
}
