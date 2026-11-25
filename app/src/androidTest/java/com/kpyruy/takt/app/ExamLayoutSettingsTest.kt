package com.kpyruy.takt.app

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.data.SharedPreferencesAppSettingsRepository
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.model.ExamLayout
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.settings.SettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ExamLayoutSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun switchingLayoutUpdatesPreviewAndPersistsSelection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val application = context.applicationContext as TaktApplication
        val data = application.dataContainer
        val name = "exam-layout-test-${System.nanoTime()}"
        val settings = SharedPreferencesAppSettingsRepository(context, name)
        try {
            compose.setContent {
                TaktI18n.use(AppLanguage.ENGLISH)
                TaktTheme {
                    SettingsScreen(settings, data.backupRepository, data.documentStore, data.studyPlanRepository,
                        data.universityAccountRepository,
                        authenticateDevice = { _, result -> result(DeviceAuthenticationResult.CANCELLED) },
                        appReleaseRepository = application.appReleaseRepository, onBack = {})
                }
            }
            compose.onNodeWithText("Calendar and schedule", ignoreCase = true).performScrollTo().performClick()
            val timetable = compose.onNodeWithTag("week-layout-TIMETABLE").getUnclippedBoundsInRoot()
            val list = compose.onNodeWithTag("week-layout-COMPACT_LIST").getUnclippedBoundsInRoot()
            assertEquals(timetable.bottom - timetable.top, list.bottom - list.top)
            // Equal weight can round one segment up by a physical pixel.
            org.junit.Assert.assertTrue(kotlin.math.abs(((timetable.right - timetable.left) - (list.right - list.left)).value) <= 1f)
            val lecture = compose.onNodeWithText("Lecture", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center.y
            val listTop = compose.onNodeWithText("Mon · 2 classes", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center.y
            val listBottom = compose.onNodeWithText("09:00 Lecture", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center.y
            org.junit.Assert.assertTrue(lecture in listTop..listBottom)
            compose.onNodeWithTag("exam-layout-AGENDA").assertIsSelected()
            compose.onNodeWithText("Teaching week 10").assertExists()
            compose.onNodeWithTag("exam-layout-DATE_TILES").performScrollTo().performClick()
            compose.waitUntil(5_000) { settings.settings.value.examLayout == ExamLayout.DATE_TILES }
            compose.onNodeWithTag("exam-layout-DATE_TILES").assertIsSelected()
            compose.onNodeWithText("Teaching week").assertExists()
            compose.onNodeWithText("08:00–09:00").assertExists()
            assertEquals(ExamLayout.DATE_TILES, SharedPreferencesAppSettingsRepository(context, name).settings.value.examLayout)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
