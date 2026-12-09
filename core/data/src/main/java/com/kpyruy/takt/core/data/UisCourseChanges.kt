package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.data.uis.UisStudyPlan
import com.kpyruy.takt.core.data.uis.UisStudyResult
import kotlinx.serialization.Serializable

@Serializable
internal data class UisCourseWatch(
    val studyId: String,
    val courses: Map<String, UisWatchedCourse>,
) {
    fun changedSince(previous: UisCourseWatch?): Boolean =
        previous?.studyId == studyId && courses != previous.courses
}

@Serializable
internal data class UisWatchedCourse(
    val title: String,
    val credits: Int,
    val semester: Int,
    val status: String,
    val requirement: String,
    val grading: String,
    val result: String?,
)

internal fun UisStudyPlan.watchSnapshot(
    results: Map<String, UisStudyResult>,
    previous: UisCourseWatch?,
): UisCourseWatch {
    val earlier = previous?.takeIf { it.studyId == studyId }?.courses.orEmpty()
    return UisCourseWatch(studyId, courses.associate { course ->
        val result = results[course.code]?.grade?.name ?: earlier[course.code]?.result
        course.code to UisWatchedCourse(course.title, course.credits, course.semester, course.status.storageValue,
            course.requirementType.name, course.gradingType.name, result)
    })
}
