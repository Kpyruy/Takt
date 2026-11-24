package com.kpyruy.takt.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.SemesterPeriod
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.home.HomeScreen
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import org.junit.Rule
import org.junit.Test

class HomeDateHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun headerStaysOnTodayWhileTheSelectedDayChanges() {
        val today = LocalDate.now()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val anotherDay = if (today == monday) monday.plusDays(1) else monday
        val data = GuidedTourData(AppSettings(), today)
        fun setPeriod(period: SemesterPeriod) {
            data.planning.value = data.snapshot.copy(settings = data.settings.value.copy(semesterPeriods = mapOf(1 to period)))
        }
        setPeriod(SemesterPeriod(studyStart = monday.minusWeeks(2).plusDays(2), studyEnd = today))
        compose.setContent {
            TaktI18n.use(AppLanguage.ENGLISH)
            TaktTheme {
                HomeScreen(data.planning, data, data, {}, {}, true, {}, {}, {})
            }
        }
        val header = compose.onNodeWithTag("home-date-header")
        val strip = compose.onNodeWithTag("home-week-strip")
        val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
        fun assertHeader() {
            header.assertTextContains("Today")
            header.assertTextContains(today.format(dateFormat))
            header.assertTextContains("Teaching week 3")
        }
        fun assertSelected(date: LocalDate) {
            compose.onNodeWithTag("home-day-${date.toEpochDay()}").assertIsSelected()
        }

        assertHeader()
        assertSelected(today)
        compose.onNodeWithTag("home-lesson-tour-physics-0").assertExists()
        compose.onNodeWithTag("home-day-${anotherDay.toEpochDay()}").performClick()
        assertSelected(anotherDay)
        compose.onNodeWithTag("home-lesson-tour-physics-0").assertDoesNotExist()
        assertHeader()
        strip.performTouchInput { swipeLeft() }
        assertSelected(anotherDay.plusWeeks(1))
        assertHeader()
        header.performTouchInput { doubleClick() }
        assertSelected(today)
        compose.onNodeWithTag("home-lesson-tour-physics-0").assertExists()
        assertHeader()

        compose.runOnIdle {
            setPeriod(SemesterPeriod(studyStart = monday.minusWeeks(2), studyEnd = today.minusDays(1),
                examStart = today, examEnd = today.plusWeeks(1)))
        }
        header.assertTextContains(today.format(dateFormat))
        header.assert(!hasText("Teaching week", substring = true))
    }
}
