package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.data.uis.UisReportedGrade
import java.time.LocalDateTime
import java.util.Locale

internal fun archiveExamAttempts(
    history: List<UisExamAttempt>,
    previous: List<UisExamTerm>,
    current: List<UisExamTerm>,
    now: LocalDateTime,
    cancelledId: String? = null,
): List<UisExamAttempt> {
    val attempts = history.filterNot { it.term.id == cancelledId }.associateByTo(linkedMapOf()) { it.term.id }
    val currentIds = current.mapTo(mutableSetOf()) { it.id }
    val candidates = previous.filterNot { it.id in currentIds } + current
    for (term in candidates) {
        if (term.id == cancelledId || !term.registered || !term.isExam) continue
        // A started sitting can disappear before its recorded end.
        if (!term.hasEnded(now) && (term.id in currentIds || now < term.start)) continue
        val saved = attempts[term.id]
        if (saved == null || term.sameSittingAs(saved.term)) {
            attempts[term.id] = UisExamAttempt(term, saved?.grade)
        }
    }
    return attempts.values.sortedBy { it.term.start }
}

internal fun List<UisExamAttempt>.withReportedGrades(
    studyId: String,
    periodId: String,
    grades: Map<String, List<UisReportedGrade>>,
): List<UisExamAttempt> {
    val byCourse = filter {
        it.term.periodId == periodId && it.term.sourceCourseId.startsWith("uis:$studyId:")
    }.groupBy { it.term.courseCode.uppercase(Locale.ROOT) }
    val matched = buildMap {
        for ((code, attempts) in byCourse) {
            for (result in grades[code].orEmpty()) {
                val date = result.fulfilledOn ?: result.enteredOn ?: continue
                val exact = attempts.filter { it.term.start.toLocalDate() == date }
                val attempt = exact.singleOrNull() ?: if (exact.isEmpty() && result.fulfilledOn == null) {
                    // A late entry without an exam date can identify a sitting only if there was one candidate.
                    attempts.singleOrNull { it.term.start.toLocalDate().isBefore(date) }
                } else null
                if (attempt != null) put(attempt.term.id, result.grade)
            }
        }
    }
    return map { attempt -> matched[attempt.term.id]?.let { attempt.copy(grade = it) } ?: attempt }
}
