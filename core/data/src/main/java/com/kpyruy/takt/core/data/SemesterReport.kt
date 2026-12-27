package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.*
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

enum class ReportStage { LIVE, TEACHING, FINAL }
enum class SemesterRarity { CLASSIC, RARE, EPIC }

data class ReportTerm(
    val number: Int,
    val period: SemesterPeriod?,
    val courses: List<Course>,
    val stage: ReportStage,
    val current: Boolean,
) {
    // Separate study plans even when the device is shared or the same semester is repeated.
    val key = courses.map { it.id }.filter { it.startsWith("uis:") }
        .map { it.substringBeforeLast(':') }.distinct().sorted().joinToString().ifEmpty { "local" } +
        ":$number:${period?.studyStart ?: period?.examStart}"
    val offer: Boolean get() = current && stage != ReportStage.LIVE && (period?.studyEnd != null || period?.examEnd != null)
}

private val Course.passed: Boolean get() = officialGrade != GradeLetter.FX && passFailResult != PassFailResult.FAILED &&
    (status == CourseStatus.FULFILLED || officialGrade != null || passFailResult == PassFailResult.PASSED)

fun PlanningSnapshot.reportTerms(today: LocalDate): List<ReportTerm> {
    val active = settings.effectiveCurrentSemester(courses, today)
    val periods = settings.semesterPeriods
    val groups = courses.filter {
        it.status == CourseStatus.ENROLLED || it.status == CourseStatus.FULFILLED ||
            it.officialGrade != null || it.passFailResult != null
    }.groupBy { course ->
        val completed = course.fulfilledOn
        val matched = if (completed == null) null else periods.entries.singleOrNull { (_, p) ->
            p.containsStudyDate(completed) || p.containsExamDate(completed)
        }
        matched?.key ?: settings.academicSemester(course, active)
    }
    return groups.map { (number, members) ->
        val period = periods[number]
        val exams = members.filter { course ->
            course.gradingType == CourseGradingType.EXAM_LETTER || examInfos.any { it.courseId == course.id }
        }
        val teachingOver = period?.studyEnd?.let { today >= it } == true
        val finished = period?.examEnd?.let { today >= it } == true ||
            ((teachingOver || period?.studyEnd == null) && (if (exams.isEmpty()) members else exams).all { it.passed })
        val stage = when {
            finished -> ReportStage.FINAL
            teachingOver -> ReportStage.TEACHING
            else -> ReportStage.LIVE
        }
        ReportTerm(number, period, members, stage, number == active)
    }.sortedWith(compareByDescending<ReportTerm> { it.current }.thenByDescending { it.number })
}

@Serializable
data class LessonTotals(
    val attended: Int = 0, val missed: Int = 0, val cancelled: Int = 0,
    val attendedMinutes: Long = 0, val missedMinutes: Long = 0, val cancelledMinutes: Long = 0,
) {
    val total get() = attended + missed + cancelled
    val minutes get() = attendedMinutes + missedMinutes + cancelledMinutes
    val attendance get() = if (attended + missed == 0) null else (attended * 100.0 / (attended + missed))
    operator fun plus(other: LessonTotals) = LessonTotals(attended + other.attended, missed + other.missed,
        cancelled + other.cancelled, attendedMinutes + other.attendedMinutes, missedMinutes + other.missedMinutes,
        cancelledMinutes + other.cancelledMinutes)
}

internal fun PlanningSnapshot.reportWeeks(term: ReportTerm, now: LocalDateTime): List<LessonTotals> {
    val start = term.period?.studyStart ?: return emptyList()
    val end = minOf(term.period.studyEnd ?: return emptyList(), now.toLocalDate())
    if (ChronoUnit.DAYS.between(start, end) !in 0L..366L) return emptyList()
    val ids = term.courses.mapTo(hashSetOf()) { it.id }
    val lessons = rules.filter { (it.courseId in ids || it.courseId == null && term.current) && it.lessonType != LessonType.EVENT }
    val extras = oneOffEvents.filter { it.type != OneOffScheduleEventType.REMINDER && it.lessonType != LessonType.EVENT &&
        (it.courseId in ids || it.courseId == null) }
    if (lessons.isEmpty() && extras.isEmpty()) return emptyList()
    val timetable = Timetable(settings.copy(showHiddenLessons = true, uisCurrentSemester = term.number),
        term.courses.map { it.copy(semester = term.number) },
        now.toLocalDate(), lessons, exceptions, extras, absences)
    val weeks = MutableList(TeachingWeekSchedule.weekNumber(term.period, end) ?: return emptyList()) { LessonTotals() }
    for (offset in 0..ChronoUnit.DAYS.between(start, end)) {
        val date = start.plusDays(offset)
        val week = (TeachingWeekSchedule.weekNumber(term.period, date) ?: continue) - 1
        val dayOff = timetable.dayOffOn(date) != null
        val events = timetable.eventsOn(date).filterNot { dayOff && it.status == ScheduleEventStatus.CANCELLED } +
            timetable.cancelledLessonsOnDayOff(date)
        for (event in events) {
            if (date.atTime(event.endTime) > now) continue
            val minutes = Duration.between(event.startTime, event.endTime).toMinutes()
            weeks[week] = weeks[week] + when {
                event.status == ScheduleEventStatus.CANCELLED -> LessonTotals(cancelled = 1, cancelledMinutes = minutes)
                event.isAbsent -> LessonTotals(missed = 1, missedMinutes = minutes)
                else -> LessonTotals(attended = 1, attendedMinutes = minutes)
            }
        }
    }
    return weeks.takeIf { list -> list.any { it.total > 0 } }.orEmpty()
}

