package com.wangzan101.mika

import com.wangzan101.mika.settings.ProviderConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class XiaouAgentBridgeTest {
    @Test fun explicitProtocolWinsOverCustomBaseUrl() {
        assertEquals(
            ProviderConfig.Kind.Anthropic,
            XiaouAgentBridge.providerKind("CLAUDE", "https://relay.example.com/v1"),
        )
        assertEquals(
            ProviderConfig.Kind.Gemini,
            XiaouAgentBridge.providerKind("GEMINI", "https://relay.example.com/v1beta"),
        )
        assertEquals(
            ProviderConfig.Kind.OpenAiCompat,
            XiaouAgentBridge.providerKind("OPENAI", "https://api.openai.com/v1"),
        )
    }

    @Test fun legacyCallersStillFallBackToHost() {
        assertEquals(
            ProviderConfig.Kind.Anthropic,
            XiaouAgentBridge.providerKind("", "https://api.anthropic.com/v1"),
        )
        assertEquals(
            ProviderConfig.Kind.Gemini,
            XiaouAgentBridge.providerKind("", "https://generativelanguage.googleapis.com/v1beta"),
        )
        assertEquals(
            ProviderConfig.Kind.OpenAiCompat,
            XiaouAgentBridge.providerKind("", "https://api.deepseek.com/v1"),
        )
    }
}
