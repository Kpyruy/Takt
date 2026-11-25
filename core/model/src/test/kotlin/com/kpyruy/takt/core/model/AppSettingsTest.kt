package com.kpyruy.takt.core.model

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class AppSettingsTest {
    private val oddDate = LocalDate.of(2026, 9, 21)

    @Test fun restoredActiveStudySemesterPrecedesRetakesAndStaleManualSelectionOffline() {
        val retake = Course("retake", "RET", "Retake", 5, 5, CourseStatus.ENROLLED)
        val hub = StudentHubSnapshot(studies = listOf(
            StudentStudy("current", "Current", active = true, currentSemester = 3),
            StudentStudy("archive", "Archive", active = false, currentSemester = 7),
        ), currentStudyId = "current", viewedStudyId = "archive")
        val manual = AppSettings(currentSemester = 5)
        assertEquals(5, manual.effectiveCurrentSemester(listOf(retake)))
        assertEquals(3, manual.withCachedStudySemester(hub).effectiveCurrentSemester(listOf(retake)))
        assertEquals(4, manual.copy(uisCurrentSemester = 4).withCachedStudySemester(hub)
            .effectiveCurrentSemester(listOf(retake)))
    }

    @Test fun legacyAisRestoreUsesDatedPeriodAndNeverGuessesFromTheCoursePlan() {
        val imported = listOf(Course("uis:101:500", "RET", "Retake", 5, 5, CourseStatus.ENROLLED))
        val period = SemesterPeriod(studyStart = oddDate.minusWeeks(1), studyEnd = oddDate.plusWeeks(1))
        assertEquals(3, AppSettings(currentSemester = 5, semesterPeriods = mapOf(3 to period))
            .effectiveCurrentSemester(imported, oddDate))
        assertEquals(null, AppSettings().effectiveCurrentSemester(imported, oddDate))
        assertEquals(null, AppSettings(semesterPeriods = mapOf(3 to period, 5 to period))
            .effectiveCurrentSemester(imported, oddDate))
    }

    @Test
    fun automaticParity_usesIsoCalendarWeek() {
        val settings = AppSettings()

        assertEquals(WeekParity.ODD, settings.effectiveParity(oddDate))
    }

    @Test
    fun manualParityOverride_winsOverCalendarWeek() {
        val settings = AppSettings(parityOverride = ParityOverride.EVEN)

        assertEquals(WeekParity.EVEN, settings.effectiveParity(oddDate))
    }

    @Test
    fun hiddenCancellationStyle_removesCancelledUnlessShowHiddenEnabled() {
        val cancelled = ResolvedScheduleEvent(
            id = "x",
            courseId = null,
            title = "Cancelled",
            date = oddDate,
            startTime = LocalTime.of(8, 0),
            endTime = LocalTime.of(9, 0),
            room = null,
            status = ScheduleEventStatus.CANCELLED,
        )
        val normal = cancelled.copy(id = "y", title = "Normal", status = ScheduleEventStatus.NORMAL)

        val hidden = AppSettings(
            cancellationStyle = CancellationDisplayStyle.HIDDEN,
            showHiddenLessons = false,
        )
        val revealed = hidden.copy(showHiddenLessons = true)

        assertEquals(listOf(normal), hidden.filterScheduleEvents(listOf(cancelled, normal)))
        assertEquals(listOf(cancelled, normal), revealed.filterScheduleEvents(listOf(cancelled, normal)))
    }

    @Test
    fun visualPreferencesHaveApprovedDefaults() {
        val settings = AppSettings()

        assertEquals(CardAppearance.GLASS, settings.cardAppearance)
        assertEquals(ThemeFamily.BLUE, settings.themeFamily)
        assertEquals(AppThemeMode.SYSTEM, settings.themeMode)
        assertEquals(WeekLayout.TIMETABLE, settings.weekLayout)
    }

    @Test
    fun courseNamesFollowAppLanguageAndKeepUkrainianChoice() {
        val course = Course("1", "CODE", "Original", 5, 1, CourseStatus.ENROLLED,
            titleEn = "English name", titleSk = "Slovenský názov")
        val settings = AppSettings(language = AppLanguage.UKRAINIAN,
            ukrainianCourseNameFallback = CourseNameLanguage.SLOVAK)
        assertEquals("Slovenský názov", settings.displayCourseTitle(course))
        assertEquals("English name", settings.copy(language = AppLanguage.ENGLISH).displayCourseTitle(course))
        assertEquals("Slovenský názov", settings.copy(language = AppLanguage.ENGLISH,
            courseNameLanguage = CourseNameLanguage.SLOVAK).displayCourseTitle(course))
    }
}
