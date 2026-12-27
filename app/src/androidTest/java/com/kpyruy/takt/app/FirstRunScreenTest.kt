package com.kpyruy.takt.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import org.junit.Assert.assertFalse
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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

    @Test fun satellitesMoveAfterEntranceWhileLogoStaysStill() {
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent { TaktTheme { TaktOrbit() } }
            val orbit = compose.onNodeWithTag("takt-orbit")
            compose.mainClock.advanceTimeBy(800)
            val first = orbit.captureToImage().asAndroidBitmap()
            compose.mainClock.advanceTimeBy(2_000)
            val second = orbit.captureToImage().asAndroidBitmap()
            assertFalse(first.sameAs(second))
            fun center(frame: android.graphics.Bitmap) = android.graphics.Bitmap.createBitmap(
                frame, frame.width * 4 / 10, frame.height * 3 / 10, frame.width / 5, frame.height * 4 / 10)
            org.junit.Assert.assertTrue(center(first).sameAs(center(second)))
        } finally { compose.mainClock.autoAdvance = true }
    }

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
        compose.onNodeWithText("2 / 2").assertExists()
        compose.onNodeWithTag("uis-login").assertDoesNotExist()
        compose.onNodeWithTag("onboarding-back").performClick()
        compose.onNodeWithText("1 / 2").assertExists()
        compose.onNodeWithText("Твій Takt").assertExists()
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
