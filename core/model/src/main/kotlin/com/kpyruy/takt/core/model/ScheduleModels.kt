package com.kpyruy.takt.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.WeekFields

enum class LessonType(val label: String, val shortLabel: String) {
    UNSPECIFIED(UiKey.TEXT_UNSPECIFIED, ""),
    LECTURE(UiKey.TEXT_LECTURE, UiKey.TEXT_LECT),
    SEMINAR(UiKey.TEXT_SEMINAR, UiKey.TEXT_SEM),
    PRACTICE(UiKey.TEXT_PRACTICAL, UiKey.TEXT_PRACT),
    LAB(UiKey.TEXT_LAB, UiKey.TEXT_LAB_SHORT),
    EVENT(UiKey.TEXT_EVENT, UiKey.TEXT_EVENT);

    companion object {
        fun fromStorage(value: String): LessonType = entries.firstOrNull { it.name == value } ?: UNSPECIFIED
    }
}

enum class ScheduleRecurrence {
    WEEKLY,
    EVEN_WEEKS,
    ODD_WEEKS,
}

data class ScheduleRule(
    val id: String,
    val courseId: String?,
    val title: String,
    val dayOfWeek: DayOfWeek,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val recurrence: ScheduleRecurrence,
    val room: String? = null,
    val lessonType: LessonType = LessonType.UNSPECIFIED,
) {
    init {
        require(endTime > startTime) { "endTime must be after startTime" }
    }

    fun occursOn(date: LocalDate, parityOverride: WeekParity? = null): Boolean {
        if (date.dayOfWeek != dayOfWeek) return false

        val parity = parityOverride ?: WeekParity.fromIsoWeek(
            date.get(WeekFields.ISO.weekOfWeekBasedYear())
        )

        return when (recurrence) {
            ScheduleRecurrence.WEEKLY -> true
            ScheduleRecurrence.EVEN_WEEKS -> parity == WeekParity.EVEN
            ScheduleRecurrence.ODD_WEEKS -> parity == WeekParity.ODD
        }
    }
}

enum class ScheduleExceptionType {
    CANCELLED,
    MOVED,
}

data class ScheduleException(
    val id: String,
    val ruleId: String,
    val date: LocalDate,
    val type: ScheduleExceptionType,
    val replacementDate: LocalDate? = null,
    val replacementStartTime: LocalTime? = null,
    val replacementEndTime: LocalTime? = null,
    val replacementRoom: String? = null,
)

enum class OneOffScheduleEventType {
    BLOCK_ACTION,
    EXTRA,
    REMINDER,
}

data class OneOffScheduleEvent(
    val id: String,
    val courseId: String?,
    val title: String,
    val date: LocalDate,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val room: String? = null,
    val type: OneOffScheduleEventType,
    val lessonType: LessonType = LessonType.UNSPECIFIED,
) {
    init {
        require(endTime > startTime) { "endTime must be after startTime" }
    }
}

enum class ScheduleEventStatus {
    NORMAL,
    CANCELLED,
    MOVED,
    ONE_OFF,
}

/** Original occurrence date keeps attendance stable when a recurring lesson is moved. */
data class LessonAbsence(val eventId: String, val date: LocalDate, val isOneOff: Boolean)

fun ResolvedScheduleEvent.absenceKey() = LessonAbsence(id, sourceDate ?: date, status == ScheduleEventStatus.ONE_OFF)

data class ResolvedScheduleEvent(
    val id: String,
    val courseId: String?,
    val title: String,
    val date: LocalDate,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val room: String?,
    val status: ScheduleEventStatus,
    val isAbsent: Boolean = false,
    val exceptionId: String? = null,
    val sourceDate: LocalDate? = null,
    val lessonType: LessonType = LessonType.UNSPECIFIED,
)

fun ResolvedScheduleEvent.isVisuallyMuted(at: LocalDateTime): Boolean =
    isAbsent || status == ScheduleEventStatus.CANCELLED ||
        date.isBefore(at.toLocalDate()) ||
        (date == at.toLocalDate() && !endTime.isAfter(at.toLocalTime()))

