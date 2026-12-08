package com.kpyruy.takt.feature.calendar

import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.SizeTransform
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import com.kpyruy.takt.core.ui.components.tourTarget
import com.kpyruy.takt.core.ui.components.withLocalizedUisLessonTitles
import com.kpyruy.takt.core.ui.components.BindTaktTourAction
import com.kpyruy.takt.core.ui.components.LocalTaktTourActions
import androidx.compose.ui.semantics.semantics
import com.kpyruy.takt.core.ui.components.TaktTourSemantics
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.background
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.AppSettingsRepository
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.GradeRepository
import com.kpyruy.takt.core.data.ScheduleRepository
import com.kpyruy.takt.core.data.StudyContentRepository
import com.kpyruy.takt.core.data.StudyPlanRepository
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.AcademicDayOffKind
import com.kpyruy.takt.core.model.GradeItem
import com.kpyruy.takt.core.model.CalendarMonthGrid
import com.kpyruy.takt.core.model.CalendarDayMarkers
import com.kpyruy.takt.core.model.OneOffScheduleEvent
import com.kpyruy.takt.core.model.ParityOverride
import com.kpyruy.takt.core.model.ResolvedScheduleEvent
import com.kpyruy.takt.core.model.isVisuallyMuted
import com.kpyruy.takt.core.model.ScheduleException
import com.kpyruy.takt.core.model.ScheduleExceptionType
import com.kpyruy.takt.core.model.ScheduleRule
import com.kpyruy.takt.core.model.Timetable
import com.kpyruy.takt.core.model.WeekLayout
import com.kpyruy.takt.core.model.WeekParity
import com.kpyruy.takt.core.ui.components.ScreenHeader
import com.kpyruy.takt.core.ui.components.AcademicDayOffCard
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.components.StatusPill
import com.kpyruy.takt.core.ui.motion.TaktMotion
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import com.kpyruy.takt.core.ui.components.TaktIconButton
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private enum class CalendarViewMode {
    DAY,
    WEEK,
    MONTH,
}

