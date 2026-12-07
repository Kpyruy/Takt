package com.kpyruy.takt.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class CourseWorkTest {
    @Test fun actionableWorkIncludesTestsLabsAndProjectsButNotExams() {
        val items = listOf(
            grade("test", GradeItemType.TEST),
            grade("lab", GradeItemType.LAB),
            grade("project", GradeItemType.PROJECT),
            grade("exam", GradeItemType.EXAM),
        )

        assertEquals(listOf("test", "lab", "project"), CourseWork.actionable(items).map { it.id })
    }

    @Test fun testMarkerMatchesOnlySubjectAndTestDate() {
        val friday = LocalDate.of(2026, 9, 25)
        val timetable = Timetable(AppSettings(), emptyList(), friday, emptyList(), emptyList(), emptyList(), emptyList())
        val test = grade("test", GradeItemType.TEST).copy(dueDate = friday, lessonId = "lesson")
        val lesson = ResolvedScheduleEvent(
            id = "lesson", courseId = "course", title = "Lesson", date = friday,
            startTime = LocalTime.of(10, 0), endTime = LocalTime.of(11, 30),
            room = null, status = ScheduleEventStatus.NORMAL,
        )

        val lessons = listOf(lesson, lesson.copy(id = "later", startTime = LocalTime.of(12, 0)))
        assertEquals(setOf(lesson), timetable.lessonsWithTests(friday, lessons, listOf(test)))
        val laterDate = friday.plusWeeks(1)
        assertTrue(timetable.lessonsWithTests(laterDate, listOf(lesson.copy(date = laterDate)), listOf(test)).isEmpty())
        assertTrue(timetable.lessonsWithTests(friday, listOf(lesson.copy(courseId = "other")), listOf(test)).isEmpty())
        val cancelled = lesson.copy(status = ScheduleEventStatus.CANCELLED)
        assertTrue(timetable.lessonsWithTests(friday, listOf(cancelled), listOf(test)).isEmpty())
        assertTrue(timetable.lessonsWithTests(friday, lessons, listOf(test.copy(type = GradeItemType.LAB))).isEmpty())
        assertEquals(setOf(lesson), timetable.lessonsWithTests(friday, lessons, listOf(test.copy(lessonId = null))))
    }

    @Test fun movedTestMarkerFollowsTheReplacementOutsideTheTeachingPeriod() {
        val source = LocalDate.of(2026, 9, 21)
        val target = source.plusDays(2)
        val course = Course("course", "C", "Course", 5, 1, CourseStatus.ENROLLED)
        val rule = ScheduleRule("lesson", course.id, "Lesson", DayOfWeek.MONDAY,
            LocalTime.of(10, 0), LocalTime.of(11, 0), ScheduleRecurrence.WEEKLY)
        val secondClass = rule.copy(id = "other", startTime = LocalTime.NOON, endTime = LocalTime.of(13, 0))
        val move = ScheduleException("move", rule.id, source, ScheduleExceptionType.MOVED, replacementDate = target)
        val settings = AppSettings(semesterPeriods = mapOf(1 to SemesterPeriod(studyStart = source.minusDays(7), studyEnd = source)))
        val timetable = Timetable(settings, listOf(course), source, listOf(rule, secondClass), listOf(move),
            emptyList(), listOf(LessonAbsence(rule.id, source, false)))
        val test = grade("test", GradeItemType.TEST).copy(lessonId = rule.id)
        for (savedDate in listOf(source, target)) {
            val item = test.copy(dueDate = savedDate)
            val grouped = timetable.assessmentsByDate(listOf(item))
            assertEquals(mapOf(target to listOf(item)), grouped)
            val marked = listOf(source, target).flatMap { day ->
                val events = timetable.eventsOn(day)
                timetable.lessonsWithTests(day, events, grouped[day].orEmpty())
            }
            assertEquals(listOf(rule.id to target), marked.map { it.id to it.date })
            assertTrue(marked.single().isAbsent)
        }
    }

    @Test fun movedTestMarkerDoesNotAlsoMarkTheNextOccurrenceOfTheSameRule() {
        val source = LocalDate.of(2026, 9, 21)
        val target = source.plusWeeks(1)
        val course = Course("course", "C", "Course", 5, 1, CourseStatus.ENROLLED)
        val rule = ScheduleRule("lesson", course.id, "Lesson", DayOfWeek.MONDAY,
            LocalTime.of(10, 0), LocalTime.of(11, 0), ScheduleRecurrence.WEEKLY)
        val move = ScheduleException("move", rule.id, source, ScheduleExceptionType.MOVED, replacementDate = target,
            replacementStartTime = LocalTime.NOON, replacementEndTime = LocalTime.of(13, 0))
        val timetable = Timetable(AppSettings(), listOf(course), source, listOf(rule), listOf(move), emptyList(), emptyList())
        val item = grade("test", GradeItemType.TEST).copy(lessonId = rule.id, dueDate = source)
        val events = timetable.eventsOn(target)

        assertEquals(2, events.size)
        val marked = timetable.lessonsWithTests(target, events, listOf(item))
        assertEquals(listOf(move.id), marked.map { it.exceptionId })
    }

    private fun grade(id: String, type: GradeItemType) = GradeItem(
        id = id,
        courseId = "course",
        title = id,
        type = type,
        earnedPoints = 0.0,
        maxPoints = 10.0,
        completed = false,
    )
}
