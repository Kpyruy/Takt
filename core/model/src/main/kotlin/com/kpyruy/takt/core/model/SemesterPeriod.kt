package com.kpyruy.takt.core.model

import java.time.LocalDate

enum class AssessmentPhase { STUDY, EXAM }
enum class AssessmentPhaseMode { AUTO, STUDY, EXAM }

enum class AcademicDayOffKind { RECTOR, DEAN, PUBLIC_HOLIDAY, CHRISTMAS_BREAK, TEACHING_FREE }

data class AcademicDayOff(val start: LocalDate, val end: LocalDate, val kind: AcademicDayOffKind) {
    init { require(start <= end) }
}

fun CourseGradingType.forPhase(phase: AssessmentPhase): CourseGradingType = when {
    this == CourseGradingType.PASS_FAIL -> CourseGradingType.PASS_FAIL
    phase == AssessmentPhase.EXAM -> CourseGradingType.EXAM_LETTER
    else -> CourseGradingType.CONTINUOUS_LETTER
}

/** Boundaries are inclusive. A missing pair leaves that period unconfigured. */
data class SemesterPeriod(
    val studyStart: LocalDate? = null,
    val studyEnd: LocalDate? = null,
    val examStart: LocalDate? = null,
    val examEnd: LocalDate? = null,
    val assessmentMode: AssessmentPhaseMode = AssessmentPhaseMode.AUTO,
    val daysOff: List<AcademicDayOff> = emptyList(),
    val timetableDaysOff: Set<LocalDate> = emptySet(),
) {
    fun hasValidDates(): Boolean =
        (studyStart == null && studyEnd == null || studyStart != null && studyEnd != null && studyStart <= studyEnd) &&
            (examStart == null && examEnd == null || examStart != null && examEnd != null && examStart <= examEnd)

    fun allowsRecurringLesson(date: LocalDate): Boolean =
        if (studyStart != null && studyEnd != null) date >= studyStart && date <= studyEnd else true

    fun containsStudyDate(date: LocalDate): Boolean =
        studyStart != null && studyEnd != null && date in studyStart..studyEnd

    fun containsExamDate(date: LocalDate): Boolean =
        examStart != null && examEnd != null && date >= examStart && date <= examEnd

    fun assessmentPhase(date: LocalDate): AssessmentPhase = when (assessmentMode) {
        AssessmentPhaseMode.STUDY -> AssessmentPhase.STUDY
        AssessmentPhaseMode.EXAM -> AssessmentPhase.EXAM
        AssessmentPhaseMode.AUTO -> if (examStart != null && examEnd != null && date >= examStart) {
            AssessmentPhase.EXAM
        } else {
            AssessmentPhase.STUDY
        }
    }

    val isEmpty: Boolean get() = studyStart == null && studyEnd == null && examStart == null && examEnd == null &&
        assessmentMode == AssessmentPhaseMode.AUTO && daysOff.isEmpty() && timetableDaysOff.isEmpty()
}
