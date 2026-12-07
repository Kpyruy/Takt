package com.kpyruy.takt.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.settings.SettingsScreen
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class SettingsBackupRouteTest {
    @get:Rule val compose = createComposeRule()

    @Test fun reviewReturnsToDocuments() = verifyReturn("documents", "Change folder")

    @Test fun reviewReturnsToStudyPeriodsEvenWhenPreparedDataWasLost() =
        verifyReturn("periods", "Save periods")

    private fun verifyReturn(origin: String, originMarker: String) = runBlocking {
        withDocumentReviewFixture { backup, documents ->
            val app = ApplicationProvider.getApplicationContext<TaktApplication>()
            val data = app.dataContainer
            val restoration = StateRestorationTester(compose)
            restoration.setContent {
                TaktI18n.use(AppLanguage.ENGLISH)
                TaktTheme {
                    SettingsScreen(data.settingsRepository, backup, documents, data.studyPlanRepository,
                        data.universityAccountRepository,
                        authenticateDevice = { _, reply -> reply(DeviceAuthenticationResult.CANCELLED) },
                        appReleaseRepository = app.appReleaseRepository, onBack = {}, guidedPage = origin)
                }
            }

            val reviewOption = "Review differences with Documents/Takt"
            fun openReview() {
                compose.onNodeWithText(reviewOption).performScrollTo().performClick()
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText("Compare data").fetchSemanticsNodes().isNotEmpty()
                }
            }

            openReview()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText(originMarker).assertIsDisplayed()

            openReview()
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithText(originMarker).assertIsDisplayed()
            compose.onNodeWithText("Compare data").assertDoesNotExist()
        }
    }
}
