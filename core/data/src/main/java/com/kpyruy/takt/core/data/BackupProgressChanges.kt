package com.kpyruy.takt.core.data

data class BackupValueChange<T> internal constructor(val before: T?, val after: T?)

class BackupProgressChanges internal constructor(before: BackupPayload, after: BackupPayload) {
    val courses = changes(before.courses, after.courses, BackupCourse::id).filter { change ->
        val old = change.before
        val new = change.after
        old?.status != new?.status || old?.passFailResult != new?.passFailResult ||
            old?.officialGrade != new?.officialGrade || old?.fulfilledOnEpochDay != new?.fulfilledOnEpochDay
    }
    val assessments = changes(before.gradeItems, after.gradeItems, BackupGradeItem::id)
    val tasks = changes(before.studyTasks, after.studyTasks, BackupStudyTask::id)
    val scales = changes(before.gradeScales, after.gradeScales, BackupGradeScale::courseId)
    val overrides = changes(before.gradeOverrides, after.gradeOverrides, BackupGradeOverride::courseId)
    val exams = changes(before.examInfo, after.examInfo, BackupExamInfo::courseId)

    val isEmpty: Boolean get() = courses.isEmpty() && assessments.isEmpty() && tasks.isEmpty() &&
        scales.isEmpty() && overrides.isEmpty() && exams.isEmpty()

    private fun <T> changes(before: List<T>, after: List<T>, key: (T) -> String): List<BackupValueChange<T>> {
        val old = before.associateBy(key)
        val updated = after.associateBy(key)
        return (updated.keys + old.keys).mapNotNull { id ->
            val first = old[id]
            val second = updated[id]
            if (first == second) null else BackupValueChange(first, second)
        }
    }
}
