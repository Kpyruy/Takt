package com.kpyruy.takt.feature.subjects

import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.ui.i18n.t

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.AssessmentPhase
import com.kpyruy.takt.core.model.CourseGradingType
import com.kpyruy.takt.core.model.CourseRequirementType
import com.kpyruy.takt.core.model.ExamEligibility
import com.kpyruy.takt.core.model.GradeItem
import com.kpyruy.takt.core.model.GradeItemType
import com.kpyruy.takt.core.model.GradeLetter
import com.kpyruy.takt.core.model.GradeProjection
import com.kpyruy.takt.core.model.GradeScale
import com.kpyruy.takt.core.model.GradeSummary
import com.kpyruy.takt.core.model.PassFailResult
import com.kpyruy.takt.core.model.StudyTask
import com.kpyruy.takt.core.model.CourseWork
import com.kpyruy.takt.core.model.CourseNote
import com.kpyruy.takt.core.ui.components.SectionCard
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun CourseOverviewTab(
    course: Course,
    phase: AssessmentPhase,
    gradeItems: List<GradeItem>,
    gradeScale: GradeScale,
    inferExamWeight: Boolean,
    tasks: List<StudyTask>,
    eligibility: ExamEligibility,
    showFinalGrade: Boolean,
    manualGrade: GradeLetter?,
    onManualGradeChange: (GradeLetter?) -> Unit,
    onTaskCompleted: (StudyTask, Boolean) -> Unit,
    onEditTask: (StudyTask) -> Unit,
    onEditGrade: (GradeItem) -> Unit,
    onExam: () -> Unit,
    nextLesson: com.kpyruy.takt.core.model.ResolvedScheduleEvent? = null,
    onSettings: (() -> Unit)? = null,
    teachersContent: @Composable () -> Unit = {},
    documentsContent: @Composable () -> Unit = {},
) {
    val allGradedWork = remember(tasks, gradeItems) { CourseWork.scoredItems(tasks, gradeItems) }
    val projection = remember(allGradedWork, gradeScale, inferExamWeight) {
        GradeProjection.calculate(allGradedWork, gradeScale, inferExamWeight)
    }
    val coursework = remember(allGradedWork) { allGradedWork.filterNot { it.type == GradeItemType.EXAM } }
    val earned = remember(coursework) { coursework.filter { it.completed }.sumOf { it.earnedPoints } }
    val maximum = remember(coursework) { coursework.sumOf { it.maxPoints } }
    val currentGrade = if (!inferExamWeight && course.officialGrade == null && course.gradingType == CourseGradingType.CONTINUOUS_LETTER &&
        (manualGrade != null || allGradedWork.any { it.completed })) {
        GradeSummary.calculate(allGradedWork, gradeScale, manualGrade).letter
    } else null
    val requiredTasks = remember(tasks) { tasks.filter { it.requiredForExam }.sortedBy { it.completed } }
    val requiredGrades = remember(gradeItems) { gradeItems.filter { it.requiredForExam }.sortedBy { it.completed } }
    val hasExam = course.gradingType != CourseGradingType.PASS_FAIL &&
        (inferExamWeight || phase == AssessmentPhase.EXAM || gradeItems.any { it.type == GradeItemType.EXAM })
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        course.officialGrade?.let { grade ->
            SectionCard {
                Text(t(UiKey.TEXT_OFFICIAL_UIS_GRADE), style = MaterialTheme.typography.titleMedium)
                Text(grade.name, style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary)
                course.fulfilledOn?.let { date ->
                    Text(t(UiKey.TEXT_COMPLETION_DATE) + ": " + date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (course.gradingType != CourseGradingType.PASS_FAIL) {
            SubjectPanel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val earnedProgress = if (maximum > 0) (earned / maximum).coerceIn(0.0, 1.0) else 0.0
                    OverviewMetric(t(UiKey.TEXT_EARNED), "${earned.displayNumber()}/${maximum.displayNumber()}", earnedProgress,
                        Modifier.weight(1f))
                    VerticalDivider(Modifier.height(74.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    val potential = if (maximum == 0.0) 100.0 else projection.percentage(projection.maximumPossiblePoints)
                    OverviewMetric(t(UiKey.TEXT_POTENTIAL), "${potential.displayNumber()}%", potential / 100,
                        Modifier.weight(1f))
                }
                currentGrade?.let { SmallText(t(UiKey.TEXT_CURRENT_GRADE) + ": " + it.name) }
            }
        }
        else if (course.passFailResult != null) SubjectPanel {
            Text(t(UiKey.TEXT_CURRENT_RESULT), style = MaterialTheme.typography.titleMedium)
            Text(when(course.passFailResult) { PassFailResult.PASSED -> t(UiKey.TEXT_PASSED); PassFailResult.FAILED -> t(UiKey.TEXT_FAILED); null -> "" })
        }
        if (hasExam || eligibility.requiredCount > 0) SubjectPanel {
            Text(t(UiKey.TEXT_EXAM_ELIGIBILITY), style = MaterialTheme.typography.titleMedium)
            Text("${eligibility.completedCount}/${eligibility.requiredCount}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(progress = { if (eligibility.requiredCount > 0) eligibility.completedCount.toFloat() / eligibility.requiredCount else 0f },
                modifier = Modifier.fillMaxWidth().height(7.dp), gapSize = 0.dp, drawStopIndicator = {})
            requiredTasks.forEach { task ->
                AdmissionWorkRow(task.id, task.title, GradeItemType.HOMEWORK, task.minimumPointsForExam,
                    task.completed, task.meetsAdmissionRequirement,
                    onToggle = { onTaskCompleted(task, it) }) { onEditTask(task) }
            }
            requiredGrades.forEach { grade ->
                AdmissionWorkRow(grade.id, grade.title, grade.type, grade.minimumPointsForExam,
                    grade.completed, grade.meetsAdmissionRequirement, grade.isAwaitingResult) { onEditGrade(grade) }
            }
            if (requiredTasks.isEmpty() && requiredGrades.isEmpty()) SmallText(t(UiKey.TEXT_NO_REQUIRED_WORK_MARKED), Modifier.padding(vertical = 16.dp))
        }
        nextLesson?.let { lesson ->
            SubjectPanel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.CalendarMonth, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SmallText(t(UiKey.TEXT_NEXT_CLASS))
                        Text(lesson.date.format(DateTimeFormatter.ofPattern("EEEE, dd.MM", com.kpyruy.takt.core.ui.i18n.TaktI18n.locale)) +
                            " · ${lesson.startTime}–${lesson.endTime}", style = MaterialTheme.typography.titleSmall)
                        SmallText(t(lesson.lessonType.label) + lesson.room?.let { " · " + t(UiKey.TEXT_ROOM) + " $it" }.orEmpty())
                    }
                }
            }
        }
        teachersContent()
        if (hasExam) SubjectPanel { ResourceRow(t(UiKey.TEXT_PREPARATION_FOR_THE_EXAM), t(UiKey.TEXT_DATE_AND_TARGET_GRADE), onExam) }
        if (showFinalGrade && course.gradingType != CourseGradingType.PASS_FAIL && course.officialGrade == null) {
            ManualGradeSection(manualGrade, onManualGradeChange)
        }
        course.syllabusUrl?.let { url -> val uriHandler = LocalUriHandler.current; SubjectPanel {
            ResourceRow(t(UiKey.TEXT_COURSE_SYLLABUS), course.code) { runCatching { uriHandler.openUri(url) } }
        } }
        documentsContent()
        onSettings?.let { open ->
            SubjectPanel {
                Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.Settings, null)
                    Text(t(UiKey.TEXT_SUBJECT_SETTINGS), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(Icons.Default.ChevronRight, null)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun AdmissionWorkRow(
    id: String,
    title: String,
    type: GradeItemType,
    minimum: Double?,
    completed: Boolean,
    meetsRequirement: Boolean,
    awaitingResult: Boolean = false,
    onToggle: ((Boolean) -> Unit)? = null,
    onEdit: () -> Unit,
) {
    val passed = completed && meetsRequirement
    val status = t(when {
        passed -> UiKey.TEXT_PASSED
        completed -> UiKey.TEXT_SCORE_THRESHOLD_NOT_MET
        awaitingResult -> UiKey.TEXT_AWAITING_GRADE
        else -> UiKey.TEXT_PENDING
    })
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.outlineVariant)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("admission-work-$id")
            .semantics { stateDescription = status }.clickable(onClick = onEdit).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GradeTypeIcon(type, Modifier.size(28.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            minimum?.let { SmallText(t(UiKey.TEXT_MINIMUM_3E72FBEC) + it.displayNumber() + t(UiKey.TEXT_PTS_77846466)) }
        }
        val (statusIcon, tint) = when {
            passed -> Icons.Outlined.Check to colors.primary
            completed -> Icons.Outlined.Close to colors.error
            else -> Icons.Outlined.Schedule to colors.onSurfaceVariant
        }
        val toggle = if (onToggle == null) Modifier else {
            val label = t(uiMessage(UiKey.FORMAT_COMPLETED_VALUE, title))
            Modifier.semantics { contentDescription = label }
                .toggleable(value = completed, role = Role.Checkbox, onValueChange = onToggle)
        }
        Box(Modifier.size(48.dp).then(toggle), contentAlignment = Alignment.CenterEnd) {
            Icon(statusIcon, null, Modifier.size(18.dp).testTag("admission-status-$id"), tint = tint)
        }
    }
}

@Composable private fun OverviewMetric(label: String, value: String, progress: Double, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        SmallText(label)
        Text(value, fontSize = 24.sp, lineHeight = 30.sp,
            fontWeight = FontWeight.Bold)
        LinearProgressIndicator(progress = { progress.toFloat() },
            modifier = Modifier.fillMaxWidth().height(6.dp), gapSize = 0.dp, drawStopIndicator = {})
    }
}

@Composable private fun ResourceRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.Description, null, Modifier.padding(10.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary) }
        Column(Modifier.weight(1f)) { Text(title, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold); SmallText(subtitle) }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp))
    }
}
