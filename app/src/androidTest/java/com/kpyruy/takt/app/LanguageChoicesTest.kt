package com.kpyruy.takt.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kpyruy.takt.core.model.*
import com.kpyruy.takt.core.ui.i18n.t
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class LanguageChoicesTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun changingAppLanguageKeepsCourseChoiceAndExposesUkrainianFallback() {
        val repo = (compose.activity.application as TaktApplication).dataContainer.settingsRepository
        val previous = repo.settings.value
        try {
            runBlocking {
                repo.setLanguage(AppLanguage.ENGLISH)
                repo.setCourseNameLanguage(CourseNameLanguage.SLOVAK)
            }
            compose.waitForIdle()
            compose.onNodeWithContentDescription(t(UiKey.TEXT_SETTINGS)).performClick()
            compose.onNodeWithText(t(UiKey.TEXT_LANGUAGE)).performScrollTo().performClick()
            compose.onNodeWithTag("language-UKRAINIAN").performClick()
            compose.waitUntil(5_000) { repo.settings.value.language == AppLanguage.UKRAINIAN }
            compose.onNodeWithTag("course-name-SLOVAK").assertIsSelected()
            compose.onNodeWithTag("course-name-FOLLOW_APP").performScrollTo().performClick()
            compose.waitUntil(5_000) { repo.settings.value.courseNameLanguage == CourseNameLanguage.FOLLOW_APP }
            compose.onNodeWithTag("course-fallback-SLOVAK").performScrollTo().performClick()
            compose.waitUntil(5_000) { repo.settings.value.ukrainianCourseNameFallback == CourseNameLanguage.SLOVAK }
            compose.onNodeWithTag("language-ENGLISH").performScrollTo().performClick()
            compose.waitUntil(5_000) { repo.settings.value.language == AppLanguage.ENGLISH }
            compose.onNodeWithTag("course-fallback-SLOVAK").assertDoesNotExist()
            compose.onNodeWithTag("course-name-FOLLOW_APP").assertIsSelected()
        } finally {
            runBlocking {
                repo.setLanguage(previous.language)
                repo.setCourseNameLanguage(previous.courseNameLanguage)
                repo.setUkrainianCourseNameFallback(previous.ukrainianCourseNameFallback)
            }
        }
    }
}
