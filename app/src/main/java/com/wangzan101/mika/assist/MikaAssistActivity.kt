// Copyright 2026 wangzan101. Apache-2.0. Adapted from Mika for XiaoU.
package com.wangzan101.mika.assist

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.openschedule.app.MainActivity

class MikaAssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == Intent.ACTION_ASSIST || intent.action == Intent.ACTION_VOICE_COMMAND) {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, "assistant"))
        }
        finish()
    }
}
