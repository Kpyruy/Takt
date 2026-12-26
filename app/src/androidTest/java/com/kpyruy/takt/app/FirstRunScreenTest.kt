package com.kpyruy.takt.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.ThemeFamily
import com.kpyruy.takt.core.data.UniversityAccountRepository
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

class FirstRunScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cancelledUnlockOffersBothWaysBackToDeviceAuthentication() {
        var requests = 0
        compose.setContent {
            TaktTheme { DeviceLockScreen(UiKey.TEXT_VERIFICATION_CANCELLED) { requests++ } }
        }
        compose.onNodeWithText(t(UiKey.TEXT_VERIFICATION_CANCELLED)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(t(UiKey.TEXT_UNLOCK)).performScrollTo().performClick()
        compose.onNodeWithText(t(UiKey.TEXT_USE_SCREEN_LOCK)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2, requests) }
    }

    @Test fun themePreviewAndOptionalTourLeadToOwnSetup() {
        var chosen: AppSettings? = null
        var startTour = false
        compose.setContent {
            FirstRunScreen(
                settings = AppSettings(language = AppLanguage.UKRAINIAN),
                universityAccountRepository = UniversityAccountRepository(InstrumentationRegistry.getInstrumentation().targetContext),
                authenticateDevice = { _, callback -> callback(com.kpyruy.takt.core.model.DeviceAuthenticationResult.CANCELLED) },
                onFinish = { settings, tour -> chosen = settings; startTour = tour },
                onRestore = { null },
            )
        }
        compose.onNodeWithText("Почати локально").performClick()
        compose.onNodeWithText("Твій Takt").assertExists()
        compose.onNodeWithTag("onboarding-color-open").performScrollTo().performClick()
        compose.onNodeWithTag("onboarding-color-PURPLE").performScrollTo().performClick()
        compose.onNodeWithTag("palette-popup-apply").performClick()
        compose.onNodeWithTag("onboarding-primary").performClick()
        compose.onNodeWithText("Як користуватися Takt?").assertExists()
        compose.onNodeWithTag("onboarding-uis").performClick()
        compose.onNodeWithTag("onboarding-primary").assertIsNotEnabled()
        compose.onNodeWithTag("onboarding-local").performClick()
        compose.onNodeWithTag("onboarding-primary").performClick()
        compose.onNodeWithText("Показати, що де?").assertExists()
        compose.onNodeWithText("Перед стартом розкладу").assertExists()
        compose.onNodeWithTag("onboarding-primary").performClick()
        compose.runOnIdle {
            org.junit.Assert.assertTrue(startTour)
            assertNotNull(chosen)
            assertEquals(ThemeFamily.PURPLE, chosen?.themeFamily)
        }
    }
}
