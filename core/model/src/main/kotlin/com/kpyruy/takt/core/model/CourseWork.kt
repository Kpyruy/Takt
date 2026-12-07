package com.kpyruy.takt.core.model

import java.time.LocalDate

object CourseWork {
    /** Explicit assessments take precedence over matching legacy scored tasks. */
    fun scoredItems(tasks: List<StudyTask>, assessments: List<GradeItem>): List<GradeItem> =
        assessments.filter { it.contributesToGrade } + tasksNotRepresentedByAssessments(tasks, assessments).mapNotNull { it.asScoredGradeItem() }

    fun tasksNotRepresentedByAssessments(
        tasks: List<StudyTask>,
        assessments: List<GradeItem>,
    ): List<StudyTask> {
        val availableMatches = assessments.asSequence()
            .filterNot { it.type == GradeItemType.EXAM }
            .groupingBy { WorkIdentity(it.courseId, it.title.trim().lowercase(), it.dueDate, it.maxPoints) }
            .eachCount().toMutableMap()
        return tasks.filter { task ->
            val maximum = task.maxPoints ?: return@filter true
            val key = WorkIdentity(task.courseId, task.title.trim().lowercase(), task.dueDate, maximum)
            val matches = availableMatches[key] ?: 0
            if (matches == 0) true else {
                availableMatches[key] = matches - 1
                false
            }
        }
    }

    private data class WorkIdentity(
        val courseId: String,
        val title: String,
        val dueDate: LocalDate?,
        val maxPoints: Double,
    )

    fun allSubmitted(tasks: List<StudyTask>, assessments: List<GradeItem>): Boolean =
        (tasks.isNotEmpty() || assessments.isNotEmpty()) &&
            tasksNotRepresentedByAssessments(tasks, assessments).all { it.completed } &&
            assessments.all { it.isSubmitted }

    /** The home task feed omits exams, which are presented separately there. */
    fun actionable(items: List<GradeItem>): List<GradeItem> =
        items.filterNot { it.type == GradeItemType.EXAM }
}
