package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.data.uis.UisReportedGrade
import com.kpyruy.takt.core.model.GradeLetter
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UisExamHistoryTest {
    private val start = LocalDateTime.of(2026, 12, 8, 12, 0)
    private val first = exam("1", start)

    @Test fun expiredRegistrationsSurviveAnEmptyListButFutureOrCancelledTermsDoNot() {
        val now = start.plusHours(2)
        val next = exam("2", start.plusDays(2))
        val history = archiveExamAttempts(emptyList(), listOf(first, next), emptyList(), now)
        assertEquals(listOf(UisExamAttempt(first)), history)
        assertTrue(archiveExamAttempts(emptyList(), listOf(first), listOf(first.copy(registered = false)), now).isEmpty())
        assertTrue(archiveExamAttempts(history, listOf(first), emptyList(), now, cancelledId = first.id).isEmpty())
        val stillRunning = start.plusMinutes(59)
        val retained = archiveExamAttempts(emptyList(), listOf(first), emptyList(), stillRunning).single()
        assertTrue(!retained.term.hasEnded(stillRunning))
    }

    @Test fun datesIdentifyEachAttemptAndAmbiguousLateEntriesStayUnassigned() {
        val second = exam("2", start.plusDays(2))
        val attempts = listOf(UisExamAttempt(first), UisExamAttempt(second))
        val guesses = mapOf("PHYS" to listOf(UisReportedGrade(GradeLetter.A, null, start.plusDays(3).toLocalDate())))
        assertEquals(attempts, attempts.withReportedGrades("12", "34", guesses))
        val grades = mapOf("PHYS" to listOf(
            UisReportedGrade(GradeLetter.FX, null, first.start.toLocalDate()),
            UisReportedGrade(GradeLetter.A, second.start.toLocalDate(), second.start.plusDays(1).toLocalDate()),
        ))
        val matched = attempts.withReportedGrades("12", "34", grades)
        assertEquals(listOf(GradeLetter.FX, GradeLetter.A), matched.map { it.grade })
        assertEquals(2, matched.attemptNumber(second))
        assertNull(attempts.withReportedGrades("13", "34", grades).first().grade)
        assertNull(attempts.withReportedGrades("12", "35", grades).first().grade)
    }

    @Test fun unknownDurationStaysScheduledUntilTheDatePasses() {
        val unknown = first.copy(durationMinutes = null)
        assertTrue(archiveExamAttempts(emptyList(), listOf(unknown), listOf(unknown), start.plusHours(3)).isEmpty())
        val retained = archiveExamAttempts(emptyList(), listOf(unknown), emptyList(), start.plusHours(3)).single()
        assertEquals(unknown, retained.term)
        assertTrue(!retained.term.hasEnded(start.plusHours(3)))
        assertTrue(retained.term.hasEnded(start.plusDays(1)))
    }

    private fun exam(id: String, start: LocalDateTime) = UisExamTerm(
        id = id, sourceCourseId = "uis:12:235", courseCode = "PHYS", periodId = "34",
        startsAt = start.toString(), durationMinutes = 60, room = null, kind = "examination",
        form = null, places = null, opensAt = null, registered = true, canRegister = false, canCancel = false,
    )
}
