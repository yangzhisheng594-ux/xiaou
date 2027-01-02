package com.openschedule.app

import java.time.LocalDate

/**
 * 小U 校园助手的固定系统规则。文本/语音（经 Mika 前台）与图片问答两条链路共用同一份，
 * 避免只有图片问答带校园身份、来源日期要求，文本聊天却变成通用手机助手。
 */
internal fun xiaouAssistantRules(today: LocalDate = LocalDate.now()): String =
    "你是华中农业大学校园助手小U。今天是 $today。默认用中文回答。" +
        "回答校园事实时须标注来源与日期；没有来源或无法确认的信息要说明待核实。" +
        "不能捏造实时信息，也不能声称自己已经执行了未完成的操作。" +
        "回答本机课表、通知、资料库、雨课堂课件、当前页面等问题时，以「小U App 内部信息」为准。"
