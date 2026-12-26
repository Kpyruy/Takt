package com.kpyruy.takt.app

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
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
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

class SemesterReportUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun gradeCellsAreSquareAndExportWritesTheSelectedCardWithoutControls() {
        val app = ApplicationProvider.getApplicationContext<TaktApplication>()
        val data = GuidedTourData(AppSettings())
        val courses = listOf(GradeLetter.A, GradeLetter.FX, null, null).mapIndexed { i, grade ->
            data.courses.first().copy(id = "badge-$i", officialGrade = grade,
                status = if (i == 2) CourseStatus.FULFILLED else CourseStatus.ENROLLED)
        }
        data.planning.value = data.snapshot.copy(courses = courses)
        val output = File.createTempFile("report", ".png", File(app.cacheDir, "uis_documents").apply { mkdirs() })
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>,
                    input: I, options: ActivityOptionsCompat?) {
                    val request = contract.createIntent(app, input)
                    assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.action)
                    assertEquals("image/png", request.type)
                    val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", output)
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
                }
            }
        }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    TaktTheme { HomeScreen(data.planning, data, data, {}, {}, true, {}, {}, {}, reportGrades = data) }
                }
            }
            compose.onNodeWithTag("semester-report").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("report-overview").fetchSemanticsNodes().isNotEmpty() }
            val cells = courses.map { course ->
                compose.onNodeWithTag("report-grade-${course.id}").performScrollTo().fetchSemanticsNode().boundsInWindow
            }
            cells.forEach { cell ->
                assertEquals(cells.first().width, cell.width, 1f)
                assertEquals(cell.width, cell.height, 1f)
                assertEquals(cells.first().right, cell.right, 1f)
            }
            compose.onNodeWithTag("report-tab-2").performClick()
            compose.onNodeWithTag("report-save").performScrollTo().performClick()
            compose.onNodeWithTag("report-save-png").performClick()
            compose.waitUntil(15_000) {
                output.length() > 0 && compose.onAllNodes(hasTestTag("report-save") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            val image = checkNotNull(BitmapFactory.decodeFile(output.path))
            assertEquals(1440, image.width)
            assertTrue(android.graphics.Color.alpha(image.getPixel(720, image.height / 2)) == 255)
            assertTrue(image.height > 1000)
            image.recycle()
        } finally {
            output.delete()
        }
    }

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
            compose.onNodeWithTag("report-card-face").performTouchInput {
                down(center)
                moveTo(percentOffset(.85f, .5f), delayMillis = 150L)
                advanceEventTime(200L)
                up()
            }
            compose.onNodeWithTag("report-design").performScrollTo().performClick()
            compose.onNodeWithTag("report-color-2").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithTag("report-art-1").performScrollTo().performClick()
            compose.waitUntil { store.design(term) == 6 }
            compose.onNodeWithTag("report-tab-1").performClick()
            await("report-story")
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