/** The reference day selects the academic semester for every date queried. */
class Timetable(
    private val settings: AppSettings,
    private val courses: List<Course>,
    referenceDate: LocalDate,
    private val rules: List<ScheduleRule>,
    private val exceptions: List<ScheduleException>,
    private val oneOffEvents: List<OneOffScheduleEvent>,
    private val absences: List<LessonAbsence>,
) {
    private val courseSemesters = settings.effectiveCurrentSemester(courses, referenceDate).let { semester ->
        courses.associate { it.id to settings.academicSemester(it, semester) }
    }
    // Match the resolver's first exception if legacy data contains duplicate entries.
    private val exceptionsByOccurrence = exceptions.asReversed().associateBy { it.ruleId to it.date }
    private val academicDaysOff = settings.semesterPeriods.values.flatMap { it.daysOff }
        .distinct().sortedBy { it.kind }
    private val timetableDaysOff = settings.semesterPeriods.values.flatMap { it.timetableDaysOff }.toSet()

    fun dayOffOn(date: LocalDate): AcademicDayOffKind? =
        academicDaysOff.firstOrNull { date >= it.start && date <= it.end }?.kind
            ?: AcademicDayOffKind.TEACHING_FREE.takeIf { date in timetableDaysOff }

    fun eventsOn(date: LocalDate): List<ResolvedScheduleEvent> {
        val events = resolveEvents(date)
        val scheduled = if (dayOffOn(date) == null) events
            else events.filterNot { it.status == ScheduleEventStatus.NORMAL }
        return settings.filterScheduleEvents(scheduled)
    }

    fun cancelledLessonsOnDayOff(date: LocalDate): List<ResolvedScheduleEvent> {
        if (dayOffOn(date) == null) return emptyList()
        return resolveEvents(date).mapNotNull { event ->
            when (event.status) {
                ScheduleEventStatus.NORMAL -> event.copy(status = ScheduleEventStatus.CANCELLED)
                ScheduleEventStatus.CANCELLED -> event
                ScheduleEventStatus.MOVED, ScheduleEventStatus.ONE_OFF -> null
            }
        }
    }

    private fun resolveEvents(date: LocalDate): List<ResolvedScheduleEvent> =
        ScheduleResolver.eventsForDate(
            rules = rules,
            exceptions = exceptions,
            oneOffEvents = oneOffEvents,
            date = date,
            parityOverride = settings.effectiveParity(date),
            absences = absences,
            ruleAllowed = { rule, occurrenceDate ->
                settings.allowsRecurringLesson(rule, courseSemesters, occurrenceDate)
            },
        )

    /** A saved link can name the original occurrence date or the day it was moved to. */
    fun lessonForTest(
        item: GradeItem,
        eventsForDate: (LocalDate) -> List<ResolvedScheduleEvent> = ::eventsOn,
        includeAbsent: Boolean = true,
    ): ResolvedScheduleEvent? {
        if (!item.isLessonTest()) return null
        val date = item.dueDate ?: return null
        val lessonId = item.lessonId
        if (lessonId == null) {
            return eventsForDate(date).asSequence()
                .filter { it.courseId == item.courseId && it.status != ScheduleEventStatus.CANCELLED }
                .filter { includeAbsent || !it.isAbsent }
                .minWithOrNull(compareBy<ResolvedScheduleEvent> { it.startTime }.thenBy { it.id })
        }

        val exception = exceptionsByOccurrence[lessonId to date]
        if (exception?.type == ScheduleExceptionType.CANCELLED) return null
        val target = exception?.replacementDate ?: date
        return eventsForDate(target).firstOrNull {
            it.id == lessonId && it.courseId == item.courseId &&
                (exception == null || (it.sourceDate ?: it.date) == date)
        }?.takeUnless { it.status == ScheduleEventStatus.CANCELLED || (!includeAbsent && it.isAbsent) }
    }

    fun assessmentsByDate(items: List<GradeItem>): Map<LocalDate, List<GradeItem>> {
        val eventsByDate = mutableMapOf<LocalDate, List<ResolvedScheduleEvent>>()
        fun events(date: LocalDate) = eventsByDate.getOrPut(date) { eventsOn(date) }
        val grouped = mutableMapOf<LocalDate, MutableList<GradeItem>>()
        for (item in items) {
            val saved = item.dueDate ?: continue
            val replacement = item.lessonId?.let { exceptionsByOccurrence[it to saved]?.replacementDate }
            val date = if (item.isLessonTest() && replacement != null && replacement != saved) {
                lessonForTest(item, ::events)?.date ?: saved
            } else saved
            grouped.getOrPut(date) { mutableListOf() }.add(item)
        }
        return grouped
    }

    fun lessonsWithTests(
        date: LocalDate,
        dayEvents: List<ResolvedScheduleEvent>,
        items: List<GradeItem>,
    ): Set<ResolvedScheduleEvent> = items.mapNotNullTo(mutableSetOf()) { item ->
        lessonForTest(item, { requested -> if (requested == date) dayEvents else eventsOn(requested) })
            ?.takeIf { it.date == date }
    }

    fun nextLessonFor(courseId: String, now: LocalDateTime): ResolvedScheduleEvent? {
        val today = now.toLocalDate()
        // Older UIS imports can retain the original lesson title without a course link.
        val matchingTitles = courses.firstOrNull {
            it.id == courseId && it.id.startsWith("uis:") && it.status == CourseStatus.ENROLLED
        }?.let { course ->
            val otherTitles = courses.asSequence().filter { it.id != courseId }
                .flatMap { it.timetableTitles().asSequence() }.toSet()
            course.timetableTitles().toSet() - otherTitles
        }.orEmpty()
        val period = courseSemesters[courseId]?.let(settings.semesterPeriods::get)
        return (0L..28L).firstNotNullOfOrNull { offset ->
            eventsOn(today.plusDays(offset)).asSequence()
                .filter { !it.isVisuallyMuted(now) }
                .filter { event ->
                    event.courseId == courseId ||
                        (event.courseId == null && event.id.startsWith("uis:") &&
                            event.title.trim().lowercase() in matchingTitles &&
                            (event.status == ScheduleEventStatus.ONE_OFF ||
                                period?.allowsRecurringLesson(event.sourceDate ?: event.date) != false))
                }
                .minWithOrNull(compareBy<ResolvedScheduleEvent> { it.startTime }.thenBy { it.id })
        }
    }

    private fun Course.timetableTitles(): List<String> =
        listOfNotNull(title, titleEn, titleSk).map { it.trim().lowercase() }

    private fun GradeItem.isLessonTest() = type == GradeItemType.TEST || type == GradeItemType.MIDTERM
}

