package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.CourseGradingType
import com.kpyruy.takt.core.model.CourseStatus
import com.kpyruy.takt.core.model.GradeLetter

/** Snapshot of the incoming plan before any local corrections or pending merges. */
class UisStudySummary(courses: List<Course>) {
    val total = courses.size
    val passed = courses.count { it.status == CourseStatus.FULFILLED }
    val enrolled = courses.count { it.status == CourseStatus.ENROLLED }
    val grades = courses.filter { it.gradingType != CourseGradingType.PASS_FAIL }
        .mapNotNull { it.officialGrade }.groupingBy { it }.eachCount()
    val average = if (grades.isEmpty()) null else grades.entries.sumOf { (grade, count) ->
        count * grade.numericValue
    } / grades.values.sum()
}
