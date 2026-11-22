package com.kpyruy.takt.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kpyruy.takt.core.model.AppLanguage
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class HomeDateHeaderTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun headerFollowsSelectedDayAndDoubleTapReturnsFromAnotherWeek() {
        val settings = (compose.activity.application as TaktApplication).dataContainer.settingsRepository
        val language = runBlocking { settings.settings.first().language }
        try {
            runBlocking { settings.setLanguage(AppLanguage.ENGLISH) }
            val today = LocalDate.now()
            val anotherDay = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .let { if (it == today) it.plusDays(1) else it }
            val header = compose.onNodeWithTag("home-date-header")
            val strip = compose.onNodeWithTag("home-week-strip")
            val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
            fun assertDate(date: LocalDate) {
                header.assertTextContains(date.format(dateFormat))
                header.assertTextContains("Week ${date.get(WeekFields.ISO.weekOfWeekBasedYear())}")
                compose.onNodeWithTag("home-day-${date.toEpochDay()}").assertIsSelected()
            }

            assertDate(today)
            compose.onNodeWithTag("home-day-${anotherDay.toEpochDay()}").performClick()
            assertDate(anotherDay)
            header.assert(!hasText("Today"))
            strip.performTouchInput { swipeLeft() }
            assertDate(anotherDay.plusWeeks(1))
            header.performTouchInput { click() }
            assertDate(anotherDay.plusWeeks(1))
            header.performTouchInput { doubleClick() }
            assertDate(today)
        } finally {
            runBlocking { settings.setLanguage(language) }
        }
    }
}
