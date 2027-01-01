package com.openschedule.adapter.xiaou

import android.content.Context
import com.openschedule.agent.AgentVoice
import com.openschedule.agent.AgentVoiceEvent
import com.openschedule.agent.AgentVoiceSession
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.voice.SpeechEngineSpec
import com.wangzan101.mika.voice.SpeechEvent
import com.wangzan101.mika.voice.SpeechFailure
import kotlinx.coroutines.flow.map

/** 把 Mika 的语音输入（系统识别 / 离线语音包 / 服务商转写）接成小U 的语音端口。 */
class XiaouVoice(context: Context) : AgentVoice {
    private val app = context.applicationContext as MikaApp

    override fun available(context: Context): Boolean = runCatching { app.voice.spec() !is SpeechEngineSpec.Unavailable }.getOrDefault(false)

    override fun start(context: Context, language: String): AgentVoiceSession {
        val session = app.voice.start(language)
        return object : AgentVoiceSession {
            override val events = session.events.map { event ->
                when (event) {
                    is SpeechEvent.Level -> AgentVoiceEvent("level", reason = event.value.toString())
                    is SpeechEvent.Partial -> AgentVoiceEvent("partial", text = event.stable + event.tail, stable = event.stable, tail = event.tail)
                    SpeechEvent.Converting -> AgentVoiceEvent("converting", text = "正在转成文字…")
                    is SpeechEvent.Final -> AgentVoiceEvent("final", text = event.text)
                    is SpeechEvent.Failed -> AgentVoiceEvent("failed", reason = reason(event.why))
                }
            }
            override fun release() = session.release()
            override fun cancel() = session.cancel()
        }
    }

    private fun reason(why: SpeechFailure): String = when (why) {
        SpeechFailure.NoPermission -> "没有录音权限，请允许小U 使用麦克风。"
        SpeechFailure.Busy -> "语音识别正忙，请稍后重试。"
        SpeechFailure.Network -> "语音识别需要联网，请检查网络。"
        SpeechFailure.MicUnavailable -> "麦克风不可用，可能被其他应用占用。"
        SpeechFailure.AudioError -> "录音出错，请检查系统麦克风开关。"
        is SpeechFailure.ServiceNoPermission -> "系统语音服务没有麦克风权限，请到系统设置里开启。"
        is SpeechFailure.Provider -> why.error.message ?: "语音识别服务失败。"
        is SpeechFailure.Unavailable -> when (why.why) {
            SpeechEngineSpec.Why.Off -> "语音输入已关闭。"
            SpeechEngineSpec.Why.NoSystemNoModel -> "手机没有可用的语音识别，请安装语音服务或语音包。"
            SpeechEngineSpec.Why.SystemGone, SpeechEngineSpec.Why.SystemNoResponse, SpeechEngineSpec.Why.SystemFailed -> "系统语音识别不可用，请检查语音服务。"
            SpeechEngineSpec.Why.ProviderGone -> "语音服务商配置已失效。"
            SpeechEngineSpec.Why.DoubaoNotConfigured -> "豆包语音未配置。"
            SpeechEngineSpec.Why.BailianNotConfigured -> "百炼语音未配置。"
            SpeechEngineSpec.Why.VoicePackMissing -> "语音包未安装，请先下载。"
            SpeechEngineSpec.Why.OnDeviceUnsupported -> "这台设备不支持本机语音识别。"
        }
    }
}