@Composable
fun CalendarScreen(
    planningSnapshot: kotlinx.coroutines.flow.StateFlow<com.kpyruy.takt.core.data.PlanningSnapshot?>,
    studyContentRepository: StudyContentRepository,
    settingsRepository: AppSettingsRepository,
    onOpenCourse: (String) -> Unit,
    onOpenAssessment: (GradeItem) -> Unit,
    onEventLongClick: (ResolvedScheduleEvent) -> Unit,
    guidedViewMode: Int? = null,
    guidedWeekLayout: WeekLayout? = null,
    registeredExams: List<UisExamTerm> = emptyList(),
    onOpenExam: (String) -> Unit = onOpenCourse,
) {
    val current by planningSnapshot.collectAsStateWithLifecycle()
    val planning = current ?: return
    val absences = planning.absences
    val rules = planning.rules
    val oneOffEvents = planning.oneOffEvents
    val exceptions = planning.exceptions
    val tasks = planning.tasks
    val assessments = planning.assessments
    val courses = planning.courses
    val settings = planning.settings
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val clock by produceState(LocalDateTime.now(), lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { value = LocalDateTime.now(); delay(30_000L) }
        }
    }
    val today = clock.toLocalDate()

    var selectedDate by rememberSaveable(stateSaver = Saver<LocalDate, Long>({ it.toEpochDay() }, { LocalDate.ofEpochDay(it) })) { mutableStateOf(today) }
    var weekStart by rememberSaveable(stateSaver = Saver<LocalDate, Long>({ it.toEpochDay() }, { LocalDate.ofEpochDay(it) })) {
        mutableStateOf(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
    }
    var visibleMonth by rememberSaveable(stateSaver = Saver<YearMonth, String>({ it.toString() }, { YearMonth.parse(it) })) { mutableStateOf(YearMonth.from(today)) }
    var viewMode by rememberSaveable { mutableStateOf(CalendarViewMode.DAY) }

    if (guidedViewMode != null) androidx.compose.runtime.LaunchedEffect(guidedViewMode) {
        viewMode = CalendarViewMode.entries[guidedViewMode.coerceIn(0, 2)]
    }

    val demonstration = LocalTaktTourActions.current != null
    var demonstrationWeekLayout by remember { mutableStateOf(WeekLayout.TIMETABLE) }
    val weekLayout = guidedWeekLayout ?: if (demonstration) demonstrationWeekLayout else settings.weekLayout
    val dates = remember(weekStart) { (0L..6L).map(weekStart::plusDays) }
    val week = selectedDate.get(WeekFields.ISO.weekOfWeekBasedYear())
    val parity = settings.effectiveParity(selectedDate)
    val courseTitles = remember(courses) { courses.associate { it.id to it.title } }
    val examsByDate = remember(planning.examInfos, registeredExams, courses) {
        calendarExams(planning.examInfos, registeredExams, courses).groupBy { it.date }
    }
    val (timedExams, examsWithoutRange) = remember(examsByDate, courseTitles) {
        val timed = mutableMapOf<LocalDate, List<ResolvedScheduleEvent>>()
        val withoutRange = mutableMapOf<LocalDate, List<CalendarExam>>()
        examsByDate.forEach { (date, exams) ->
            val blocks = mutableListOf<ResolvedScheduleEvent>()
            val other = mutableListOf<CalendarExam>()
            exams.forEach { exam ->
                val block = exam.timetableBlock(courseTitles.getValue(exam.courseId))
                if (block == null) other += exam else blocks += block
            }
            if (blocks.isNotEmpty()) timed[date] = blocks
            if (other.isNotEmpty()) withoutRange[date] = other
        }
        timed to withoutRange
    }
    val datedExamLinks = remember(examsByDate) {
        examsByDate.values.flatten().mapNotNull { exam -> exam.gradeItemId?.let { it to exam.date } }.toSet()
    }
    val timetable = remember(settings, courses, today, rules, exceptions, oneOffEvents, absences) {
        Timetable(settings, courses, today, rules, exceptions, oneOffEvents, absences)
    }

    val shortDateFormatter = remember(TaktI18n.language) { DateTimeFormatter.ofPattern("d MMM", TaktI18n.locale) }
    val monthTitleFormatter = remember(TaktI18n.language) { DateTimeFormatter.ofPattern("LLLL yyyy", TaktI18n.locale) }
    val selectedDateFormatter = remember(TaktI18n.language) { DateTimeFormatter.ofPattern("EEEE, d MMMM", TaktI18n.locale) }

    val visibleDates = if (viewMode == CalendarViewMode.WEEK) dates else listOf(selectedDate)
    val resolveEvents = remember(timetable, courseTitles) {
        { date: LocalDate ->
            timetable.eventsOn(date).withLocalizedUisLessonTitles(courseTitles)
        }
    }
    val eventsByDate = remember(visibleDates, resolveEvents) {
        visibleDates.associateWith(resolveEvents)
    }
    val pendingTasksByDate = remember(tasks) {
        tasks.filter { !it.completed || (it.requiredForExam && !it.meetsAdmissionRequirement) }
            .filter { it.dueDate != null }.groupBy { it.dueDate }
    }
    val allTasksByDate = remember(tasks) { tasks.filter { it.dueDate != null }.groupBy { it.dueDate } }
    val assessmentsByDate = remember(timetable, assessments, datedExamLinks) {
        timetable.assessmentsByDate(assessments.filterNot { (it.id to it.dueDate) in datedExamLinks })
    }
    val lessonsWithTests = remember(timetable, eventsByDate, assessmentsByDate) {
        eventsByDate.mapValues { (date, events) ->
            timetable.lessonsWithTests(date, events, assessmentsByDate[date].orEmpty())
        }
    }
    fun eventsForDate(date: LocalDate): List<ResolvedScheduleEvent> = eventsByDate[date] ?: resolveEvents(date)
    val scheduledEventsByDate = remember(eventsByDate, timedExams) {
        eventsByDate.mapValues { (date, lessons) ->
            val exams = timedExams[date].orEmpty()
            if (exams.isEmpty()) lessons
            else (lessons + exams).sortedBy { it.startTime }
        }
    }
    fun hasTest(event: ResolvedScheduleEvent): Boolean = !event.isTimetableExam() &&
        event in (lessonsWithTests[event.date]
            ?: timetable.lessonsWithTests(event.date, eventsForDate(event.date), assessmentsByDate[event.date].orEmpty()))
    fun openEvent(event: ResolvedScheduleEvent) {
        if (event.isTimetableExam()) event.courseId?.let(onOpenExam)
        else event.courseId?.let(onOpenCourse) ?: onEventLongClick(event)
    }

    fun selectDate(date: LocalDate) {
        selectedDate = date
        weekStart = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        visibleMonth = YearMonth.from(date)
    }

    BindTaktTourAction("calendar-select-date") { selectDate(LocalDate.ofEpochDay(it)) }

    fun defaultDateIn(month: YearMonth) = if (month == YearMonth.from(today)) today else month.atDay(1)

    fun changeMonth(offset: Long) = selectDate(defaultDateIn(visibleMonth.plusMonths(offset)))

    fun navigatePrevious() {
        when (viewMode) {
            CalendarViewMode.DAY -> selectDate(selectedDate.minusDays(1))
            CalendarViewMode.WEEK -> {
                val newStart = weekStart.minusWeeks(1)
                weekStart = newStart
                selectedDate = newStart
                visibleMonth = YearMonth.from(newStart)
            }
            CalendarViewMode.MONTH -> changeMonth(-1)
        }
    }

    fun navigateNext() {
        when (viewMode) {
            CalendarViewMode.DAY -> selectDate(selectedDate.plusDays(1))
            CalendarViewMode.WEEK -> {
                val newStart = weekStart.plusWeeks(1)
                weekStart = newStart
                selectedDate = newStart
                visibleMonth = YearMonth.from(newStart)
            }
            CalendarViewMode.MONTH -> changeMonth(1)
        }
    }

    val headerSubtitle = when (viewMode) {
        CalendarViewMode.DAY -> selectedDate.format(DateTimeFormatter.ofPattern("d MMMM yyyy", TaktI18n.locale))
        CalendarViewMode.WEEK -> "${weekStart.format(shortDateFormatter)} – ${weekStart.plusDays(6).format(shortDateFormatter)}"
        CalendarViewMode.MONTH -> visibleMonth.atDay(1).format(monthTitleFormatter).replaceFirstChar { it.uppercase() }
    }
    Column(
        modifier = Modifier
            .fillMaxSize().testTag("calendar-screen")
            .then(if (demonstration) Modifier.semantics { this[TaktTourSemantics.CalendarState] = "${viewMode.name}:${selectedDate}:${weekLayout.name}" } else Modifier)
            .padding(horizontal = 20.dp).padding(top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ScreenHeader(
            title = t(UiKey.TEXT_CALENDAR),
            subtitle = headerSubtitle,
            action = { CalendarPeriodArrows(::navigatePrevious, ::navigateNext) },
        )

        CalendarViewTabs(
            selectedIndex = viewMode.ordinal,
            weekLayout = weekLayout,
            onSelected = { viewMode = CalendarViewMode.entries[it] },
            onDoubleTap = {
                viewMode = CalendarViewMode.entries[it]
                selectDate(today)
            },
            onWeekLayoutSelected = { layout ->
                if (demonstration) demonstrationWeekLayout = layout
                else scope.launch { settingsRepository.setWeekLayout(layout) }
            },
            modifier = Modifier.fillMaxWidth().tourTarget("calendar-modes"),
        )

        AnimatedContent(
            targetState = viewMode,
            modifier = Modifier.weight(1f).clipToBounds(),
            transitionSpec = {
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(TaktMotion.menu()) { it * direction } togetherWith
                    slideOutHorizontally(TaktMotion.menu()) { -it * direction })
                    .using(SizeTransform(clip = true))
            },
            label = "calendar-view",
        ) { mode ->
            when (mode) {
                CalendarViewMode.DAY -> {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeekDaySelector(dates = dates, selectedDate = selectedDate,
                        onWeekChange = ::selectDate, onSelect = ::selectDate)
                    SelectedDayAgenda(
                        date = selectedDate,
                        events = scheduledEventsByDate[selectedDate].orEmpty(),
                        dayOff = timetable.dayOffOn(selectedDate),
                        deadlines = pendingTasksByDate[selectedDate].orEmpty(),
                        assessments = assessmentsByDate[selectedDate].orEmpty(),
                        examsWithoutRange = examsWithoutRange[selectedDate].orEmpty(),
                        onOpenExam = onOpenExam,
                        courseTitles = courseTitles,
                        today = today,
                        settings = settings,
                        onEventClick = ::openEvent,
                        onEventLongClick = onEventLongClick,
                        onOpenAssessment = onOpenAssessment,
                        hasTest = ::hasTest,
                        onDeadlineCompleted = { task, completed ->
                            scope.launch {
                                studyContentRepository.setTaskCompleted(task.id, completed)
                            }
                        },
                    )
                    }
                }

                CalendarViewMode.WEEK -> {
                    when (weekLayout) {
                        WeekLayout.TIMETABLE -> WeekTimetable(
                        initiallyVisibleDate = selectedDate,
                            dates = dates,
                            clock = clock,
                            eventsForDate = { scheduledEventsByDate[it].orEmpty() },
                            assessmentCountForDate = { date -> pendingTasksByDate[date].orEmpty().size +
                                assessmentsByDate[date].orEmpty().size + examsWithoutRange[date].orEmpty().size },
                            hasTest = ::hasTest,
                            onEventClick = ::openEvent,
                            onEventLongClick = onEventLongClick,
                            dayOffForDate = timetable::dayOffOn,
                            onSelectDate = {
                                selectDate(it)
                                viewMode = CalendarViewMode.DAY
                            },
                        )
                        WeekLayout.COMPACT_LIST -> WeekCompactList(
                            dates = dates,
                            clock = clock,
                            eventsForDate = { scheduledEventsByDate[it].orEmpty() },
                            workCountForDate = { date -> pendingTasksByDate[date].orEmpty().size +
                                assessmentsByDate[date].orEmpty().size },
                            hasTest = ::hasTest,
                            dayOffForDate = timetable::dayOffOn,
                            examCountWithoutRange = { examsWithoutRange[it].orEmpty().size },
                            examContent = { date ->
                                examsWithoutRange[date].orEmpty().forEach { exam ->
                                    CalendarExamStrip(exam, courseTitles.getValue(exam.courseId)) { onOpenExam(exam.courseId) }
                                }
                            },
                            onSelectDate = {
                                selectDate(it)
                                viewMode = CalendarViewMode.DAY
                            },
                            onEventClick = ::openEvent,
                            onEventLongClick = onEventLongClick,
                        )
                    }
                }

                CalendarViewMode.MONTH -> {
                    val monthEvents by key(resolveEvents) {
                        produceState(emptyMap<LocalDate, List<ResolvedScheduleEvent>>(), visibleMonth) {
                            val cached = value
                            value = withContext(Dispatchers.Default) {
                                (-1L..1L).flatMap { CalendarMonthGrid.days(visibleMonth.plusMonths(it)) }
                                    .distinct().associateWith { date ->
                                        ensureActive()
                                        cached[date] ?: resolveEvents(date)
                                    }
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MonthPager(visibleMonth, onMonthSelected = { selectDate(defaultDateIn(it)) }) { month ->
                            MonthCalendar(
                                month = month,
                                selectedDate = if (month == visibleMonth) selectedDate else defaultDateIn(month),
                                today = today,
                                markersForDate = { date ->
                                    val markers = CalendarDayMarkers.from(
                                        monthEvents[date].orEmpty(), allTasksByDate[date].orEmpty(), assessmentsByDate[date].orEmpty(),
                                    )
                                    markers.copy(exams = markers.exams || date in examsByDate)
                                },
                                lessonsAreMuted = { date -> monthEvents[date].orEmpty().let { events ->
                                    events.isNotEmpty() && events.all { it.isVisuallyMuted(clock) }
                                } },
                                onSelect = ::selectDate,
                                dayOffForDate = timetable::dayOffOn,
                            )
                        }

                        Text(
                            selectedDate.format(selectedDateFormatter).replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        timetable.dayOffOn(selectedDate)?.let { AcademicDayOffCard(it) }

                        examsWithoutRange[selectedDate].orEmpty().forEach { exam ->
                            CalendarExamStrip(exam, courseTitles.getValue(exam.courseId)) { onOpenExam(exam.courseId) }
                        }

                        val deadlines = pendingTasksByDate[selectedDate].orEmpty()
                        val datedAssessments = assessmentsByDate[selectedDate].orEmpty()
                        if (deadlines.isNotEmpty() || datedAssessments.isNotEmpty()) {
                            SectionCard {
                                Text(t(UiKey.TEXT_DEADLINES), style = MaterialTheme.typography.titleMedium)
                                deadlines.forEachIndexed { index, task ->
                                    if (index > 0) HorizontalDivider()
                                    CalendarDeadlineRow(
                                        task = task,
                                        courseTitle = courseTitles[task.courseId] ?: task.courseId,
                                        onCompletedChange = { completed ->
                                            scope.launch {
                                                studyContentRepository.setTaskCompleted(task.id, completed)
                                            }
                                        },
                                    )
                                }
                                datedAssessments.forEach { item ->
                                    HorizontalDivider()
                                    CalendarAssessmentStrip(
                                        item = item,
                                        courseTitle = courseTitles[item.courseId] ?: item.courseId,
                                        onClick = { onOpenAssessment(item) },
                                    )
                                }
                            }
                        }

                        DayTimelineView(
                            events = scheduledEventsByDate[selectedDate].orEmpty(),
                            selectedDate = selectedDate,
                            today = today,
                            cancellationStyle = settings.cancellationStyle,
                            hasTest = ::hasTest,
                            onEventClick = ::openEvent,
                            onEventLongClick = onEventLongClick,
                        )
                        Spacer(Modifier.height(80.dp))
                    }
                }
            }
        }
    }

}

@Composable
private fun SelectedDayAgenda(
    date: LocalDate,
    events: List<ResolvedScheduleEvent>,
    dayOff: AcademicDayOffKind?,
    deadlines: List<com.kpyruy.takt.core.model.StudyTask>,
    assessments: List<GradeItem>,
    examsWithoutRange: List<CalendarExam>,
    onOpenExam: (String) -> Unit,
    courseTitles: Map<String, String>,
    today: LocalDate,
    settings: AppSettings,
    onEventClick: (ResolvedScheduleEvent) -> Unit,
    onEventLongClick: (ResolvedScheduleEvent) -> Unit,
    onOpenAssessment: (GradeItem) -> Unit,
    hasTest: (ResolvedScheduleEvent) -> Boolean,
    onDeadlineCompleted: (com.kpyruy.takt.core.model.StudyTask, Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        dayOff?.let { AcademicDayOffCard(it) }
        if (deadlines.isNotEmpty()) {
            deadlines.forEach { task ->
                CalendarDeadlineStrip(task = task, onCompletedChange = { onDeadlineCompleted(task, it) })
            }
        }
        examsWithoutRange.forEach { exam ->
            CalendarExamStrip(exam, courseTitles.getValue(exam.courseId)) { onOpenExam(exam.courseId) }
        }
        assessments.forEach { item ->
            CalendarAssessmentStrip(
                item = item,
                courseTitle = courseTitles[item.courseId] ?: item.courseId,
                onClick = { onOpenAssessment(item) },
            )
        }

        if (events.isEmpty()) {
            if (dayOff == null && examsWithoutRange.isEmpty()) CalendarEmptyDay(date)
        } else {
            DayTimelineView(
                events = events,
                selectedDate = date,
                today = today,
                cancellationStyle = settings.cancellationStyle,
                hasTest = hasTest,
                onEventClick = onEventClick,
                onEventLongClick = onEventLongClick,
            )
        }
        Spacer(Modifier.height(80.dp))
    }
}
