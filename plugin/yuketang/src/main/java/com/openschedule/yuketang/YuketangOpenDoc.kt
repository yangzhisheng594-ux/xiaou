package com.openschedule.yuketang

/**
 * 当前正在全屏查看的雨课堂课件（只在小U 进程内共享，供 AI 助手读取这一份课件的页图文字）。
 * 离开课件查看页时清空。
 */
data class YktOpenPresentation(
    val presentationId: String,
    val title: String,
    val course: String,
    val slideUrls: List<String>,
)

object YktOpenPresentationState {
    @Volatile
    var current: YktOpenPresentation? = null
}
