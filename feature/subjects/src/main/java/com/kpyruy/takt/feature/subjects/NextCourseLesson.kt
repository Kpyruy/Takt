package com.kpyruy.takt.feature.subjects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kpyruy.takt.core.data.PlanningSnapshot
import com.kpyruy.takt.core.data.ScheduleRepository
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.ResolvedScheduleEvent
import com.kpyruy.takt.core.model.Timetable
import java.time.LocalDateTime

/** Uses the same parity, period, exception and visibility rules as the calendar. */
@Composable
internal fun rememberNextCourseLesson(
    repository: ScheduleRepository,
    settings: AppSettings,
    courses: List<Course>,
    courseId: String,
    now: LocalDateTime,
    planning: PlanningSnapshot?,
): ResolvedScheduleEvent? {
    val rules = planning?.rules ?: remember(repository) { repository.observeRules() }
        .collectAsStateWithLifecycle(initialValue = emptyList()).value
    val exceptions = planning?.exceptions ?: remember(repository) { repository.observeExceptions() }
        .collectAsStateWithLifecycle(initialValue = emptyList()).value
    val oneOffEvents = planning?.oneOffEvents ?: remember(repository) { repository.observeOneOffEvents() }
        .collectAsStateWithLifecycle(initialValue = emptyList()).value
    val absences = planning?.absences ?: remember(repository) { repository.observeAbsences() }
        .collectAsStateWithLifecycle(initialValue = emptyList()).value
    val today = now.toLocalDate()
    val timetable = remember(settings, courses, today, rules, exceptions, oneOffEvents, absences) {
        Timetable(settings, courses, today, rules, exceptions, oneOffEvents, absences)
    }
    return remember(timetable, courseId, now) {
        timetable.nextLessonFor(courseId, now)
    }
}
