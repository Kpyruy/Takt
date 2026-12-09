package com.kpyruy.takt.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kpyruy.takt.core.model.*
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class CalendarPolishTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun currentLanguageAndFixture() {
        runBlocking {
            val data = (compose.activity.application as TaktApplication).dataContainer
            data.settingsRepository.setLanguage(AppLanguage.UKRAINIAN)
            if (data.studyPlanRepository.observeCourses().first().isEmpty()) {
                data.studyPlanRepository.addCourse("Calendar check", "CAL", 6, 1)
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("root-navigation").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun periodArrowButtonsHaveAVisibleGapAndKeepTheirActions() {
        compose.onNodeWithText("Календар").performClick()
        val previous = compose.onNodeWithTag("calendar-previous-period")
        val next = compose.onNodeWithTag("calendar-next-period")
        previous.assertHasClickAction().assertIsDisplayed()
        next.assertHasClickAction().assertIsDisplayed()
        val gap = next.getUnclippedBoundsInRoot().left - previous.getUnclippedBoundsInRoot().right
        assertTrue("Calendar arrows need a small visible gap", gap >= 4.dp)
    }

    @Test fun dayWeekStripAndWeekPeriodArrowsChangeTheVisibleDates() {
        val today = LocalDate.now()
        compose.onNodeWithText("Календар").performClick()
        compose.onNodeWithTag("calendar-week-strip").performTouchInput { swipeLeft() }
        waitForSelectedDay(today.plusWeeks(1))
        compose.onNode(hasText("Тиждень") and hasClickAction()).performClick()
        compose.onNodeWithTag("calendar-week-strip").assertDoesNotExist()
        compose.onNodeWithContentDescription("Наступний період").performClick()
        val monday = today.plusWeeks(2).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        compose.onNodeWithTag("week-timetable-day-${monday.toEpochDay()}").assertExists()
    }

    @Test fun weekLayoutMenuAndDoubleTapReturnToToday() {
        val data = (compose.activity.application as TaktApplication).dataContainer
        val today = LocalDate.now()
        val originalLayout = runBlocking { data.settingsRepository.settings.first().weekLayout }
        try {
            compose.onNodeWithText("Календар").performClick()
            compose.onNodeWithTag("calendar-week-strip").performTouchInput { swipeLeft() }
            waitForSelectedDay(today.plusWeeks(1))
            compose.onNodeWithTag("calendar-view-week").performClick()
            compose.onNodeWithTag("calendar-view-week").performTouchInput { longClick() }
            compose.onNodeWithText("Список").performClick()
            compose.waitUntil(6_000) {
                runBlocking { data.settingsRepository.settings.first().weekLayout } == WeekLayout.COMPACT_LIST
            }
            compose.onNodeWithTag("calendar-view-week").performTouchInput { doubleClick() }
            compose.onNodeWithTag("calendar-view-day").performClick()
            waitForSelectedDay(today)
        } finally {
            runBlocking { data.settingsRepository.setWeekLayout(originalLayout) }
        }
    }

    @Test fun monthFollowsDragThenSettlesInTheRequestedDirection() {
        compose.onNodeWithText("Календар").performClick()
        compose.onNodeWithTag("calendar-view-month").performClick()
        val today = LocalDate.now()
        val current = java.time.YearMonth.from(today)
        val grid = compose.onNodeWithTag("month-grid")
        val currentPage = compose.onNodeWithTag("month-page-$current")
        val nextMonth = current.plusMonths(1)
        val initialRight = currentPage.fetchSemanticsNode().boundsInRoot.right
        grid.performTouchInput {
            down(centerRight - androidx.compose.ui.geometry.Offset(width * .05f, 0f))
            moveTo(center, delayMillis = 220)
        }
        assertTrue("The old page must move before release", currentPage.fetchSemanticsNode().boundsInRoot.right < initialRight)
        compose.onNodeWithTag("month-page-$nextMonth").assertIsDisplayed()
        grid.performTouchInput {
            moveTo(centerLeft + androidx.compose.ui.geometry.Offset(width * .05f, 0f))
            up()
        }
        compose.onNode(hasTestTag("month-day-${nextMonth.atDay(1).toEpochDay()}") and
            hasAnyAncestor(hasTestTag("month-page-$nextMonth"))).assertIsSelected()
        grid.performTouchInput { swipeRight() }
        val todayCell = compose.onNode(hasTestTag("month-day-${today.toEpochDay()}") and
            hasAnyAncestor(hasTestTag("month-page-$current")))
        todayCell.assertIsSelected()
        compose.onNodeWithTag("calendar-previous-period").performClick()
        compose.onNodeWithTag("month-page-${current.minusMonths(1)}").assertIsDisplayed()
        compose.onNodeWithTag("calendar-next-period").performClick()
        todayCell.assertIsSelected()
    }

    @Test fun monthShowsIndependentLessonWorkAndExamMarkers() {
        val data = (compose.activity.application as TaktApplication).dataContainer
        val today = LocalDate.now()
        val courseId = runBlocking { data.studyPlanRepository.observeCourses().first().first().id }
        val lessonId = "month-marker-lesson"
        val taskId = "month-marker-task"
        val examId = "month-marker-exam"
        runBlocking {
            data.scheduleRepository.upsertOneOffEvent(OneOffScheduleEvent(
                lessonId, courseId, "Marker seminar", today,
                LocalTime.of(10, 0), LocalTime.of(11, 0), type = OneOffScheduleEventType.EXTRA,
                lessonType = LessonType.SEMINAR,
            ))
            data.studyContentRepository.upsertTask(StudyTask(taskId, courseId, "Marker task", null, today, false))
            data.gradeRepository.upsertItem(GradeItem(examId, courseId, "Marker exam",
                GradeItemType.EXAM, 0.0, 40.0, dueDate = today, completed = false))
        }
        try {
            compose.onNodeWithText("Календар").performClick()
            compose.onNode(hasText("Місяць") and hasClickAction()).performClick()
            val epoch = today.toEpochDay()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("month-marker-lesson-$epoch", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("month-marker-work-$epoch", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("month-marker-exam-$epoch", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("Пари").assertExists()
            compose.onNodeWithText("Задачі").assertExists()
            compose.onNodeWithText("Іспити").assertExists()
        } finally {
            runBlocking {
                data.scheduleRepository.deleteOneOffEvent(lessonId)
                data.studyContentRepository.deleteTask(taskId)
                data.gradeRepository.deleteItem(examId)
            }
        }
    }

    @Test fun unlinkedImportedLessonAppearsInSubjectOverview() {
        val data = (compose.activity.application as TaktApplication).dataContainer
        val course = Course("uis:99:199", "UIS-NEXT-QA", "Predmet UIS QA", 5, 3,
            CourseStatus.ENROLLED, titleEn = "UIS next lesson fixture")
        val lesson = OneOffScheduleEvent("uis:550e8400-e29b-41d4-a716-446655440000", null,
            "UIS next lesson fixture", LocalDate.now().plusDays(1), LocalTime.of(13, 0), LocalTime.of(14, 0),
            room = "QA Room", type = OneOffScheduleEventType.BLOCK_ACTION, lessonType = LessonType.SEMINAR)
        try {
            runBlocking {
                data.studyPlanRepository.upsertImportedCourses(listOf(course))
                data.scheduleRepository.upsertOneOffEvent(lesson)
            }
            compose.onNodeWithText("Предмети").performClick()
            val subject = hasText(course.code, substring = true) and hasClickAction()
            compose.waitUntil(5_000) { compose.onAllNodes(subject).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(subject).performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Найближча пара").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("13:00–14:00", substring = true).assertExists()
        } finally {
            runBlocking {
                data.scheduleRepository.deleteOneOffEvent(lesson.id)
                data.database.courseDao().deleteById(course.id)
            }
        }
    }

    @Test fun examOnlyDateUsesTheScheduleInDayWeekListAndMonth() {
        val data = (compose.activity.application as TaktApplication).dataContainer
        val date = LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY))
        val courseId = runBlocking { data.studyPlanRepository.observeCourses().first().first().id }
        val previous = runBlocking { data.examRepository.observeExamInfo(courseId).first() }
        val originalLayout = runBlocking { data.settingsRepository.settings.first().weekLayout }
        val examTag = hasTestTag("calendar-exam-$courseId")
        val timeline = hasAnyAncestor(hasTestTag("day-timeline"))
        try {
            runBlocking {
                data.settingsRepository.setWeekLayout(WeekLayout.COMPACT_LIST)
                data.examRepository.upsertExamInfo(ExamInfo(courseId, null, date,
                    LocalTime.of(13, 0), LocalTime.of(14, 0), "Exam room"))
            }
            compose.onNodeWithText("Календар").performClick()
            compose.onNodeWithTag("calendar-day-${date.toEpochDay()}").performClick()
            compose.onNode(examTag and timeline).assertIsDisplayed()
                .assertTextContains("Екзамен · 13:00–14:00 · Exam room")
            compose.onNodeWithTag("calendar-empty-day").assertDoesNotExist()

            compose.onNodeWithTag("calendar-view-week").performClick()
            val weekDay = hasAnyAncestor(hasTestTag("week-list-day-${date.toEpochDay()}"))
            compose.onNode(examTag and weekDay).performScrollTo().assertIsDisplayed()
                .assertTextContains("Екзамен", substring = true)
            compose.onNode(hasText("Пар немає") and weekDay).assertDoesNotExist()

            compose.onNodeWithTag("calendar-view-month").performClick()
            compose.onNodeWithTag("month-marker-exam-${date.toEpochDay()}", useUnmergedTree = true).assertExists()
            compose.onNode(examTag and timeline).performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("subject-exam-date").assertExists()
        } finally {
            runBlocking {
                data.settingsRepository.setWeekLayout(originalLayout)
                if (previous == null) data.database.examDao().deleteExamInfo(courseId)
                else data.examRepository.upsertExamInfo(previous)
            }
        }
    }

    @Test fun homePeriodSelectionSurvivesLeavingHomeAndProgressHasNoNearestStep() {
        val data = (compose.activity.application as TaktApplication).dataContainer
        try {
            compose.onNodeWithTag("home-tasks-filter").performScrollTo().performClick()
            compose.onNodeWithTag("home-filter-period").performClick()
            compose.onNodeWithText("7 днів").performClick()
            compose.onNodeWithTag("home-filter-done").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Найближчі 7 днів").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(HomeWorkPeriod.SEVEN_DAYS,
                runBlocking { data.settingsRepository.settings.first().homeWorkFilter.period })
            compose.onNodeWithText("Навчання").performClick()
            compose.onNodeWithText("Прогрес").performClick().assertIsSelected()
            compose.onNodeWithText("Найближчий крок").assertDoesNotExist()
            // Root navigation deliberately ignores another tab switch inside 120 ms.
            android.os.SystemClock.sleep(130)
            compose.onNodeWithText("Сьогодні").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Найближчі 7 днів").fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            runBlocking { data.settingsRepository.setHomeWorkFilter(HomeWorkFilter()) }
        }
    }

    private fun waitForSelectedDay(date: LocalDate) {
        compose.waitUntil(6_000) {
            compose.onAllNodesWithTag("calendar-day-${date.toEpochDay()}")
                .fetchSemanticsNodes().any {
                    runCatching { it.config[SemanticsProperties.Selected] }.getOrDefault(false)
                }
        }
    }
}
