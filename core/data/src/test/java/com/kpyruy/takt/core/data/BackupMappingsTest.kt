package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.database.CourseEntity
import com.kpyruy.takt.core.database.ExamInfoEntity
import com.kpyruy.takt.core.database.ExamMaterialEntity
import com.kpyruy.takt.core.database.GradeItemEntity
import com.kpyruy.takt.core.database.StudyTaskEntity
import com.kpyruy.takt.core.data.uis.parseUisStudySemester
import com.kpyruy.takt.core.model.AppSettings
import org.junit.Assert.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class BackupMappingsTest {
    @Test fun freshRestoreKeepsTheUisFormulaResultAlongsideTheManualSelection() {
        val semester = parseUisStudySemester("[term 5, year 2]")
        val raw = BackupPayloadCodec.encode(BackupPayload(uisCurrentSemester = semester,
            settings = BackupSettings(currentSemester = 5)))
        val restored = BackupPayloadCodec.decode(raw).restoredSettings(AppSettings(), wallpaper = null)
        assertEquals(5, restored.currentSemester)
        assertEquals(3, restored.effectiveCurrentSemester(emptyList()))
    }

    @Test fun uisSemesterKeepsItsBackupFieldAcrossAppVersions() {
        val backup = BackupPayloadCodec.decode("""{"version":12,"courses":[],"aisCurrentSemester":3}""")

        assertEquals(3, backup.uisCurrentSemester)
        val exported = Json.parseToJsonElement(BackupPayloadCodec.encode(backup)).jsonObject
        assertEquals("3", exported.getValue("aisCurrentSemester").jsonPrimitive.content)
    }

    @Test fun homeWorkFilterAndSemesterPeriodsSurviveBackupMapping() {
        val settings = com.kpyruy.takt.core.model.AppSettings(
            currentSemester = 5,
            language = com.kpyruy.takt.core.model.AppLanguage.ENGLISH,
            homeWorkFilter = com.kpyruy.takt.core.model.HomeWorkFilter(
                period = com.kpyruy.takt.core.model.HomeWorkPeriod.SEVEN_DAYS,
                courseId = "TPAR_6B",
                types = setOf(com.kpyruy.takt.core.model.GradeItemType.TEST, null),
                fromDate = java.time.LocalDate.of(2026, 10, 1),
            ),
            semesterPeriods = mapOf(5 to com.kpyruy.takt.core.model.SemesterPeriod(
                studyStart = java.time.LocalDate.of(2026, 9, 1),
                studyEnd = java.time.LocalDate.of(2026, 12, 18),
                examStart = java.time.LocalDate.of(2027, 1, 11),
                examEnd = java.time.LocalDate.of(2027, 2, 5),
                assessmentMode = com.kpyruy.takt.core.model.AssessmentPhaseMode.EXAM,
            )),
        )
        assertEquals(settings, settings.toBackup().toModel())
    }

    @Test fun importingSettingsKeepsLocalUisSemesterAheadOfRetake() {
        val courses = listOf(
            com.kpyruy.takt.core.model.Course("retake", "OLD", "Retake", 5, 6,
                com.kpyruy.takt.core.model.CourseStatus.ENROLLED),
            com.kpyruy.takt.core.model.Course("current", "NOW", "Current", 5, 3,
                com.kpyruy.takt.core.model.CourseStatus.ENROLLED),
        )
        assertEquals(3, BackupSettings().toModel(localUisCurrentSemester = 3)
            .effectiveCurrentSemester(courses))
    }

    @Test
    fun noteAttachments_surviveBackupMapping() {
        val entity = com.kpyruy.takt.core.database.CourseNoteEntity(
            id = "note", courseId = "DIVR_6B", title = "Materials", content = "",
            updatedAtEpochMillis = 42,
            attachmentsJson = NoteAttachmentCodec.encode(
                listOf(com.kpyruy.takt.core.model.NoteAttachment("diagram.png", TaktMaterialReference.encode("DIVR_6B", "file.png"), "image/png"),
                    com.kpyruy.takt.core.model.NoteAttachment.webLink("https://example.com/notes", "Lecture notes"))
            ),
        )
        assertEquals(entity, entity.toBackup().toEntity())
    }

    @Test
    fun course_roundTripsAcademicFieldsThroughBackupDto() {
        val entity = CourseEntity(
            id = "c1",
            code = "C1",
            title = "Course",
            credits = 5,
            semester = 3,
            status = "enrolled",
            requirementType = "COMPULSORY",
            syllabusUrl = null,
            gradingType = "PASS_FAIL",
            passFailResult = "PASSED",
            iconKey = "Science",
            officialGrade = "B",
            fulfilledOnEpochDay = java.time.LocalDate.of(2026, 6, 8).toEpochDay(),
        )

        assertEquals(entity, entity.toBackup().toEntity())
    }

    @Test
    fun gradeItem_roundTripsThroughBackupDto() {
        val entity = GradeItemEntity(
            id = "g1",
            courseId = "FYZI_6B",
            title = "Test",
            type = "TEST",
            earnedPoints = 18.0,
            maxPoints = 20.0,
            recordedAtEpochMillis = 123L,
            dueDateEpochDay = 20730L,
            completed = false,
            requiredForExam = true,
            minimumPointsForExam = 12.0,
            lessonId = "physics-friday-rule",
            durationMinutes = 45,
        )

        assertEquals(entity, entity.toBackup().toEntity())
    }

    @Test
    fun studyTask_roundTripsThroughBackupDto() {
        val entity = StudyTaskEntity(
            id = "t1",
            courseId = "ZAST_6B",
            title = "Homework",
            description = "Page 4",
            dueDateEpochDay = 20730L,
            completed = false,
            requiredForExam = true,
            earnedPoints = 4.0,
            maxPoints = 10.0,
            minimumPointsForExam = 5.0,
        )

        assertEquals(entity, entity.toBackup().toEntity())
    }

    @Test
    fun examInfo_roundTripsThroughBackupDto() {
        val entity = ExamInfoEntity(
            courseId = "FYZI_6B",
            gradeItemId = "exam-1",
            dateEpochDay = 20838L,
            startMinute = 570,
            endMinute = 660,
            room = "T-068",
            attemptNumber = 2,
            maxAttempts = 3,
            notes = "Bring calculator",
        )

        assertEquals(entity, entity.toBackup().toEntity())
    }

    @Test
    fun examMaterial_roundTripsThroughBackupDto() {
        val entity = ExamMaterialEntity(
            id = "m1",
            courseId = "FYZI_6B",
            title = "Vzorce",
            uri = "content://example/formulas",
        )

        assertEquals(entity, entity.toBackup().toEntity())
    }
}
