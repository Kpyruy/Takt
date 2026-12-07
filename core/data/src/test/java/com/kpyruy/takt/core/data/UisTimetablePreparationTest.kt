package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.data.uis.UisTimetableItem
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.CourseStatus
import com.kpyruy.takt.core.model.LessonType
import com.kpyruy.takt.core.model.OneOffScheduleEventType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UisTimetablePreparationTest {
    private val current = Course("uis:10:500", "MAT", "Algebra", 5, 1, CourseStatus.ENROLLED)
    private val archived = current.copy(id = "uis:2:800")
    private val lesson = UisTimetableItem("weekly", "500", "Algebra", DayOfWeek.MONDAY,
        LocalTime.of(9, 0), LocalTime.of(10, 0), "101", LessonType.LECTURE)

    @Test fun projectsWeeklyAndDatedLessonsWithStableIdsAndMatchingStudy() {
        val blockDate = LocalDate.of(2026, 10, 12)
        val block = lesson.copy(key = "one-off", date = blockDate)
        val items = listOf(lesson, block)
        val prepared = prepareUisTimetable("10", items, listOf(current), listOf(archived, current))
        val rules = prepared.rules.single()
        val event = prepared.oneOffEvents.single()
        assertEquals(current.id, rules.courseId)
        assertEquals(current.id, event.courseId)
        assertEquals(blockDate, event.date)
        assertEquals(OneOffScheduleEventType.BLOCK_ACTION, event.type)
        assertEquals(mapOf(rules.id to "500", event.id to "500"), prepared.subjectByEventId)
        assertEquals("uis:4a11fc05-ed69-3c19-9f07-03605b64da90", rules.id)

        val beforeCourseImport = prepareUisTimetable("10", items, listOf(current), listOf(archived))
        assertEquals(rules.id, beforeCourseImport.rules.single().id)
        assertEquals(event.id, beforeCourseImport.oneOffEvents.single().id)
        assertNull(beforeCourseImport.rules.single().courseId)
        assertNull(beforeCourseImport.oneOffEvents.single().courseId)
    }

    @Test fun keepsUnknownAndUnidentifiedLessonsAvailableWithoutInventingLinks() {
        val missing = lesson.copy(subjectId = "900")
        val unidentified = lesson.copy(key = "unidentified", subjectId = null, title = "Open seminar")
        val prepared = prepareUisTimetable("10", listOf(missing, unidentified), listOf(current), listOf(current))
        assertEquals(listOf(null, null), prepared.rules.map { it.courseId })
        assertEquals("Open seminar", prepared.rules.last().title)
        assertEquals(mapOf(prepared.rules.first().id to "900"), prepared.subjectByEventId)
    }
}
