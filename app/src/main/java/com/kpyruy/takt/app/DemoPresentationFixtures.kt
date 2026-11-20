package com.kpyruy.takt.app

import com.kpyruy.takt.core.model.SemesterPeriod
import com.kpyruy.takt.core.model.StudentFee
import com.kpyruy.takt.core.model.StudentFeeStatus
import com.kpyruy.takt.core.model.StudentHubSnapshot
import java.time.LocalDate

/** Fictional winter dates for the START demonstrator, not the STU academic calendar. */
internal fun demoWinterSemester2026() = SemesterPeriod(
    studyStart = LocalDate.of(2026, 9, 1),
    studyEnd = LocalDate.of(2026, 12, 15),
    examStart = LocalDate.of(2026, 12, 16),
    examEnd = LocalDate.of(2027, 2, 15),
)

/** Sample ISIC payment: intentionally fictional, no bank or UIS reference. */
internal fun demoIsicFee(studyId: String) = StudentFee(
    id = "demo-isic-fee-2026",
    studyId = studyId,
    title = "Poplatok ISIC (DEMO)",
    amountMinor = 2000L,
    currency = "EUR",
    paidMinor = 2000L,
    status = StudentFeeStatus.PAID,
    dueDate = LocalDate.of(2026, 9, 30),
    issuedDate = LocalDate.of(2026, 9, 2),
    recordUrl = null,
)

/** Add just the missing demo record; never overwrite a student's local edits or another fee. */
internal fun withDemoIsicFee(snapshot: StudentHubSnapshot): StudentHubSnapshot = snapshot.copy(
    studies = snapshot.studies.map { study ->
        if (study.id != "demo-study" || study.fees.any { it.id == "demo-isic-fee-2026" }) study
        else study.copy(fees = study.fees + demoIsicFee(study.id), feesLoaded = true)
    }
)
