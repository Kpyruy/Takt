package com.kpyruy.takt.feature.home

import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.*
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UisExamAttempt
import com.kpyruy.takt.core.data.findCourse
import com.kpyruy.takt.core.ui.components.TaktDatePickerField
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.components.TaktFullSheet
import com.kpyruy.takt.core.ui.components.CourseIcons
import com.kpyruy.takt.core.ui.components.WorkActionsMenu
import java.time.LocalDate
import java.time.LocalDateTime

private val homeWorkFilterSaver = Saver<HomeWorkFilter, List<String>>(
    save = { filter -> listOf(
        filter.period.name,
        filter.courseId.orEmpty(),
        filter.types.joinToString(",") { it?.name ?: "TASK" },
        filter.includeCompleted.toString(),
        filter.includeUndated.toString(),
        filter.fromDate?.toString().orEmpty(),
        filter.toDate?.toString().orEmpty(),
        filter.courseIds.joinToString(","),
    ) },
    restore = { values -> HomeWorkFilter(
        period = runCatching { HomeWorkPeriod.valueOf(values[0]) }
            .getOrDefault(HomeWorkPeriod.FOURTEEN_DAYS),
        courseId = values[1].ifEmpty { null },
        types = values[2].split(',').filter { it.isNotEmpty() }
            .mapTo(mutableSetOf()) { if (it == "TASK") null else GradeItemType.valueOf(it) },
        includeCompleted = values[3].toBoolean(),
        includeUndated = values[4].toBoolean(),
        fromDate = values[5].ifEmpty { null }?.let(LocalDate::parse),
        toDate = values[6].ifEmpty { null }?.let(LocalDate::parse),
        courseIds = values.getOrNull(7).orEmpty().split(",").filter(String::isNotBlank).toSet(),
    ) },
)

