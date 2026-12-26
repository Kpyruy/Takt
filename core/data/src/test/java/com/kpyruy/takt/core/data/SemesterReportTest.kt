package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SemesterReportTest {
    private val monday = LocalDate.of(2026, 11, 2)
    private val period = SemesterPeriod(monday, monday.plusDays(20), monday.plusDays(21), monday.plusDays(50),
        timetableDaysOff = setOf(monday.plusWeeks(1)))
    private val subject = Course("math", "MAT", "Algebra", 6, 1, CourseStatus.ENROLLED,
        gradingType = CourseGradingType.EXAM_LETTER)
    private val rule = ScheduleRule("r", "math", "Algebra", monday.dayOfWeek, LocalTime.of(9, 0), LocalTime.of(10, 30),
        ScheduleRecurrence.WEEKLY)
    private val plan = PlanningSnapshot(listOf(subject), emptyList(), listOf(rule), emptyList(), emptyList(),
        emptyList(), emptyList(), AppSettings(currentSemester = 1, semesterPeriods = mapOf(1 to period),
            cancellationStyle = CancellationDisplayStyle.HIDDEN))

    @Test fun resolvesHiddenCancellationsDaysOffAndMovedAbsencesOnce() {
        val extra = OneOffScheduleEvent("lab", "math", "Lab", monday, LocalTime.NOON, LocalTime.of(13, 0),
            type = OneOffScheduleEventType.EXTRA)
        val data = plan.copy(absences = listOf(LessonAbsence("r", monday, false)),
            exceptions = listOf(ScheduleException("m", "r", monday, ScheduleExceptionType.MOVED,
                monday.plusDays(1), replacementEndTime = LocalTime.of(11, 0)),
                ScheduleException("h", "r", monday.plusWeeks(1), ScheduleExceptionType.CANCELLED),
                ScheduleException("c", "r", monday.plusWeeks(2), ScheduleExceptionType.CANCELLED)),
            oneOffEvents = listOf(extra, extra.copy(id = "ping", type = OneOffScheduleEventType.REMINDER)))
        val term = data.reportTerms(monday).single()
        assertTrue(data.reportWeeks(term, monday.atTime(9, 5)).isEmpty())
        val weeks = data.reportWeeks(term, monday.plusMonths(1).atStartOfDay())
        assertEquals(3, weeks.size)
        val total = weeks.fold(LessonTotals(), LessonTotals::plus)
        assertEquals(LessonTotals(1, 1, 2, 60, 120, 180), total)
        assertEquals(50.0, total.attendance!!, 0.001)
        assertNull(weeks.last().attendance)
    }

    @Test fun offersTeachingThenFinalOnceTheExamsArePassedOrThePeriodEnds() {
        assertFalse(plan.reportTerms(monday).single().offer)
        assertEquals(ReportStage.TEACHING, plan.reportTerms(period.studyEnd!!).single().stage)
        assertEquals(ReportStage.FINAL, plan.reportTerms(period.examEnd!!).single().stage)
        val date = monday.plusDays(27)
        val passed = subject.copy(status = CourseStatus.FULFILLED, officialGrade = GradeLetter.B, fulfilledOn = date)
        val data = plan.copy(courses = listOf(passed, subject.copy(id = "future", semester = 2, status = CourseStatus.PLANNED)),
            examInfos = listOf(ExamInfo(passed.id, null, date, null, null, null, attemptNumber = 2)))
        val term = data.reportTerms(date).single()
        assertEquals(ReportStage.FINAL, term.stage)
        val report = SemesterReport(term, emptyList(), data.reportResults(term, emptyList(), emptyMap(), date))
        assertEquals(7, report.early.single().examDay)
        assertEquals(2, report.retries.single().attempts)
        assertEquals(SemesterRarity.EPIC, report.rarity)
        assertEquals(6, report.credits)
    }

    @Test fun doesNotInventHistoryOrRewardAnIncompleteResult() {
        val date = monday.plusMonths(3)
        val older = subject.copy(status = CourseStatus.FULFILLED, semester = 1, officialGrade = GradeLetter.A)
        val data = plan.copy(courses = listOf(older, subject.copy(id = "another", status = CourseStatus.FULFILLED),
            subject.copy(id = "active", semester = 2)), settings = plan.settings.copy(currentSemester = 2), rules = emptyList())
        val term = data.reportTerms(date).last()
        assertFalse(term.offer)
        assertTrue(data.reportWeeks(term, date.atStartOfDay()).isEmpty())
        fun report(manual: GradeLetter?) = SemesterReport(term, emptyList(), data.reportResults(term, emptyList(),
            mapOf("another" to manual), date))
        assertEquals(SemesterRarity.CLASSIC, report(null).rarity)
        assertEquals(SemesterRarity.CLASSIC, report(GradeLetter.FX).rarity)
        assertEquals(SemesterRarity.RARE, report(GradeLetter.E).rarity)
        assertTrue(report(null).early.isEmpty())
        assertNull(report(null).subjects.first().attempts)
    }

    @Test fun uisAttemptsAreScopedAndDeduplicatedAndUseTheActualSittingDate() {
        val course = subject.copy(id = "uis:12:235", officialGrade = GradeLetter.B, fulfilledOn = monday.plusDays(32))
        val data = plan.copy(courses = listOf(course), settings = plan.settings.copy(uisCurrentSemester = 1))
        val today = monday.plusDays(34)
        fun sitting(id: String, day: Long, grade: GradeLetter, study: String = "12") = UisExamAttempt(
            UisExamTerm(id, "uis:$study:235", course.code, "34", monday.plusDays(day).atTime(12, 0).toString(),
                60, null, "examination", null, null, null, true, false, false), grade)
        val second = sitting("second", 26, GradeLetter.B)
        val attempts = listOf(sitting("old", -365, GradeLetter.FX), sitting("first", 21, GradeLetter.FX),
            second, second, sitting("foreign", 27, GradeLetter.C, "13"), sitting("future", 38, GradeLetter.C))
        val subject = data.reportResults(data.reportTerms(today).single(), attempts, emptyMap(), today).single()
        assertEquals(2, subject.attempts)
        assertEquals(6, subject.examDay)
        assertEquals(GradeLetter.B, subject.grade)
    }
}
