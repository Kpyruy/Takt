package com.kpyruy.takt.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.database.CourseEntity
import com.kpyruy.takt.core.model.*
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.subjects.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class ApprovedSubjectUiTest {
    @get:Rule val compose = createComposeRule()
    private val today = LocalDate.now()
    private val yesterday = today.minusDays(1)
    private val overdue = "Прострочено · " + yesterday.format(DateTimeFormatter.ofPattern("dd.MM"))

    @Test fun unfinishedGradedWorkShowsOverdueAndKeepsItsTagsAndResult() {
        compose.setContent {
            TaktI18n.use(AppLanguage.UKRAINIAN)
            TaktTheme { GradeItemRow(GradeItem("late", "FYZI_6B", "Протокол", GradeItemType.TEST, 0.0, 10.0,
                dueDate = yesterday, completed = false, requiredForExam = true, minimumPointsForExam = 5.0,
                durationMinutes = 45), {}, {}) }
        }
        compose.onNodeWithText(overdue).assertExists()
        compose.onNodeWithText("45 хв").assertExists()
        compose.onNodeWithText("Для допуску").assertExists()
        compose.onNodeWithText("Мінімум 5 б.").assertExists()
        compose.onNodeWithText("Макс. 10 б.").assertExists()
    }
    @Test fun completedGradedWorkIsNotOverdue() {
        compose.setContent {
            TaktI18n.use(AppLanguage.UKRAINIAN)
            TaktTheme { GradeItemRow(GradeItem("done", "FYZI_6B", "Тест", GradeItemType.TEST, 7.0, 10.0,
                dueDate = yesterday, completed = true), {}, {}) }
        }
        compose.onNodeWithText(overdue).assertDoesNotExist()
        compose.onNodeWithText("7 / 10 б.").assertExists()
    }
    @Test fun workDueTodayIsNotOverdue() {
        compose.setContent {
            TaktI18n.use(AppLanguage.UKRAINIAN)
            TaktTheme { GradeItemRow(GradeItem("today", "FYZI_6B", "Тест", GradeItemType.TEST, 0.0, 10.0,
                dueDate = today, completed = false), {}, {}) }
        }
        compose.onAllNodes(hasText("Прострочено", substring = true)).assertCountEquals(0)
    }
    @Test fun ordinaryTaskKeepsCompletionControlAndAdmissionWhileShowingOverdue() {
        compose.setContent {
            TaktI18n.use(AppLanguage.UKRAINIAN)
            TaktTheme { StudyTaskRow(StudyTask("late-task", "FYZI_6B", "Звіт", null, yesterday, false,
                requiredForExam = true), {}, {}, {}) }
        }
        compose.onNodeWithText(overdue).assertExists()
        compose.onNodeWithContentDescription("Виконано: Звіт").assertExists()
        compose.onNode(hasText("потрібно для допуску", substring = true)).assertExists()
    }
    @Test fun subjectTasksShowCompactAdmissionWithActualCompletedCount() {
        showSubject("tasks", failedWork = false)
        compose.onNodeWithText("1 / 2").assertExists()
        compose.onNodeWithText("Допуск до екзамену").assertExists()
        compose.onNodeWithText("Залишилась 1 робота").assertDoesNotExist()
    }
    @Test fun overviewShowsAdmissionStatusesOnTheRightWithOnlyTitleAndMinimum() {
        showSubject("overview", failedWork = true)
        val expected = mapOf("quiz" to "Зараховано", "late" to "Поріг балів не виконано",
            "waiting" to "Очікую оцінку", "new-task" to "Очікується")
        expected.forEach { (id, label) ->
            compose.onNodeWithTag("admission-work-$id").performScrollTo()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label))
            compose.onNodeWithText(label).assertDoesNotExist()
        }
        compose.onNodeWithTag("admission-work-quiz").assertTextEquals("Тест", "Мінімум 10 б.")
        compose.onNodeWithTag("admission-work-new-task").assertTextEquals("Нова робота")
        val title = compose.onNodeWithText("Нова робота", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val clock = compose.onNodeWithTag("admission-status-new-task", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue(clock.left >= title.right)
        org.junit.Assert.assertEquals(title.center.y, clock.center.y, 1f)
        val toggle = "Виконано: Нова робота"
        compose.onNodeWithContentDescription(toggle).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription(toggle) and isOn()).fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun unreachableTargetIsExplicitWhileOriginalExamInformationStaysVisible() {
        showSubject("exam", failedWork = true)
        compose.onNodeWithText("A поки недосяжна").assertExists()
        compose.onNodeWithText("Досяжний максимум").assertExists()
        compose.onNodeWithText("84 / 100").assertExists()
        compose.onNodeWithText("За семестр").assertExists()
        compose.onNodeWithText("Доступно на екзамені").assertExists()
        compose.onNodeWithText("Як досягти оцінки").assertDoesNotExist()
    }

    @Test fun overviewStartsAtFullPotentialWithNoPointBearingWork() {
        val data = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TaktApplication).dataContainer
        val courseId = runBlocking { data.studyPlanRepository.addCourse("No points", "EMPTYPTS", 1, 1) }
        try {
            compose.setContent {
                TaktTheme {
                    SubjectDetailScreen(data.studyPlanRepository, data.gradeRepository, data.scheduleRepository,
                        data.settingsRepository, data.studyContentRepository, data.examRepository, data.documentStore,
                        courseId = courseId, onBack = {})
                }
            }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("0/0").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("100%").assertIsDisplayed()
            runBlocking {
                data.gradeRepository.upsertItem(GradeItem("scored-loss", courseId, "Scored work", GradeItemType.TEST,
                    7.0, 10.0, completed = true))
            }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("70%").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("7/10").assertIsDisplayed()
        } finally {
            runBlocking { data.database.courseDao().deleteById(courseId) }
        }
    }

    private fun showSubject(tab: String, failedWork: Boolean) {
        val data = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TaktApplication).dataContainer
        data.database.clearAllTables()
        runBlocking {
            data.database.courseDao().insertAll(listOf(CourseEntity("approved", "FYZI_6B", "Фізика", 5, 3,
                "enrolled", "COMPULSORY", null, gradingType = "EXAM_LETTER")))
            data.gradeRepository.upsertItem(GradeItem("quiz", "approved", "Тест", GradeItemType.TEST, 14.0, 20.0,
                completed = true, requiredForExam = true, minimumPointsForExam = 10.0))
            data.gradeRepository.upsertItem(GradeItem("report", "approved", "Звіт", GradeItemType.LAB, 20.0, 20.0))
            data.gradeRepository.upsertItem(GradeItem("late", "approved", "Протокол", GradeItemType.LAB, 0.0, 10.0,
                dueDate = yesterday, completed = failedWork, requiredForExam = true, minimumPointsForExam = 5.0))
            data.gradeRepository.upsertItem(GradeItem("exam", "approved", "Екзамен", GradeItemType.EXAM, 0.0, 50.0,
                completed = false))
            data.examRepository.upsertExamInfo(ExamInfo("approved", "exam", today.plusMonths(2), LocalTime.of(9,0), LocalTime.of(11,0), "B-214"))
            if (tab == "overview") {
                data.gradeRepository.upsertItem(GradeItem("waiting", "approved", "Усна відповідь", GradeItemType.ORAL,
                    0.0, 10.0, completed = false, requiredForExam = true, awaitingResult = true))
                data.studyContentRepository.upsertTask(StudyTask("new-task", "approved", "Нова робота",
                    "Опис для редактора", today.plusDays(1), completed = false, requiredForExam = true))
            }
        }
        compose.setContent {
            TaktI18n.use(AppLanguage.UKRAINIAN)
            TaktTheme { Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                SubjectDetailScreen(data.studyPlanRepository, data.gradeRepository, data.scheduleRepository,
                    data.settingsRepository, data.studyContentRepository, data.examRepository, data.documentStore,
                    courseId = "approved", onBack = {}, initialTab = tab)
            } }
        }
        val ready = when (tab) { "tasks" -> "Протокол"; "overview" -> "Нова робота"; else -> "Цільова оцінка" }
        compose.waitUntil(10_000) { compose.onAllNodesWithText(ready).fetchSemanticsNodes().isNotEmpty() }
    }
}
