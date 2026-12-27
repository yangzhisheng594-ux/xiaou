package com.openschedule.app

import android.content.Context
import android.content.Intent
import com.wangzan101.mika.ui.MainActivity as MikaMainActivity

/**
 * 打开 Mika 原版的小U 主界面：101 个 Agent 工具、手机自动化、语音与通话、终端/沙箱等都在里面。
 * 原先只用 xiaou 自写的纯聊天小U，没有接这些能力；入口统一改走这里。
 */
internal fun openXiaouAgent(context: Context, draft: String? = null) {
    val intent = Intent(context, MikaMainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!draft.isNullOrBlank()) putExtra(MikaMainActivity.EXTRA_DRAFT_TEXT, draft)
    }
    runCatching { context.startActivity(intent) }
}
