package com.kpyruy.takt.app

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kpyruy.takt.core.data.BackupMerger
import com.kpyruy.takt.core.data.BackupCourse
import com.kpyruy.takt.core.data.BackupExamInfo
import com.kpyruy.takt.core.data.BackupGradeItem
import com.kpyruy.takt.core.data.BackupGradeOverride
import com.kpyruy.takt.core.data.BackupGradeScale
import com.kpyruy.takt.core.data.BackupPayload
import com.kpyruy.takt.core.data.BackupPayloadCodec
import com.kpyruy.takt.core.data.BackupRestoreSelection
import com.kpyruy.takt.core.data.BackupScheduleRule
import com.kpyruy.takt.core.data.BackupScholarshipPayment
import com.kpyruy.takt.core.data.BackupSection
import com.kpyruy.takt.core.data.BackupStudentFee
import com.kpyruy.takt.core.data.BackupStudentHub
import com.kpyruy.takt.core.data.BackupStudentIdentity
import com.kpyruy.takt.core.data.BackupStudentStudy
import com.kpyruy.takt.core.data.prepareBackupRestoreReview
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.settings.BackupReviewPage
import com.kpyruy.takt.feature.settings.BackupReviewSource
import com.kpyruy.takt.feature.settings.BackupReviewState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class BackupStudiesReviewUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val study = BackupStudentStudy("study-current", "Automation", true, earnedCredits = 60,
        requiredCredits = 180, updatedAtEpochMillis = Instant.parse("2026-10-20T10:15:00Z").toEpochMilli())
    private val hub = BackupStudentHub(identity = BackupStudentIdentity(name = "Test Student"),
        studies = listOf(study), currentStudyId = study.id, viewedStudyId = study.id, displayName = "Test")

    @Test fun changingSectionsKeepsApplyAnchoredAndUsesOnlyTheLastSelection() {
        val course = BackupCourse("phone-mat", "MAT", "Mathematics", 5, 1, "enrolled", "COMPULSORY")
        val local = BackupPayload(courses = listOf(course))
        val incoming = local.copy(courses = listOf(course.copy(title = "Analysis")),
            scheduleRules = listOf(BackupScheduleRule("r", "phone-mat", "Math lesson", 1, 480, 540, "WEEKLY")))
        var applied: BackupRestoreSelection? = null
        show(local, incoming) { applied = it }
        val apply = compose.onNodeWithTag("backup-apply").assertIsNotEnabled()
        val bounds = apply.fetchSemanticsNode().boundsInWindow
        for (section in listOf("SUBJECTS", "SCHEDULE", "SUBJECTS")) {
            compose.onNodeWithTag("backup-choice-$section").performScrollTo().performClick()
            assertEquals(bounds, apply.assertIsDisplayed().fetchSemanticsNode().boundsInWindow)
        }
        applySelection()
        compose.waitForIdle()
        assertEquals(setOf(BackupSection.SCHEDULE), checkNotNull(applied).sections)
        assertEquals("Mathematics", checkNotNull(applied).result.courses.single().title)
    }

    @Test fun cacheOnlyChangeWithIdenticalNamesAndTitlesHasVisiblePhoneAndFileDetails() {
        val next = study.copy(feesLoaded = true, scholarshipsLoaded = true,
            updatedAtEpochMillis = Instant.parse("2026-10-22T11:30:00Z").toEpochMilli())
        var applied: BackupRestoreSelection? = null
        show(hub, hub.copy(studies = listOf(next))) { applied = it }
        expand("Saved fee records")
        compose.onNodeWithText("Saved fee records").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Phone: Not loaded")[0].performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("File: Loaded")[0].performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Records last updated").performScrollTo().assertIsDisplayed()
        captureStudiesScreenshot("backup-studies-comparison.png")
        compose.onNodeWithText("Phone: ${timestamp(study.updatedAtEpochMillis!!)}").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("File: ${timestamp(next.updatedAtEpochMillis!!)}").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("backup-choice-STUDIES").performScrollTo().performClick()
        applySelection()
        compose.waitForIdle()
        assertEquals(setOf(BackupSection.STUDIES), applied?.sections)
        assertEquals(next, applied?.result?.studentHub?.studies?.single())
    }

    @Test fun creditsProfileContextAndFinanceChangesShowActualValues() {
        val previous = study.copy(id = "study-previous", title = "Previous programme", active = false)
        val phone = hub.copy(studies = listOf(study, previous))
        val next = study.copy(earnedCredits = 66, feesLoaded = true, scholarshipsLoaded = true,
            fees = listOf(BackupStudentFee("fee", study.id, "Tuition", 20000, "EUR", 5000, "PARTIAL",
                dueEpochDay = LocalDate.of(2026, 11, 1).toEpochDay())),
            scholarships = listOf(BackupScholarshipPayment("scholarship", study.id, "Merit award", 15000, "EUR",
                paidEpochDay = LocalDate.of(2026, 10, 20).toEpochDay(), periodLabel = "2026/2027")))
        val file = phone.copy(identity = phone.identity!!.copy(faculty = "Faculty of Engineering"),
            viewedStudyId = previous.id, showPreviousStudies = true, studies = listOf(next, previous.copy(title = "Renamed programme")))
        show(phone, file)
        expand("File: Faculty of Engineering")
        compose.onNodeWithText("File: Faculty of Engineering").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Viewed study").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("File: Renamed programme")[0].performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Earned credits").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Phone: 60").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("File: 66").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Automation · Payments · Tuition").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("File: Partially paid").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Automation · Scholarships · Merit award").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Payment date").performScrollTo().assertIsDisplayed()
        assertEquals(file, BackupMerger.merge(BackupPayload(studentHub = phone), BackupPayload(studentHub = file),
            setOf(BackupSection.STUDIES)).studentHub)
    }

    @Test fun associationOnlyDifferenceHasAnExplanationWithoutExposingIdentifiers() {
        val phone = hub.copy(ownerKey = "private-phone-account-hash")
        val file = hub.copy(ownerKey = "private-file-account-hash")
        show(phone, file)
        expand("University account association")
        compose.onNodeWithText("University account association").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Phone: Existing saved record").assertIsDisplayed()
        compose.onNodeWithText("File: Different saved record").assertIsDisplayed()
        compose.onAllNodesWithText("private-phone-account-hash", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("private-file-account-hash", substring = true).assertCountEquals(0)
    }

    @Test fun scheduleWithoutSubjectsShowsOnlyCourseLinksThatWillBeApplied() {
        val mat = BackupCourse("phone-mat", "MAT", "Mathematics", 5, 1, "enrolled", "COMPULSORY")
        val local = BackupPayload(courses = listOf(mat))
        val source = BackupPayload(
            courses = listOf(mat.copy(id = "file-mat"), mat.copy(id = "file-other", code = "OTHER")),
            scheduleRules = listOf(
                BackupScheduleRule("rule-mat", "file-mat", "Math lesson", 1, 480, 540, "WEEKLY"),
                BackupScheduleRule("rule-unknown", "file-other", "Other lesson", 2, 600, 660, "WEEKLY"),
            ),
        )
        var applied: BackupRestoreSelection? = null
        show(local, source) { applied = it }
        compose.onNodeWithTag("backup-expand-SCHEDULE").performScrollTo().performClick()
        waitForText("Other lesson")
        compose.onAllNodesWithText("OTHER", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("backup-choice-SCHEDULE").performScrollTo().performClick()
        waitForText("Other lesson")
        compose.onNodeWithText("MAT ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Other lesson").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("OTHER", substring = true).assertCountEquals(0)
        applySelection()
        compose.waitForIdle()
        val selection = checkNotNull(applied)
        assertEquals(setOf(BackupSection.SCHEDULE), selection.sections)
        assertEquals("phone-mat", selection.result.scheduleRules.single { it.id == "rule-mat" }.courseId)
        assertNull(selection.result.scheduleRules.single { it.id == "rule-unknown" }.courseId)
    }

    @Test fun progressReviewShowsManualGradeScaleExamAndExcludedAssessment() {
        val course = BackupCourse("phone-mat", "MAT", "Mathematics", 5, 1, "enrolled", "COMPULSORY")
        val assessment = BackupGradeItem("test", course.id, "Quiz", "TEST", 8.0, 10.0, 0)
        val local = BackupPayload(courses = listOf(course), gradeItems = listOf(assessment))
        val file = local.copy(
            courses = listOf(course.copy(officialGrade = "B", fulfilledOnEpochDay = 20_800)),
            gradeItems = listOf(assessment.copy(contributesToGrade = false)),
            gradeOverrides = listOf(BackupGradeOverride(course.id, "A")),
            gradeScales = listOf(BackupGradeScale(course.id, 95.0, 85.0, 75.0, 65.0, 55.0)),
            examInfo = listOf(BackupExamInfo(course.id, startMinute = 780, room = "B42")),
        )
        var applied: BackupRestoreSelection? = null
        show(local, file) { applied = it }
        compose.onNodeWithTag("backup-expand-PROGRESS").performScrollTo().performClick()
        waitForText("MAT · Manual grade")
        compose.onNodeWithText("— → A").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("A 95.0%", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("13:00 · B42", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Excluded from the final grade", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("backup-choice-PROGRESS").performScrollTo().performClick()
        applySelection()
        val result = checkNotNull(applied).result
        assertEquals(file.gradeOverrides, result.gradeOverrides)
        assertEquals(file.gradeScales, result.gradeScales)
        assertEquals(file.examInfo, result.examInfo)
        assertEquals(file.gradeItems, result.gradeItems)
        assertEquals("B", result.courses.single().officialGrade)
    }

    private fun show(phone: BackupStudentHub, file: BackupStudentHub, onApply: (BackupRestoreSelection) -> Unit = {}) {
        val local = BackupPayload(studentHub = phone)
        val source = BackupPayload(studentHub = file)
        assertEquals(setOf(BackupSection.STUDIES), BackupMerger.changedSections(local, source))
        show(local, source, onApply)
    }

    private fun show(local: BackupPayload, source: BackupPayload, onApply: (BackupRestoreSelection) -> Unit) {
        val review = prepareBackupRestoreReview(BackupPayloadCodec.encode(local), BackupPayloadCodec.encode(source))
        compose.activityRule.scenario.onActivity { activity -> activity.setContent {
            TaktI18n.use(AppLanguage.ENGLISH)
            TaktTheme(AppSettings(language = AppLanguage.ENGLISH)) {
                BackupReviewPage(BackupReviewState(review, BackupReviewSource.JSON_FILE),
                    onBack = {}, onApply = { onApply(it) })
            }
        } }
    }

    private fun expand(firstDetail: String) {
        compose.onNodeWithTag("backup-expand-STUDIES").performScrollTo().performClick()
        waitForText(firstDetail)
    }

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun applySelection() {
        val enabledApply = hasText("Apply selected data") and isEnabled()
        compose.waitUntil(5_000) { compose.onAllNodes(enabledApply).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(enabledApply).assertIsDisplayed().performClick()
    }
    private fun timestamp(value: Long) = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withLocale(Locale.ENGLISH).format(Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()))
}
