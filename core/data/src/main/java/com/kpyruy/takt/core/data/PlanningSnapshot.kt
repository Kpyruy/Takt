package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.ExamInfo
import com.kpyruy.takt.core.model.GradeItem
import com.kpyruy.takt.core.model.LessonAbsence
import com.kpyruy.takt.core.model.OneOffScheduleEvent
import com.kpyruy.takt.core.model.ScheduleException
import com.kpyruy.takt.core.model.ScheduleRule
import com.kpyruy.takt.core.model.StudyTask
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** A complete first frame for Home and Calendar; null means Room has not emitted yet. */
data class PlanningSnapshot(
    val courses: List<Course>,
    val absences: List<LessonAbsence>,
    val rules: List<ScheduleRule>,
    val oneOffEvents: List<OneOffScheduleEvent>,
    val exceptions: List<ScheduleException>,
    val tasks: List<StudyTask>,
    val assessments: List<GradeItem>,
    val settings: AppSettings,
    val examInfos: List<ExamInfo> = emptyList(),
)

private data class SchedulePart(
    val courses: List<Course>,
    val absences: List<LessonAbsence>,
    val rules: List<ScheduleRule>,
    val oneOffEvents: List<OneOffScheduleEvent>,
    val exceptions: List<ScheduleException>,
)

fun observePlanningSnapshot(
    studyPlan: StudyPlanRepository,
    schedule: ScheduleRepository,
    content: StudyContentRepository,
    grades: GradeRepository,
    settings: Flow<AppSettings>,
    exams: ExamRepository,
): Flow<PlanningSnapshot> {
    val schedulePart = combine(
        studyPlan.observeCourses(), schedule.observeAbsences(), schedule.observeRules(),
        schedule.observeOneOffEvents(), schedule.observeExceptions(),
    ) { courses, absences, rules, oneOffEvents, exceptions ->
        SchedulePart(courses, absences, rules, oneOffEvents, exceptions)
    }
    return combine(
        schedulePart, content.observeAllTasks(), grades.observeAllItems(), settings, exams.observeAllExamInfo(),
    ) { base, tasks, assessments, appSettings, examInfos ->
        PlanningSnapshot(
            courses = base.courses,
            absences = base.absences,
            rules = base.rules,
            oneOffEvents = base.oneOffEvents,
            exceptions = base.exceptions,
            tasks = tasks,
            assessments = assessments,
            settings = appSettings,
            examInfos = examInfos,
        )
    }
}
