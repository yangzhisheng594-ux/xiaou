package com.wangzan101.mika

/**
 * 小U 宿主把自己的实时 App 信息喂给 Mika 前台的通道（课表、通知、资料库、已保存/当前打开的课件等）。
 * 小U 在 Application 启动时安装；未安装时为 null，Mika 原行为不变。
 */
internal object XiaouAppContextFeed {
    @Volatile
    var provider: (suspend (String) -> String?)? = null
}
