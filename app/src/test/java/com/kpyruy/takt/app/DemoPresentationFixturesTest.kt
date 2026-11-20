package com.kpyruy.takt.app

import com.kpyruy.takt.core.model.AssessmentPhase
import com.kpyruy.takt.core.model.StudentFee
import com.kpyruy.takt.core.model.StudentFeeStatus
import com.kpyruy.takt.core.model.StudentHubSnapshot
import com.kpyruy.takt.core.model.StudentIdentity
import com.kpyruy.takt.core.model.StudentStudy
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoPresentationFixturesTest {
    @Test fun demoSemesterRunsSeptemberToMidDecemberThenExamsThroughMidFebruary() {
        val period = demoWinterSemester2026()
        assertTrue(period.hasValidDates())
        assertEquals(LocalDate.of(2026, 9, 1), period.studyStart)
        assertEquals(LocalDate.of(2026, 12, 15), period.studyEnd)
        assertEquals(LocalDate.of(2026, 12, 16), period.examStart)
        assertEquals(LocalDate.of(2027, 2, 15), period.examEnd)
        assertTrue(period.allowsRecurringLesson(LocalDate.of(2026, 12, 15)))
        assertFalse(period.allowsRecurringLesson(LocalDate.of(2026, 12, 16)))
        assertEquals(AssessmentPhase.EXAM, period.assessmentPhase(LocalDate.of(2027, 1, 10)))
        assertTrue(period.containsExamDate(LocalDate.of(2027, 2, 15)))
        assertFalse(period.containsExamDate(LocalDate.of(2027, 2, 16)))
    }

    @Test fun isicEntryIsFictionalFullyPaidAndHasNoLivePaymentLink() {
        val fee = demoIsicFee("demo-study")
        assertEquals("demo-study", fee.studyId)
        assertEquals(StudentFeeStatus.PAID, fee.status)
        assertEquals(2000L, fee.amountMinor)
        assertEquals(2000L, fee.paidMinor)
        assertNull(fee.recordUrl)
        assertTrue(fee.title.contains("DEMO"))
    }

    @Test fun upgradingExistingDemoPreservesEditsAndDoesNotDuplicateFee() {
        val realLocalFee = StudentFee("local-fee", "demo-study", "Iná platba", 125L)
        val study = StudentStudy(
            id = "demo-study", title = "Moje štúdium", active = true,
            fees = listOf(realLocalFee), feesLoaded = true,
        )
        val snapshot = StudentHubSnapshot(
            identity = StudentIdentity(name = "Alex Demo"), studies = listOf(study),
            currentStudyId = study.id, displayName = "Môj vlastný profil",
        )
        val updated = withDemoIsicFee(snapshot)
        assertEquals("Môj vlastný profil", updated.displayName)
        assertEquals("Moje štúdium", updated.studies.single().title)
        assertEquals(realLocalFee, updated.studies.single().fees.first())
        assertEquals(2, updated.studies.single().fees.size)
        assertEquals(updated, withDemoIsicFee(updated))
    }
}