data class SubjectResult(
    val course: Course, val passed: Boolean, val grade: GradeLetter?, val exam: Boolean,
    val date: LocalDate?, val examDay: Int?, val attempts: Int?,
)

class SemesterReport(val term: ReportTerm, val weeks: List<LessonTotals>, val subjects: List<SubjectResult>) {
    val lessons = weeks.fold(LessonTotals(), LessonTotals::plus)
    val passed = subjects.count { it.passed }
    val credits = subjects.filter { it.passed }.sumOf { it.course.credits }
    val totalCredits = subjects.sumOf { it.course.credits }
    val exams = subjects.filter { it.exam }
    val early = exams.filter { it.passed && it.examDay != null && it.examDay <= 7 }
    val retries = exams.filter { (it.attempts ?: 0) > 1 }
    val average = subjects.mapNotNull { it.grade?.numericValue }.takeIf { it.isNotEmpty() }?.average()
    val rarity = when {
        term.stage != ReportStage.FINAL -> null
        passed < subjects.size || average == null || subjects.any {
            it.course.gradingType != CourseGradingType.PASS_FAIL && it.grade == null
        } -> SemesterRarity.CLASSIC
        average <= 1.5 -> SemesterRarity.EPIC
        average <= 2.0 -> SemesterRarity.RARE
        else -> SemesterRarity.CLASSIC
    }
}

internal fun PlanningSnapshot.reportResults(term: ReportTerm, attempts: List<UisExamAttempt>,
    manual: Map<String, GradeLetter?>, today: LocalDate): List<SubjectResult> {
    val period = term.period
    fun belongs(date: LocalDate) = date <= today && (period?.studyStart == null || date >= period.studyStart) &&
        (period?.examEnd == null || date <= period.examEnd)
    val history = attempts.filter { it.term.isExam && belongs(it.term.start.toLocalDate()) }
        .distinctBy { it.term.id }.groupBy { it.term.findCourse(courses)?.id }
    return term.courses.map { course ->
        val sittings = history[course.id].orEmpty().sortedBy { it.term.start }
        val local = examInfos.firstOrNull { it.courseId == course.id && it.date?.let(::belongs) == true }
        val exam = course.gradingType == CourseGradingType.EXAM_LETTER || sittings.isNotEmpty() || local != null
        val grade = if (course.gradingType == CourseGradingType.PASS_FAIL) null else
            course.officialGrade ?: manual[course.id] ?: sittings.lastOrNull()?.grade?.takeUnless {
                it == GradeLetter.FX && course.status == CourseStatus.FULFILLED
            }
        val passed = grade?.let { it != GradeLetter.FX } ?: course.passed
        val confirmed = sittings.lastOrNull { it.grade != null && it.grade != GradeLetter.FX }
        val date = confirmed?.term?.start?.toLocalDate() ?: course.fulfilledOn?.takeIf { it <= today }
            ?: local?.date?.takeIf { passed }
        val day = if (exam && date != null && period?.examStart != null && period.containsExamDate(date))
            ChronoUnit.DAYS.between(period.examStart, date).toInt() + 1 else null
        SubjectResult(course, passed, grade, exam, date, day, sittings.size.takeIf { it > 0 } ?: local?.attemptNumber)
    }.sortedWith(compareByDescending<SubjectResult> { it.exam }.thenBy { it.date ?: LocalDate.MAX }.thenBy { it.course.title })
}