@Composable
internal fun HomeTasksSection(
    tasks: List<StudyTask>,
    assessments: List<GradeItem>,
    courses: List<Course>,
    today: LocalDate,
    savedFilter: HomeWorkFilter,
    onFilterChange: (HomeWorkFilter) -> Unit,
    onTaskCompleted: (StudyTask, Boolean) -> Unit,
    onOpenAssessment: (GradeItem) -> Unit,
    onEditTask: (StudyTask) -> Unit,
    onDeleteWork: (HomeWorkEntry) -> Unit,
    registeredExams: List<UisExamTerm>,
    examAttempts: List<UisExamAttempt>,
    examClock: LocalDateTime,
    onOpenExamTerms: (Course) -> Unit,
    onCancelExam: (UisExamTerm) -> Unit,
) {
    var filter by rememberSaveable(stateSaver = homeWorkFilterSaver) {
        mutableStateOf(savedFilter)
    }
    LaunchedEffect(savedFilter) {
        if (filter != savedFilter) filter = savedFilter
    }
    var showFilters by remember { mutableStateOf(false) }
    val entries = remember(tasks, assessments, today, filter) {
        HomeWorkPlanner.visible(tasks, assessments, today, filter)
    }
    val overdue = remember(tasks, assessments, today, filter) {
        HomeWorkPlanner.overdue(tasks, assessments, today, filter)
    }
    val upcoming = remember(entries, overdue) { entries.filterNot { it in overdue } }
    val awaiting = remember(assessments, filter) { HomeWorkPlanner.awaitingResults(assessments, filter) }
    val examCourses = remember(registeredExams, examAttempts, courses) {
        (examAttempts + registeredExams.filter { it.registered }.map { UisExamAttempt(it) })
            .distinctBy { it.term.id }.mapNotNull { attempt ->
            attempt.term.findCourse(courses)?.let { attempt to it }
        }
    }
    val filteredExams = remember(examCourses, filter) {
        examCourses.filter { (_, course) ->
            (filter.selectedCourseIds.isEmpty() || course.id in filter.selectedCourseIds) &&
                (filter.types.isEmpty() || GradeItemType.EXAM in filter.types)
        }.sortedBy { it.first.term.start }
    }
    val exams = remember(filteredExams, examClock, filter, today) {
        filteredExams.filter { (attempt, _) ->
            !attempt.term.hasEnded(examClock) && attempt.term.start.toLocalDate() >= today &&
                filter.includesDate(attempt.term.start.toLocalDate(), today)
        }
    }
    val awaitingExams = remember(filteredExams, examClock) {
        filteredExams.filter { (attempt, _) ->
            attempt.grade == null && attempt.term.isExam && attempt.term.hasEnded(examClock)
        }
    }
    val hasAwaiting = awaiting.isNotEmpty() || awaitingExams.isNotEmpty()
    val hasDatedSection = overdue.isNotEmpty() || upcoming.isNotEmpty() || exams.isNotEmpty()
    val courseCodes = remember(courses) { courses.associate { it.id to it.code.ifBlank { it.id } } }
    val filterCourses = remember(courses, tasks, assessments, examCourses) {
        val ids = tasks.mapTo(mutableSetOf()) { it.courseId }
        CourseWork.actionable(assessments).forEach { ids.add(it.courseId) }
        examCourses.forEach { (_, course) -> ids.add(course.id) }
        courses.filter { it.id in ids }
    }

    Column(Modifier.fillMaxWidth().testTag("home-tasks-section")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(t(UiKey.TEXT_UPCOMING_WORK), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Text((overdue.size + upcoming.size + awaiting.size + exams.size + awaitingExams.size).toString(), Modifier.testTag("home-tasks-count"),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = { showFilters = true }, modifier = Modifier.testTag("home-tasks-filter")) {
                Icon(Icons.Outlined.Tune, t(UiKey.TEXT_TASK_FILTERS))
            }
        }
        if ((hasDatedSection || !hasAwaiting) &&
            (filter.period != HomeWorkPeriod.FOURTEEN_DAYS || filter.selectedCourseIds.isNotEmpty())) Text(periodSummary(filter), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("home-work-period"),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        if (!hasDatedSection && !hasAwaiting) {
            Text(t(UiKey.TEXT_THERE_ARE_NO_TASKS_FOR_THIS_FILTER), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val renderEntry: @Composable (HomeWorkEntry) -> Unit = { entry ->
            val id = when (entry) {
                is HomeWorkEntry.Task -> "task-${entry.value.id}"
                is HomeWorkEntry.Graded -> "grade-${entry.value.id}"
            }
            key(id) {
                HomeWorkRow(entry, courseCodes[entry.courseId] ?: entry.courseId,
                    onTaskCompleted, onEditTask, onOpenAssessment, onDeleteWork)
                Spacer(Modifier.height(8.dp))
            }
        }
        upcoming.forEach { renderEntry(it) }
        exams.forEach { (attempt, course) ->
            val term = attempt.term
            key("exam-${term.id}") {
                HomeExamRow(term, course, { onOpenExamTerms(course) },
                    if (term.canCancel) ({ onCancelExam(term) }) else null)
                Spacer(Modifier.height(8.dp))
            }
        }
        if (overdue.isNotEmpty()) {
            Text(t(uiMessage(UiKey.FORMAT_OVERDUE_VALUE, overdue.size)), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("home-overdue-heading").padding(vertical = 6.dp))
            overdue.forEach { renderEntry(it) }
        }
        if (hasAwaiting) {
            if (hasDatedSection) HorizontalDivider(Modifier.testTag("home-awaiting-divider"))
            Text(t(UiKey.TEXT_AWAITING_GRADE), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("home-awaiting-heading").padding(vertical = 8.dp))
            awaiting.forEach { renderEntry(it) }
            awaitingExams.forEach { (attempt, course) ->
                val term = attempt.term
                key("exam-${term.id}") {
                    HomeExamRow(term, course, { onOpenExamTerms(course) }, onCancel = null, awaitingResult = true)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    if (showFilters) {
        HomeTaskFilterSheet(filter, filterCourses, onChange = { next ->
            filter = next
            onFilterChange(next)
        }, onDismiss = { showFilters = false })
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomeWorkRow(
    entry: HomeWorkEntry,
    courseCode: String,
    onTaskCompleted: (StudyTask, Boolean) -> Unit,
    onEditTask: (StudyTask) -> Unit,
    onEditAssessment: (GradeItem) -> Unit,
    onDelete: (HomeWorkEntry) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val edit = {
        when (entry) {
            is HomeWorkEntry.Task -> onEditTask(entry.value)
            is HomeWorkEntry.Graded -> onEditAssessment(entry.value)
        }
    }
    val interaction = Modifier.combinedClickable(
        onClickLabel = t(UiKey.TEXT_EDIT),
        onLongClickLabel = t(if (entry is HomeWorkEntry.Task) UiKey.TEXT_TASK_ACTIONS else UiKey.TEXT_ASSESSMENT_ACTIONS),
        onClick = edit,
        onLongClick = { menuOpen = true },
    )
    Box {
        when (entry) {
            is HomeWorkEntry.Task -> HomeTaskRow(entry.value, courseCode, interaction) { onTaskCompleted(entry.value, it) }
            is HomeWorkEntry.Graded -> HomeAssessmentRow(entry.value, courseCode, interaction)
        }
        WorkActionsMenu(menuOpen, { menuOpen = false }, edit, { onDelete(entry) })
    }
}

private fun periodSummary(filter: HomeWorkFilter): String = when (filter.period) {
    HomeWorkPeriod.SEVEN_DAYS -> t(UiKey.TEXT_THE_NEXT_7_DAYS)
    HomeWorkPeriod.FOURTEEN_DAYS -> t(UiKey.TEXT_THE_NEXT_14_DAYS)
    HomeWorkPeriod.ALL -> t(UiKey.TEXT_ALL_DATES)
    HomeWorkPeriod.CUSTOM -> t(UiKey.TEXT_SELECTED_PERIOD)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HomeTaskFilterSheet(
    filter: HomeWorkFilter,
    courses: List<Course>,
    onChange: (HomeWorkFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    TaktFullSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(t(UiKey.TEXT_TASK_FILTERS), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, t(UiKey.TEXT_CLOSE_FILTERS)) }
            }
            HomeFilterChoices(filter, courses, onChange)
            SectionCard {
                Text(t(UiKey.TEXT_SHOW), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().clickable { onChange(filter.copy(includeUndated = !filter.includeUndated)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Event, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text(t(UiKey.TEXT_SHOW_TASKS_WITHOUT_A_DATE), Modifier.weight(1f).padding(start = 12.dp))
                    Checkbox(filter.includeUndated, onCheckedChange = null)
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().clickable { onChange(filter.copy(includeCompleted = !filter.includeCompleted)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text(t(UiKey.TEXT_SHOW_COMPLETED), Modifier.weight(1f).padding(start = 12.dp))
                    Checkbox(filter.includeCompleted, onCheckedChange = null)
                }
            }
            Button(onClick = onDismiss, Modifier.fillMaxWidth().testTag("home-filter-done")) { Text(t(UiKey.TEXT_DONE)) }
        }
    }
}

/** Match the work itself; only legacy MIDTERM intentionally shares the test symbol. */
internal fun homeFilterTaskIcon(type: GradeItemType?): ImageVector = when (type) {
    null -> Icons.Outlined.TaskAlt
    GradeItemType.TEST, GradeItemType.MIDTERM -> Icons.Outlined.Quiz
    GradeItemType.LAB -> Icons.Outlined.Science
    GradeItemType.SEMINAR -> Icons.Outlined.RecordVoiceOver
    GradeItemType.HOMEWORK -> Icons.Outlined.HomeWork
    GradeItemType.PROJECT -> Icons.Outlined.AccountTree
    GradeItemType.ORAL -> Icons.Outlined.Mic
    GradeItemType.EXAM -> Icons.Outlined.School
    GradeItemType.OTHER -> Icons.Outlined.MoreHoriz
}
