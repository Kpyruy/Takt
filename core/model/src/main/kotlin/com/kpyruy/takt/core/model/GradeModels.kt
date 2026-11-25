package com.kpyruy.takt.core.model

import java.time.LocalDate

enum class GradeItemType(val label: String) {
    TEST(UiKey.TEXT_TEST_532EAABD),
    MIDTERM(UiKey.TEXT_TEST_532EAABD), // Legacy backup value; new work uses TEST.
    LAB(UiKey.TEXT_LAB),
    SEMINAR(UiKey.TEXT_SEMINAR),
    HOMEWORK(UiKey.WORK_TYPE_HOMEWORK),
    PROJECT(UiKey.TEXT_PROJECT),
    ORAL(UiKey.TEXT_ORAL_ANSWER),
    EXAM(UiKey.TEXT_EXAM),
    OTHER(UiKey.TEXT_OTHER),
}

data class GradeItem(
    val id: String,
    val courseId: String,
    val title: String,
    val type: GradeItemType,
    val earnedPoints: Double,
    val maxPoints: Double,
    val recordedAtEpochMillis: Long = 0L,
    val dueDate: LocalDate? = null,
    val completed: Boolean = true,
    val requiredForExam: Boolean = false,
    val minimumPointsForExam: Double? = null,
    val lessonId: String? = null,
    val durationMinutes: Int? = null,
    val contributesToGrade: Boolean = true,
    val awaitingResult: Boolean = false,
) {
    init {
        require(maxPoints > 0.0) { "maxPoints must be positive" }
        require(earnedPoints >= 0.0) { "earnedPoints cannot be negative" }
        require(minimumPointsForExam == null ||
            (minimumPointsForExam.isFinite() && minimumPointsForExam >= 0.0 && minimumPointsForExam <= maxPoints)) {
            "minimumPointsForExam must be between 0 and maxPoints"
        }
        require(durationMinutes == null || durationMinutes > 0) { "durationMinutes must be positive" }
    }

    val isAwaitingResult: Boolean get() = awaitingResult && !completed
    val isSubmitted: Boolean get() = completed || awaitingResult
    fun isOverdue(today: LocalDate): Boolean = !isSubmitted && dueDate?.isBefore(today) == true

    val meetsAdmissionRequirement: Boolean
        get() = isSubmitted && (minimumPointsForExam == null || (completed && earnedPoints >= minimumPointsForExam))
}

data class GradeSummary(
    val earnedPoints: Double,
    val maxPoints: Double,
    val percentage: Double,
    val letter: GradeLetter?,
) {
    companion object {
        fun calculate(
            items: List<GradeItem>,
            scale: GradeScale,
            manualLetter: GradeLetter? = null,
        ): GradeSummary {
            val graded = items.filter { it.contributesToGrade }
            val earned = graded.filter { it.completed }.sumOf { it.earnedPoints }
            val max = graded.sumOf { it.maxPoints }
            if (max <= 0.0) {
                return GradeSummary(
                    earnedPoints = 0.0,
                    maxPoints = 0.0,
                    percentage = 0.0,
                    letter = manualLetter,
                )
            }

            val percentage = (earned / max * 100.0).coerceIn(0.0, 100.0)
            return GradeSummary(
                earnedPoints = earned,
                maxPoints = max,
                percentage = percentage,
                letter = manualLetter ?: scale.gradeFor(percentage),
            )
        }
    }
}

data class GradeProjection(
    val securedPoints: Double,
    val totalPoints: Double,
    val maximumPossiblePoints: Double,
    val examRemainingPoints: Double,
    val minimumPossibleLetter: GradeLetter?,
    val maximumPossibleLetter: GradeLetter?,
    val examPointsNeeded: Map<GradeLetter, Double?>,
) {
    fun percentage(points: Double): Double =
        if (totalPoints > 0) (points / totalPoints * 100).coerceIn(0.0, 100.0) else 0.0

    companion object {
        fun calculate(
            items: List<GradeItem>,
            scale: GradeScale,
            inferExamWeight: Boolean = false,
        ): GradeProjection {
            val graded = items.filter { it.contributesToGrade }
            val allocated = graded.sumOf { it.maxPoints }
            val unallocatedExam = if (inferExamWeight && graded.none { it.type == GradeItemType.EXAM }) {
                (100.0 - allocated).coerceAtLeast(0.0)
            } else 0.0
            if (allocated + unallocatedExam <= 0.0) {
                return GradeProjection(
                    securedPoints = 0.0,
                    totalPoints = 0.0,
                    maximumPossiblePoints = 0.0,
                    examRemainingPoints = 0.0,
                    minimumPossibleLetter = null,
                    maximumPossibleLetter = null,
                    examPointsNeeded = GradeLetter.entries.associateWith { null },
                )
            }

            val total = allocated + unallocatedExam
            val secured = graded.filter { it.completed }.sumOf { it.earnedPoints }
            val unfinished = graded.filterNot { it.completed }
            val maximum = secured + unfinished.sumOf { it.maxPoints } + unallocatedExam
            val examRemaining = unfinished.firstOrNull { it.type == GradeItemType.EXAM }?.maxPoints ?: unallocatedExam

            fun letter(points: Double): GradeLetter =
                scale.gradeFor((points / total * 100.0).coerceIn(0.0, 100.0))

            val pendingNonExamMax = unfinished
                .filterNot { it.type == GradeItemType.EXAM }
                .sumOf { it.maxPoints }
            val pointsBeforeExamPotential = secured + pendingNonExamMax

            val examNeeded = GradeLetter.entries.associateWith { grade ->
                if (grade == GradeLetter.FX || examRemaining <= 0.0) {
                    null
                } else {
                    val threshold = scale.bands
                        .first { it.grade == grade }
                        .minimumPercentage
                    val thresholdPoints = total * threshold / 100.0
                    val needed = (thresholdPoints - pointsBeforeExamPotential).coerceAtLeast(0.0)
                    needed.takeIf { it <= examRemaining }
                }
            }

            return GradeProjection(
                securedPoints = secured,
                totalPoints = total,
                maximumPossiblePoints = maximum,
                examRemainingPoints = examRemaining,
                minimumPossibleLetter = letter(secured),
                maximumPossibleLetter = letter(maximum),
                examPointsNeeded = examNeeded,
            )
        }
    }
}

object GradeBook {
    fun recent(
        items: List<GradeItem>,
        limit: Int,
    ): List<GradeItem> {
        require(limit >= 0)
        return items
            .sortedWith(
                compareByDescending<GradeItem> { it.recordedAtEpochMillis }
                    .thenBy { it.title }
            )
            .take(limit)
    }
}
