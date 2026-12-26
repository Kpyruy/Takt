package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.*
import org.junit.Assert.*
import org.junit.Test

class UisStudySummaryTest {
    private val course = Course("1", "PHY", "Physics", 5, 1, CourseStatus.FULFILLED)

    @Test fun countsPassedCoursesButOnlyAveragesRecordedLetterGrades() {
        val summary = UisStudySummary(listOf(
            course.copy(officialGrade = GradeLetter.A),
            course.copy(id = "2", credits = 3, officialGrade = GradeLetter.B),
            course.copy(id = "3", gradingType = CourseGradingType.PASS_FAIL, passFailResult = PassFailResult.PASSED),
            course.copy(id = "4", status = CourseStatus.ENROLLED, officialGrade = GradeLetter.FX),
            course.copy(id = "5", status = CourseStatus.PLANNED),
            course.copy(id = "6", officialGrade = GradeLetter.B),
        ))
        assertEquals(6, summary.total)
        assertEquals(4, summary.passed)
        assertEquals(1, summary.enrolled)
        assertEquals(2, summary.grades[GradeLetter.B])
        assertEquals(2.0, summary.average!!, 0.0001)
    }

    @Test fun usesTheSixStuValuesAndCountsEveryRecordedGrade() {
        val grades = GradeLetter.entries
        assertEquals(listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0), grades.map { it.numericValue })
        val courses = grades.zip(listOf(2, 1, 6, 5, 6, 1)).flatMap { (letter, count) ->
            List(count) { course.copy(id = "$letter-$it", officialGrade = letter) }
        }
        assertEquals(50.0 / 21, UisStudySummary(courses).average!!, 0.0001)
    }

    @Test fun missingGradesAreNotZeros() {
        assertNull(UisStudySummary(listOf(course)).average)
        assertNull(UisStudySummary(emptyList()).average)
    }
}
