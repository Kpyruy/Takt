package com.kpyruy.takt.feature.calendar

import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.findCourse
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.ExamInfo
import com.kpyruy.takt.core.model.ResolvedScheduleEvent
import com.kpyruy.takt.core.model.ScheduleEventStatus
import java.time.LocalDate
import java.time.LocalTime

internal data class CalendarExam(
    val id: String,
    val courseId: String,
    val date: LocalDate,
    val start: LocalTime?,
    val end: LocalTime?,
    val room: String?,
    val gradeItemId: String? = null,
)

internal fun calendarExams(manual: List<ExamInfo>, registered: List<UisExamTerm>, courses: List<Course>): List<CalendarExam> {
    val confirmed = registered.filter { it.registered }.mapNotNull { term ->
        val course = term.findCourse(courses) ?: return@mapNotNull null
        CalendarExam("uis-${term.id}", course.id, term.start.toLocalDate(), term.start.toLocalTime(),
            term.end?.toLocalTime(), term.displayRoom)
    }
    val courseIds = courses.mapTo(mutableSetOf()) { it.id }
    val local = manual.mapNotNull { exam ->
        val date = exam.date ?: return@mapNotNull null
        if (exam.courseId !in courseIds) return@mapNotNull null
        if (confirmed.any { it.courseId == exam.courseId && it.date == date && it.start == exam.startTime }) return@mapNotNull null
        CalendarExam(exam.courseId, exam.courseId, date, exam.startTime, exam.endTime, exam.room, exam.gradeItemId)
    }
    return (confirmed + local).sortedWith(compareBy<CalendarExam> { it.date }.thenBy { it.start })
}

internal fun CalendarExam.timetableBlock(courseTitle: String): ResolvedScheduleEvent? {
    if (start == null || end == null || end <= start) return null
    return ResolvedScheduleEvent("$examEventPrefix$id", courseId, courseTitle, date, start, end, room,
        ScheduleEventStatus.NORMAL)
}

private const val examEventPrefix = "calendar-exam:"

internal fun ResolvedScheduleEvent.isTimetableExam(): Boolean = id.startsWith(examEventPrefix)

internal fun ResolvedScheduleEvent.calendarExamTag(): String = "calendar-exam-${id.removePrefix(examEventPrefix)}"
