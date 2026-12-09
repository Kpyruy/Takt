package com.kpyruy.takt.feature.subjects

import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UisExamAttempt
import com.kpyruy.takt.core.data.attemptNumber
import com.kpyruy.takt.core.data.uisExamNow
import com.kpyruy.takt.core.ui.components.ExamAttemptResult
import com.kpyruy.takt.core.ui.components.TaktIconButton
import java.time.LocalDate
import com.kpyruy.takt.core.model.ExamEligibility
import com.kpyruy.takt.core.model.ExamInfo
import com.kpyruy.takt.core.model.GradeItem
import com.kpyruy.takt.core.model.GradeItemType
import com.kpyruy.takt.core.model.GradeLetter
import com.kpyruy.takt.core.model.GradeProjection
import com.kpyruy.takt.core.model.GradeScale
import com.kpyruy.takt.core.model.StudyTask
import com.kpyruy.takt.core.model.CourseWork
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.components.TaktSegmentedTabs
import com.kpyruy.takt.core.ui.components.GlassSurface
import com.kpyruy.takt.core.ui.components.glassSurface
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import java.time.format.DateTimeFormatter
import com.kpyruy.takt.core.ui.i18n.TaktI18n

@Composable
internal fun CourseExamTab(
    courseId: String,
    gradeItems: List<GradeItem>,
    gradeScale: GradeScale,
    inferExamWeight: Boolean,
    tasks: List<StudyTask>,
    eligibility: ExamEligibility,
    examInfo: ExamInfo?,
    onSaveExamInfo: (ExamInfo) -> Unit,
    onAdmission: () -> Unit,
    registeredExams: List<UisExamTerm>,
    examAttempts: List<UisExamAttempt>,
    onOpenExamTerms: (() -> Unit)?,
) {
    var showEditor by remember { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf(GradeLetter.A) }
    val allGradedWork = remember(gradeItems, tasks) { CourseWork.scoredItems(tasks, gradeItems) }
    val projection = remember(allGradedWork, gradeScale, inferExamWeight) {
        GradeProjection.calculate(allGradedWork, gradeScale, inferExamWeight)
    }
    fun percentage(points: Double): String = "${projection.percentage(points).displayNumber()}%"
    val coursework = allGradedWork.filterNot { it.type == GradeItemType.EXAM }
    val earned = coursework.filter { it.completed }.sumOf { it.earnedPoints }
    val maximum = coursework.sumOf { it.maxPoints }
    val examOnly = maximum == 0.0 && projection.totalPoints > 0
    val needed = projection.examPointsNeeded[target]
    val threshold = gradeScale.bands.first { it.grade == target }.minimumPercentage
    val pendingOther = coursework.filterNot { it.completed }.sumOf { it.maxPoints }
    val datedAssessments = gradeItems.filter { it.type == GradeItemType.EXAM && it.dueDate != null }
    val today = LocalDate.now()
    val nextAssessment = datedAssessments.filter { it.dueDate?.isBefore(today) == false }.minByOrNull { requireNotNull(it.dueDate) }
        ?: datedAssessments.maxByOrNull { requireNotNull(it.dueDate) }
    val scheduled = examInfo ?: nextAssessment?.let { ExamInfo(courseId, it.id, it.dueDate, null, null, null) }
    val latest = remember(registeredExams, examAttempts) {
        val records = examAttempts + registeredExams.map { UisExamAttempt(it) }
        records.filter { it.term.isExam }.maxByOrNull { it.term.start } ?: records.maxByOrNull { it.term.start }
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (latest != null && onOpenExamTerms != null) {
            val term = latest.term
            val finished = term.hasEnded(uisExamNow())
            val time = term.start.toLocalTime().toString() + (term.end?.let { "–${it.toLocalTime()}" } ?: "–…")
            SubjectExamDateCard(term.start.toLocalDate(),
                t(if (finished) UiKey.TEXT_EXAM else UiKey.UIS_EXAM_REGISTERED_DATE),
                listOfNotNull(time, term.displayRoom).joinToString(" · "), onOpenExamTerms,
                caption = if (term.isExam) t(uiMessage(UiKey.UIS_EXAM_ATTEMPT_NUMBER, examAttempts.attemptNumber(term))) else null,
                result = if (finished && term.isExam) ({ ExamAttemptResult(latest.grade) }) else null)
        } else {
            val time = scheduled?.startTime?.let { start ->
                scheduled.endTime?.let { "$start–$it" } ?: start.toString()
            }
            val summary = listOfNotNull(time, scheduled?.room).joinToString(" · ")
            SubjectExamDateCard(scheduled?.date,
                t(if (scheduled == null && onOpenExamTerms != null) UiKey.UIS_EXAM_TERMS else UiKey.TEXT_EXAM),
                summary.ifBlank { if (onOpenExamTerms == null) t(UiKey.TEXT_ADD_DATE_AND_ROOM) else "" },
                onOpenExamTerms ?: { showEditor = true },
                caption = scheduled?.let { t(uiMessage(UiKey.FORMAT_FINAL_EXAM_ATTEMPT_VALUE_OF_VALUE, it.attemptNumber, it.maxAttempts)) },
                onEdit = if (scheduled != null && onOpenExamTerms != null) ({ showEditor = true }) else null)
        }
        if (!examOnly) {
            ExamMetric(t(UiKey.TEXT_FOR_THE_SEMESTER), earned.displayNumber(), "/ ${maximum.displayNumber()}", Icons.Default.Assignment,
                Modifier.fillMaxWidth().testTag("exam-semester-metric"))
        }
        SubjectPanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t(UiKey.TEXT_TARGET_GRADE), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(t(uiMessage(UiKey.FORMAT_GRADE_THRESHOLD, threshold.displayNumber())),
                    Modifier.testTag("exam-target-threshold"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (examOnly) {
                SmallText(t(uiMessage(UiKey.FORMAT_EXAM_WEIGHT, percentage(projection.totalPoints))))
            }
            if (needed == null && projection.examRemainingPoints > 0) {
                Text(t(uiMessage(UiKey.FORMAT_VALUE_IS_CURRENTLY_UNATTAINABLE, target.name)), Modifier.padding(vertical = 8.dp),
                    fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
                SmallText(t(UiKey.TEXT_EVEN_THE_MAXIMUM_POINTS_ARE_INSUFFICIENT))
            } else if (!examOnly) {
                SmallText(if (needed == null) t(UiKey.TEXT_THERE_IS_NO_PENDING_EXAM)
                    else t(uiMessage(UiKey.FORMAT_OUT_OF_VALUE_EXAM_WEIGHT, percentage(needed), percentage(projection.examRemainingPoints))))
            }
            if (needed != null && !examOnly) GlassSurface(Modifier.fillMaxWidth().testTag("exam-target-formula"),
                shape = RoundedCornerShape(12.dp), tint = MaterialTheme.colorScheme.primaryContainer) {
                val secured = percentage(projection.securedPoints)
                val other = percentage(pendingOther)
                val exam = percentage(needed)
                val total = percentage(projection.securedPoints + pendingOther + needed)
                val formula = if (pendingOther > 0) "$secured + $other + $exam = $total" else "$secured + $exam = $total"
                val explanation = t(uiMessage(UiKey.FORMAT_VALUE_EARNED, secured)) +
                    (if (pendingOther > 0) t(uiMessage(UiKey.FORMAT_UP_TO_VALUE_FROM_OTHER_WORK, other)) else "") +
                    t(uiMessage(UiKey.FORMAT_VALUE_ON_THE_EXAM_VALUE, exam, total))
                Text(formula, Modifier.padding(11.dp).semantics { contentDescription = explanation },
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(GradeLetter.A, GradeLetter.B, GradeLetter.C, GradeLetter.D, GradeLetter.E).forEach { grade ->
                    GlassSurface(modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("exam-target-${grade.name}")
                        .selectable(selected = target == grade, role = Role.RadioButton, onClick = { target = grade }),
                        shape = RoundedCornerShape(11.dp), tint = if (target == grade) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Unspecified) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center) {
                            Text(grade.name, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                color = if (target == grade) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            PotentialSummary(projection, target, threshold)
        }
        CompactAdmission(eligibility, tasks.firstOrNull { it.requiredForExam && !it.meetsAdmissionRequirement }?.title
            ?: gradeItems.firstOrNull { it.requiredForExam && !it.meetsAdmissionRequirement }?.title, onAdmission)
        if (latest == null) examInfo?.notes?.takeIf { it.isNotBlank() }?.let { SmallText(it) }
        Spacer(Modifier.height(12.dp))
    }

    if (showEditor) {
        EditExamInfoSheet(
            courseId = courseId,
            initial = scheduled,
            gradeItems = gradeItems,
            onDismiss = { showEditor = false },
            onSave = {
                onSaveExamInfo(it)
                showEditor = false
            },
        )
    }
}

@Composable
private fun SubjectExamDateCard(
    date: LocalDate?,
    title: String,
    details: String,
    onClick: () -> Unit,
    caption: String? = null,
    onEdit: (() -> Unit)? = null,
    result: (@Composable () -> Unit)? = null,
) {
    GlassSurface(Modifier.fillMaxWidth().testTag("subject-exam-date").clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(22.dp)) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(15.dp), verticalAlignment = Alignment.CenterVertically) {
            if (date != null) {
                Text(date.dayOfMonth.toString(), fontSize = 49.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                date?.let { SmallText(it.format(DateTimeFormatter.ofPattern("MMM yyyy", TaktI18n.locale)).uppercase(TaktI18n.locale)) }
                if (details.isNotBlank()) Text(details, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                caption?.let { SmallText(it) }
                result?.invoke()
            }
            if (onEdit == null) Icon(Icons.Default.CalendarMonth, null, Modifier.size(20.dp))
            else TaktIconButton(Icons.Default.Edit, t(UiKey.TEXT_EDIT_EXAM_DATA), onEdit)
        }
    }
}

@Composable private fun ExamMetric(label: String, value: String, suffix: String, icon: ImageVector, modifier: Modifier) {
    GlassSurface(modifier, shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(value, fontSize = 27.sp, lineHeight = 35.sp, fontWeight = FontWeight.SemiBold)
            SmallText(suffix)
        }
    }
}
