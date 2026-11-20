package com.kpyruy.takt.app

import android.content.Context
import com.kpyruy.takt.core.data.RoomStudentHubStore
import com.kpyruy.takt.core.data.TaktDataContainer
import com.kpyruy.takt.core.database.CourseEntity
import com.kpyruy.takt.core.model.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * Fictional START showcase data. A separate package name and database isolate this
 * content from Takt installations. Edits made by presenters survive process restarts.
 */
internal suspend fun seedInteractiveDemo(context: Context, data: TaktDataContainer) {
    check(com.kpyruy.takt.BuildConfig.DEMO_MODE)
    val state = context.getSharedPreferences("takt_demo_fixture", Context.MODE_PRIVATE)
    if (!state.getBoolean("seeded_v1", false)) {

    val courses = listOf(
        sampleCourse("demo-physics", "FYZI", "Fyzika I", 6),
        sampleCourse("demo-math", "MATM", "Matematika II", 7),
        sampleCourse("demo-controls", "TPAR", "Technické prostriedky automatizovaného riadenia", 5),
        sampleCourse("demo-programming", "PROG", "Programovanie", 5),
        sampleCourse("demo-materials", "MATE", "Náuka o materiáloch", 4),
        sampleCourse("demo-english", "ANJA", "Anglický jazyk", 2),
    )
    data.database.courseDao().insertAll(courses)
    data.settingsRepository.setLanguage(AppLanguage.SLOVAK)
    data.settingsRepository.setCurrentSemester(3)
    data.studyPlanRepository.setGradingType("demo-physics", CourseGradingType.EXAM_LETTER)
    data.studyPlanRepository.setGradingType("demo-controls", CourseGradingType.EXAM_LETTER)

    val subjects = listOf(
        Triple("demo-physics", "Fyzika I", "T02.04"),
        Triple("demo-math", "Matematika II", "T01.12"),
        Triple("demo-controls", "Technické prostriedky automatizovaného riadenia", "T02.05"),
        Triple("demo-programming", "Programovanie", "PC učebňa"),
        Triple("demo-materials", "Náuka o materiáloch", "Laboratórium"),
    )
    val schedules = listOf(
        demoLesson("phy-mon", subjects[0], DayOfWeek.MONDAY, 8, 0, 9, 30, LessonType.LECTURE),
        demoLesson("math-mon", subjects[1], DayOfWeek.MONDAY, 10, 0, 11, 30, LessonType.PRACTICE),
        demoLesson("prog-tue", subjects[3], DayOfWeek.TUESDAY, 9, 0, 10, 30, LessonType.LAB),
        demoLesson("ctrl-tue", subjects[2], DayOfWeek.TUESDAY, 13, 0, 14, 30, LessonType.LECTURE),
        demoLesson("phy-wed", subjects[0], DayOfWeek.WEDNESDAY, 9, 0, 10, 30, LessonType.PRACTICE),
        demoLesson("mat-thu", subjects[4], DayOfWeek.THURSDAY, 11, 0, 12, 30, LessonType.LAB),
        demoLesson("math-fri", subjects[1], DayOfWeek.FRIDAY, 8, 0, 9, 30, LessonType.LECTURE),
    )
    schedules.forEach { data.scheduleRepository.upsertRule(it) }

    val today = LocalDate.now()
    listOf(
        StudyTask("demo-task-phy", "demo-physics", "Vyriešiť príklady z dynamiky", "Pripraviť sa na cvičenie.", today.plusDays(1), false),
        StudyTask("demo-task-math", "demo-math", "Domáca úloha – integrály", null, today.plusDays(3), false),
        StudyTask("demo-task-prog", "demo-programming", "Odovzdať programovací projekt", null, today.plusDays(5), false),
        StudyTask("demo-task-controls", "demo-controls", "Pripraviť laboratórny protokol", null, today.minusDays(1), true),
    ).forEach { data.studyContentRepository.upsertTask(it) }

    listOf(
        GradeItem("demo-grade-phy-lab", "demo-physics", "Laboratórne meranie", GradeItemType.LAB, 16.0, 20.0),
        GradeItem("demo-grade-phy-test", "demo-physics", "Priebežný test", GradeItemType.TEST, 8.0, 10.0),
        GradeItem("demo-grade-phy-exam", "demo-physics", "Skúška", GradeItemType.EXAM, 0.0, 60.0,
            dueDate = today.plusDays(26), completed = false),
        GradeItem("demo-grade-math", "demo-math", "Písomka", GradeItemType.TEST, 18.0, 25.0),
        GradeItem("demo-grade-controls", "demo-controls", "Semestrálny projekt", GradeItemType.PROJECT, 21.0, 30.0),
        GradeItem("demo-grade-controls-exam", "demo-controls", "Skúška", GradeItemType.EXAM, 0.0, 70.0,
            dueDate = today.plusDays(32), completed = false),
        GradeItem("demo-grade-prog", "demo-programming", "Programovací projekt", GradeItemType.PROJECT, 24.0, 30.0),
    ).forEach { data.gradeRepository.upsertItem(it) }

    data.examRepository.upsertExamInfo(ExamInfo(
        courseId = "demo-physics", gradeItemId = "demo-grade-phy-exam",
        date = today.plusDays(26), startTime = LocalTime.of(9, 0),
        endTime = LocalTime.of(11, 0), room = "T02.04",
    ))
    data.examRepository.upsertExamInfo(ExamInfo(
        courseId = "demo-controls", gradeItemId = "demo-grade-controls-exam",
        date = today.plusDays(32), startTime = LocalTime.of(10, 0),
        endTime = LocalTime.of(12, 0), room = "T02.05",
    ))
    val study = StudentStudy(
        id = "demo-study", title = "Automatizácia a informatizácia strojov a procesov",
        university = "Ukážková technická univerzita", degree = "Bc.",
        periodLabel = "2025/2026 – 2027/2028", active = true,
        currentSemester = 3, earnedCredits = 61, requiredCredits = 180,
        feesLoaded = true, scholarshipsLoaded = true,
    )
    RoomStudentHubStore(data.database).write(StudentHubSnapshot(
        identity = StudentIdentity(name = "Alex Demo", university = "Ukážková technická univerzita",
            faculty = "Fakulta technológií", studentNumber = "DEMO-0001"),
        studies = listOf(study), currentStudyId = study.id, viewedStudyId = study.id,
        displayName = "Alex Demo",
    ))
    check(state.edit().putBoolean("seeded_v1", true).commit())
    }

    // One-time, non-destructive upgrade for demo APKs already installed on phones.
    // Keep existing local tasks, grades, edited names and configured periods.
    if (!state.getBoolean("seeded_v2", false)) {
        val existingSettings = data.settingsRepository.settings.value
        if (existingSettings.semesterPeriods[3]?.isEmpty != false) {
            data.settingsRepository.setSemesterPeriods(
                existingSettings.semesterPeriods + (3 to demoWinterSemester2026())
            )
        }
        if (existingSettings.language == AppLanguage.UKRAINIAN) {
            data.settingsRepository.setLanguage(AppLanguage.SLOVAK)
        }
        val hubStore = RoomStudentHubStore(data.database)
        val current = hubStore.read() ?: error("Demo profile is missing")
        val updated = withDemoIsicFee(current)
        if (updated != current) hubStore.write(updated)
        check(state.edit().putBoolean("seeded_v2", true).commit())
    }
}

private fun sampleCourse(id: String, code: String, title: String, credits: Int) = CourseEntity(
    id = id, code = code, title = title, credits = credits, semester = 3,
    status = CourseStatus.ENROLLED.storageValue,
    requirementType = CourseRequirementType.COMPULSORY.name,
    syllabusUrl = null,
)

private fun demoLesson(
    id: String, subject: Triple<String, String, String>, day: DayOfWeek,
    startHour: Int, startMinute: Int, endHour: Int, endMinute: Int, type: LessonType,
) = ScheduleRule(
    id = id, courseId = subject.first, title = subject.second, dayOfWeek = day,
    startTime = LocalTime.of(startHour, startMinute),
    endTime = LocalTime.of(endHour, endMinute),
    recurrence = ScheduleRecurrence.WEEKLY, room = subject.third, lessonType = type,
)
