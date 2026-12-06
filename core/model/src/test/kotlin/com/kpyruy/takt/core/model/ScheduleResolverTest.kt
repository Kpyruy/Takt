package com.kpyruy.takt.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleResolverTest {
    private val date = LocalDate.of(2026, 9, 25)

    private val physics = ScheduleRule(
        id = "physics-lecture",
        courseId = "FYZI_6B",
        title = "Fyzika",
        dayOfWeek = DayOfWeek.FRIDAY,
        startTime = LocalTime.of(8, 0),
        endTime = LocalTime.of(9, 50),
        recurrence = ScheduleRecurrence.WEEKLY,
        room = "T-aula",
    )

    @Test
    fun timetableKeepsMovedRetakeAndSkipsOutOfPeriodRepeat() {
        val firstMonday = LocalDate.of(2025, 9, 8)
        val source = LocalDate.of(2025, 9, 15)
        val target = LocalDate.of(2025, 9, 22)
        val retake = Course("uis:retake", "RET", "Retake", 5, 1, CourseStatus.ENROLLED)
        val monday = physics.copy(courseId = retake.id, dayOfWeek = DayOfWeek.MONDAY)
        val cancelled = monday.copy(id = "cancelled-lesson")
        val even = monday.copy(id = "even-lesson", recurrence = ScheduleRecurrence.EVEN_WEEKS)
        val odd = monday.copy(id = "odd-lesson", recurrence = ScheduleRecurrence.ODD_WEEKS)
        val settings = AppSettings(
            currentSemester = 3,
            semesterPeriods = mapOf(
                3 to SemesterPeriod(studyStart = firstMonday, studyEnd = LocalDate.of(2025, 9, 19)),
                4 to SemesterPeriod(studyStart = target, studyEnd = target.plusWeeks(2)),
            ),
            cancellationStyle = CancellationDisplayStyle.HIDDEN,
        )
        fun timetable(settings: AppSettings) = Timetable(
            settings = settings,
            courses = listOf(retake),
            referenceDate = source,
            rules = listOf(monday, cancelled, even, odd),
            exceptions = listOf(
                ScheduleException("move-retake", monday.id, source, ScheduleExceptionType.MOVED, replacementDate = target),
                ScheduleException("cancel-lesson", cancelled.id, firstMonday, ScheduleExceptionType.CANCELLED),
            ),
            oneOffEvents = emptyList(),
            absences = listOf(LessonAbsence(monday.id, source, isOneOff = false)),
        )

        val overridden = timetable(settings.copy(parityOverride = ParityOverride.EVEN))
        assertEquals(setOf(monday.id, even.id), overridden.eventsOn(firstMonday).map { it.id }.toSet())
        val revealed = timetable(settings.copy(showHiddenLessons = true)).eventsOn(firstMonday)
        assertEquals(setOf(monday.id, cancelled.id, odd.id), revealed.map { it.id }.toSet())
        assertEquals(ScheduleEventStatus.CANCELLED, revealed.single { it.id == cancelled.id }.status)

        val event = overridden.eventsOn(target).single()
        assertEquals(monday.id, event.id)
        assertEquals(source, event.sourceDate)
        assertEquals(target, event.date)
        assertEquals(ScheduleEventStatus.MOVED, event.status)
        assertTrue(event.isAbsent)
    }

    @Test
    fun semesterBoundaryStopsRecurringButKeepsExplicitMoveFromStudyPeriod() {
        val afterStudy = date.plusDays(8)
        val moved = ScheduleException("move-after-study", physics.id, date,
            ScheduleExceptionType.MOVED, replacementDate = afterStudy)
        val allowed: (ScheduleRule, LocalDate) -> Boolean = { _, occurrence -> occurrence <= date }

        val result = ScheduleResolver.eventsForDate(listOf(physics), listOf(moved), emptyList(),
            afterStudy, ruleAllowed = allowed)

        assertEquals(1, result.size)
        assertEquals(ScheduleEventStatus.MOVED, result.single().status)
        assertEquals(date, result.single().sourceDate)
        assertEquals(emptyList<ResolvedScheduleEvent>(), ScheduleResolver.eventsForDate(
            listOf(physics), emptyList(), emptyList(), afterStudy, ruleAllowed = allowed))
    }

    @Test
    fun cancellation_keepsOccurrenceButMarksItCancelled() {
        val result = ScheduleResolver.eventsForDate(
            rules = listOf(physics),
            exceptions = listOf(
                ScheduleException(
                    id = "cancel-physics",
                    ruleId = physics.id,
                    date = date,
                    type = ScheduleExceptionType.CANCELLED,
                )
            ),
            oneOffEvents = emptyList(),
            date = date,
        )

        assertEquals(1, result.size)
        assertEquals(ScheduleEventStatus.CANCELLED, result.single().status)
        assertEquals("cancel-physics", result.single().exceptionId)
        assertEquals(date, result.single().sourceDate)
        assertEquals(LocalTime.of(8, 0), result.single().startTime)
    }

    @Test
    fun movedOccurrence_usesReplacementTimeAndRoom() {
        val result = ScheduleResolver.eventsForDate(
            rules = listOf(physics),
            exceptions = listOf(
                ScheduleException(
                    id = "move-physics",
                    ruleId = physics.id,
                    date = date,
                    type = ScheduleExceptionType.MOVED,
                    replacementStartTime = LocalTime.of(12, 0),
                    replacementEndTime = LocalTime.of(13, 50),
                    replacementRoom = "T-068",
                )
            ),
            oneOffEvents = emptyList(),
            date = date,
        )

        val event = result.single()
        assertEquals(ScheduleEventStatus.MOVED, event.status)
        assertEquals(LocalTime.of(12, 0), event.startTime)
        assertEquals(LocalTime.of(13, 50), event.endTime)
        assertEquals("T-068", event.room)
    }

    @Test
    fun movedOccurrence_toAnotherDate_disappearsFromOriginalAndAppearsOnReplacementDate() {
        val movedDate = date.plusDays(1)
        val exception = ScheduleException(
            id = "move-physics-next-day",
            ruleId = physics.id,
            date = date,
            type = ScheduleExceptionType.MOVED,
            replacementDate = movedDate,
            replacementStartTime = LocalTime.of(12, 0),
            replacementEndTime = LocalTime.of(13, 50),
            replacementRoom = "T-068",
        )

        val originalDay = ScheduleResolver.eventsForDate(
            rules = listOf(physics),
            exceptions = listOf(exception),
            oneOffEvents = emptyList(),
            date = date,
        )
        val movedDay = ScheduleResolver.eventsForDate(
            rules = listOf(physics),
            exceptions = listOf(exception),
            oneOffEvents = emptyList(),
            date = movedDate,
        )

        assertEquals(0, originalDay.size)
        assertEquals(1, movedDay.size)
        assertEquals(ScheduleEventStatus.MOVED, movedDay.single().status)
        assertEquals("move-physics-next-day", movedDay.single().exceptionId)
        assertEquals(date, movedDay.single().sourceDate)
        assertEquals(movedDate, movedDay.single().date)
        assertEquals(LocalTime.of(12, 0), movedDay.single().startTime)
    }

    @Test
    fun blockAction_isAddedOnItsConcreteDate() {
        val block = OneOffScheduleEvent(
            id = "vr-block",
            courseId = "DIVR_6B",
            title = "Digitalizácia a virtuálna realita",
            date = date,
            startTime = LocalTime.of(8, 0),
            endTime = LocalTime.of(12, 50),
            room = "T-aula",
            type = OneOffScheduleEventType.BLOCK_ACTION,
        )

        val result = ScheduleResolver.eventsForDate(
            rules = listOf(physics),
            exceptions = emptyList(),
            oneOffEvents = listOf(block),
            date = date,
        )

        assertEquals(2, result.size)
        assertEquals(
            listOf("Digitalizácia a virtuálna realita", "Fyzika"),
            result.map { it.title },
        )
        assertEquals(ScheduleEventStatus.ONE_OFF, result.first().status)
    }
    @Test
    fun reminder_isResolvedAsAOneOffCalendarEntry() {
        val reminder = OneOffScheduleEvent(
            id = "reminder-1",
            courseId = null,
            title = "Взяти калькулятор",
            date = date,
            startTime = LocalTime.of(7, 45),
            endTime = LocalTime.of(7, 50),
            room = null,
            type = OneOffScheduleEventType.REMINDER,
        )

        val result = ScheduleResolver.eventsForDate(
            rules = emptyList(),
            exceptions = emptyList(),
            oneOffEvents = listOf(reminder),
            date = date,
        )

        assertEquals(1, result.size)
        assertEquals("Взяти калькулятор", result.single().title)
        assertEquals(ScheduleEventStatus.ONE_OFF, result.single().status)
    }

}
