package com.openschedule.app

import androidx.compose.ui.graphics.Color
import com.openschedule.core.model.AppSettings
import com.openschedule.core.model.ThemeMode
import com.openschedule.core.ui.XiaouAccent
import com.openschedule.core.ui.XiaouAccentDark
import com.openschedule.core.ui.contrastRatio
import com.openschedule.core.ui.ensureAccentContrast
import com.openschedule.core.ui.onAccentColor
import com.openschedule.core.ui.parseHexColor
import com.openschedule.core.ui.toHexColor
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeColorTest {
    @Test
    fun parseAndFormatHexColor() {
        assertEquals(Color(0xFF2F6FD6), parseHexColor("#2F6FD6"))
        assertEquals(Color(0xFF2F6FD6), parseHexColor("2f6fd6"))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("#GGGGGG"))
        assertNull(parseHexColor(null))
        assertEquals("#2F6FD6", toHexColor(Color(0xFF2F6FD6)))
    }

    @Test
    fun customAccentIsAdjustedForReadabilityOnLightAndDark() {
        val lightBg = Color.White
        val darkBg = Color(0xFF0E1014)
        val lowContrastLight = Color(0xFFE8F0FF)
        val lowContrastDark = Color(0xFF223355)
        val readableLight = ensureAccentContrast(lowContrastLight, lightBg)
        val readableDark = ensureAccentContrast(lowContrastDark, darkBg)
        assertTrue(contrastRatio(readableLight, lightBg) >= 4.5f)
        assertTrue(contrastRatio(readableDark, darkBg) >= 4.5f)
    }

    @Test
    fun brandAccentsAlreadyPassContrastGate() {
        assertTrue(contrastRatio(ensureAccentContrast(XiaouAccent, Color.White), Color.White) >= 4.5f)
        assertTrue(contrastRatio(ensureAccentContrast(XiaouAccentDark, Color(0xFF0E1014)), Color(0xFF0E1014)) >= 4.5f)
    }

    @Test
    fun buttonTextOnAccentStaysReadableAcrossPalette() {
        val presets = listOf("#2F6FD6", "#7E57C2", "#26A69A", "#FFA726", "#FFEB3B", "#EC407A", "#111111")
        presets.forEach { hex ->
            val accent = parseHexColor(hex)
            assertNotNull(hex, accent)
            val text = onAccentColor(accent!!)
            assertTrue("$hex contrast ${contrastRatio(text, accent)}", contrastRatio(text, accent) >= 4.5f)
        }
    }

    @Test
    fun oldSettingsJsonStillDecodesWithNewDefaults() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val decoded = json.decodeFromString(
            AppSettings.serializer(),
            """{"themeMode":"DARK","weekStartDay":1}""",
        )
        assertEquals(ThemeMode.DARK, decoded.themeMode)
        assertNull(decoded.customAccentLight)
        assertNull(decoded.customAccentDark)
        assertEquals(false, decoded.reducedEffects)
        assertEquals(false, decoded.flatSurface)
    }

    @Test
    fun newSettingsFieldsRoundTrip() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val original = AppSettings(
            customAccentLight = "#2F6FD6",
            customAccentDark = "#8FBEFF",
            reducedEffects = true,
            flatSurface = true,
        )
        val encoded = json.encodeToString(AppSettings.serializer(), original)
        val decoded = json.decodeFromString(AppSettings.serializer(), encoded)
        assertEquals("#2F6FD6", decoded.customAccentLight)
        assertEquals("#8FBEFF", decoded.customAccentDark)
        assertTrue(decoded.reducedEffects)
        assertTrue(decoded.flatSurface)
    }
}
