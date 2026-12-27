package com.kpyruy.takt.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.AppThemeMode
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.TaktGlassBackground
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.theme.TaktTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DocumentNoticeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun connectUsesTheLightGlassCard() = checkNotice(AppThemeMode.LIGHT, DocumentNotice.CONNECT)
    @Test fun conflictUsesTheDarkGlassCard() = checkNotice(AppThemeMode.DARK, DocumentNotice.CONFLICT)

    private fun checkNotice(mode: AppThemeMode, notice: DocumentNotice) {
        val host = SnackbarHostState()
        var result: SnackbarResult? = null
        compose.setContent {
            TaktTheme(AppSettings(themeMode = mode)) {
                TaktGlassBackground(initialLoading = {}) {
                    // A transparent strip exposes the red layer beneath the animated host.
                    Box(Modifier.fillMaxSize().background(Color.Red), contentAlignment = Alignment.Center) {
                        SnackbarHost(host) { DocumentNoticeCard(it, it.visuals as DocumentNotice) }
                    }
                    LaunchedEffect(host) { result = host.showSnackbar(notice) }
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("document-notice").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(300)
        val pixels = compose.onNodeWithTag("document-notice").captureToImage().toPixelMap()
        val y = with(compose.density) { 36.dp.roundToPx() }
        for (inset in 6..22) {
            val x = pixels.width - with(compose.density) { inset.dp.roundToPx() }
            val color = pixels[x, y]
            assertTrue("Background leaked at $inset dp: $color", color.red - color.blue < 0.1f)
        }
        val connect = notice == DocumentNotice.CONNECT
        assertEquals(if (connect) SnackbarDuration.Long else SnackbarDuration.Indefinite, notice.duration)
        compose.onNodeWithText(t(if (connect) UiKey.TEXT_CONNECT else UiKey.TEXT_CHECK)).performClick()
        compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, result) }
    }
}