object ScheduleResolver {
    fun eventsForDate(
        rules: List<ScheduleRule>,
        exceptions: List<ScheduleException>,
        oneOffEvents: List<OneOffScheduleEvent>,
        date: LocalDate,
        parityOverride: WeekParity? = null,
        absences: List<LessonAbsence> = emptyList(),
        ruleAllowed: (ScheduleRule, LocalDate) -> Boolean = { _, _ -> true },
    ): List<ResolvedScheduleEvent> {
        val recurring = rules
            .filter { it.occursOn(date, parityOverride) && ruleAllowed(it, date) }
            .mapNotNull { rule ->
                val exception = exceptions.firstOrNull {
                    it.ruleId == rule.id && it.date == date
                }

                when (exception?.type) {
                    ScheduleExceptionType.CANCELLED -> rule.toResolved(
                        date = date,
                        status = ScheduleEventStatus.CANCELLED,
                        exceptionId = exception.id,
                        sourceDate = exception.date,
                    )

                    ScheduleExceptionType.MOVED -> {
                        val targetDate = exception.replacementDate ?: date
                        if (targetDate != date) {
                            null
                        } else {
                            ResolvedScheduleEvent(
                                id = rule.id,
                                courseId = rule.courseId,
                                title = rule.title,
                                lessonType = rule.lessonType,
                                date = date,
                                startTime = exception.replacementStartTime ?: rule.startTime,
                                endTime = exception.replacementEndTime ?: rule.endTime,
                                room = exception.replacementRoom ?: rule.room,
                                status = ScheduleEventStatus.MOVED,
                                exceptionId = exception.id,
                                sourceDate = exception.date,
                            )
                        }
                    }

                    null -> rule.toResolved(
                        date = date,
                        status = ScheduleEventStatus.NORMAL,
                    )
                }
            }

        val movedIntoDate = exceptions
            .filter {
                it.type == ScheduleExceptionType.MOVED &&
                    it.replacementDate == date &&
                    it.date != date
            }
            .mapNotNull { exception ->
                val rule = rules.firstOrNull { it.id == exception.ruleId } ?: return@mapNotNull null
                if (!ruleAllowed(rule, exception.date)) return@mapNotNull null
                ResolvedScheduleEvent(
                    id = rule.id,
                    courseId = rule.courseId,
                    title = rule.title,
                    lessonType = rule.lessonType,
                    date = date,
                    startTime = exception.replacementStartTime ?: rule.startTime,
                    endTime = exception.replacementEndTime ?: rule.endTime,
                    room = exception.replacementRoom ?: rule.room,
                    status = ScheduleEventStatus.MOVED,
                    exceptionId = exception.id,
                    sourceDate = exception.date,
                )
            }

        val oneOff = oneOffEvents
            .filter { it.date == date }
            .map {
                ResolvedScheduleEvent(
                    id = it.id,
                    courseId = it.courseId,
                    title = it.title,
                    lessonType = it.lessonType,
                    date = it.date,
                    startTime = it.startTime,
                    endTime = it.endTime,
                    room = it.room,
                    status = ScheduleEventStatus.ONE_OFF,
                )
            }

        val missed = absences.toHashSet()
        return (recurring + movedIntoDate + oneOff).map { it.copy(isAbsent = it.absenceKey() in missed) }.sortedWith(
            compareBy<ResolvedScheduleEvent> { it.startTime }.thenBy { it.title }
        )
    }
}

private fun ScheduleRule.toResolved(
    date: LocalDate,
    status: ScheduleEventStatus,
    exceptionId: String? = null,
    sourceDate: LocalDate? = null,
) = ResolvedScheduleEvent(
    id = id,
    courseId = courseId,
    title = title,
    date = date,
    startTime = startTime,
    endTime = endTime,
    room = room,
    status = status,
    exceptionId = exceptionId,
    sourceDate = sourceDate,
    lessonType = lessonType,
)
