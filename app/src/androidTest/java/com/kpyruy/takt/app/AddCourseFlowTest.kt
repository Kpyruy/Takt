package com.kpyruy.takt.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.CourseGradingType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class AddCourseFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun newCourseSavesSelectedGradingTypeAndIconOnFirstInsert() {
        val data = (compose.activity.application as TaktApplication).dataContainer
        val language = data.settingsRepository.settings.value.language
        val code = "TEST_" + UUID.randomUUID().toString().take(8).uppercase()
        val sqlite = data.database.openHelper.writableDatabase
        sqlite.execSQL(
            """CREATE TRIGGER require_complete_manual_course BEFORE INSERT ON courses
               WHEN NEW.code = '$code' AND (NEW.gradingType != 'EXAM_LETTER' OR NEW.iconKey IS NOT 'Atom')
               BEGIN SELECT RAISE(ABORT, 'partial course insert'); END""",
        )
        try {
            runBlocking { data.settingsRepository.setLanguage(AppLanguage.ENGLISH) }
            compose.onNodeWithTag("root-add").performClick()
            compose.onNodeWithTag("global-add-COURSE").performClick()
            compose.onNodeWithTag("course-title").performTextInput("Мій предмет")
            compose.onNodeWithTag("course-code").performTextInput(code)
            compose.onNodeWithTag("course-credits").performTextInput("5")
            compose.onNodeWithText("Grade · A–FX").performScrollTo().performClick()
            compose.onNodeWithText("Exam · A–FX").performClick()
            compose.onNodeWithContentDescription("Physics atom").performScrollTo().performClick()
            compose.onNodeWithTag("save-course").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                runBlocking { data.studyPlanRepository.observeCourses().first().any { it.code == code } }
            }
            compose.activityRule.scenario.recreate()
            val saved = runBlocking { data.studyPlanRepository.observeCourses().first().single { it.code == code } }
            assertEquals(CourseGradingType.EXAM_LETTER, saved.gradingType)
            assertEquals("Atom", saved.iconKey)
        } finally {
            sqlite.execSQL("DROP TRIGGER require_complete_manual_course")
            runBlocking { data.settingsRepository.setLanguage(language) }
        }
    }
}
