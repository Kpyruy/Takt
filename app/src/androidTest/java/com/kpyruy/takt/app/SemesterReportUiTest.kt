package com.kpyruy.takt.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.kpyruy.takt.core.data.*
import com.kpyruy.takt.core.model.*
import com.kpyruy.takt.core.ui.components.TaktGlassBackground
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.home.HomeScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SemesterReportUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun todayShowsBothMilestonesAndReopensTheSavedCardAndWeeklyHistory() {
        val today = LocalDate.now()
        val start = today.minusWeeks(12)
        val period = SemesterPeriod(start, today, today, today.plusWeeks(4))
        val language = TaktI18n.language
        TaktI18n.use(AppLanguage.ENGLISH)
        val data = GuidedTourData(AppSettings(themeMode = AppThemeMode.DARK), today)
        val context = ApplicationProvider.getApplicationContext<TaktApplication>()
        val store = SemesterReportStore(context)
        val courses = data.courses.take(3).mapIndexed { i, course ->
            course.copy(id = "uis:81742:${i + 1}", semester = 3, gradingType = CourseGradingType.EXAM_LETTER,
                officialGrade = if (i == 1) GradeLetter.B else course.officialGrade,
                fulfilledOn = if (i > 0) today else null)
        } + data.courses[2].copy(id = "uis:81742:6", semester = 2, fulfilledOn = null)
        val settings = data.settings.value.copy(currentSemester = 3, semesterPeriods = mapOf(3 to period))
        val plan = data.snapshot.copy(courses = courses, settings = settings, oneOffEvents = emptyList(),
            rules = courses.take(3).mapIndexed { i, course -> ScheduleRule("r$i", course.id, course.title,
                start.plusDays(i.toLong()).dayOfWeek, LocalTime.of(9, 0), LocalTime.of(10, 30), ScheduleRecurrence.WEEKLY) },
            exceptions = listOf(ScheduleException("off", "r0", start, ScheduleExceptionType.CANCELLED)),
            absences = listOf(LessonAbsence("r1", start.plusDays(1), false)),
            examInfos = listOf(ExamInfo(courses.first().id, null, today, null, null, null, 2)))
        val term = plan.reportTerms(today).first()
        val prefs = context.getSharedPreferences("semester_reports", 0)
        fun clean() = prefs.edit().remove("seen:${term.key}").remove("design:${term.key}").remove("weeks:${term.key}").apply()
        clean()
        fun await(tag: String): SemanticsNodeInteraction {
            compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            return compose.onNodeWithTag(tag).assertIsDisplayed()
        }
        try {
            data.planning.value = plan
            compose.setContent {
                TaktTheme(settings) {
                    TaktGlassBackground {
                        HomeScreen(data.planning, data, data, {}, {}, true, {}, {}, {}, reportGrades = data, allowReportInvite = true)
                    }
                }
            }
            await("report-invite")
            compose.onNodeWithText("Later").performClick()
            assertFalse(store.shouldInvite(term))
            val final = plan.copy(courses = listOf(courses.first().copy(status = CourseStatus.FULFILLED,
                officialGrade = GradeLetter.A, fulfilledOn = today)) + courses.drop(1))
            compose.runOnIdle { data.planning.value = final }
            await("report-open").performClick()
            await("report-story")
            compose.onNodeWithTag("report-chapter-0").performTouchInput { swipeLeft() }
            await("report-chapter-1")
            compose.onNodeWithTag("report-next").performClick()
            await("report-chapter-2")
            compose.onNodeWithTag("report-next").performClick()
            await("report-card")
            compose.onNodeWithText("EPIC", substring = true).assertExists()
            compose.onNodeWithTag("report-design").performScrollTo().performClick()
            compose.onNodeWithTag("report-color-2").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithTag("report-art-1").performScrollTo().performClick()
            compose.waitUntil { store.design(term) == 6 }
            compose.onNodeWithTag("report-close").performClick()
            await("semester-report").performClick()
            await("report-overview")
            compose.onNodeWithTag("report-week-0").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithTag("report-semester").performClick()
            await("report-term-2").performClick()
            compose.onNodeWithText("Semester 2").assertIsDisplayed()
            compose.onNodeWithTag("report-close").performClick()
            compose.onNodeWithTag("report-invite").assertDoesNotExist()
            await("semester-report").performClick()
            await("report-overview")
            compose.onNodeWithTag("report-tab-2").performClick()
            await("report-card")
            compose.onNodeWithTag("report-design").performScrollTo().performClick()
            compose.onNodeWithTag("report-color-2").performScrollTo().assertIsSelected()
            compose.onNodeWithTag("report-art-1").assertIsSelected()
            val archived = runBlocking {
                SemesterReportStore(context).weeks(final.copy(rules = emptyList()), term.copy(current = false), today.atStartOfDay())
            }
            assertEquals(1, archived.sumOf { it.cancelled })
            assertEquals(1, archived.sumOf { it.missed })
        } finally {
            clean()
            TaktI18n.use(language)
        }
    }
}
