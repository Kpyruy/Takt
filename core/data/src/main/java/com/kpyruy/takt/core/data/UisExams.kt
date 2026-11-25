package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.Course
import java.time.LocalDateTime
import kotlinx.serialization.Serializable

private val roomCodeSuffix = Regex("""\s*\([A-Z0-9]+(?:-[A-Z0-9]+){2,}\)$""")

@Serializable
@ConsistentCopyVisibility
data class UisExamTerm internal constructor(
    val id: String,
    val sourceCourseId: String,
    val courseCode: String,
    val periodId: String,
    private val startsAt: String,
    val durationMinutes: Int?,
    val room: String?,
    val kind: String,
    val form: String?,
    val places: String?,
    private val opensAt: String?,
    val registered: Boolean,
    val canRegister: Boolean,
    val canCancel: Boolean,
    val conflictsWithRegistration: Boolean = false,
) {
    val start: LocalDateTime get() = LocalDateTime.parse(startsAt)
    val end: LocalDateTime? get() = durationMinutes?.let { start.plusMinutes(it.toLong()) }
    val registrationOpens: LocalDateTime? get() = opensAt?.let(LocalDateTime::parse)
    val displayRoom: String? get() = room?.trim()?.replace(roomCodeSuffix, "")?.ifBlank { null }

    internal fun withCachedDuration(cached: UisExamTerm?): UisExamTerm {
        if (durationMinutes != null || cached?.durationMinutes == null) return this
        return if (id == cached.id && sourceCourseId == cached.sourceCourseId && periodId == cached.periodId &&
            startsAt == cached.startsAt && room == cached.room && kind == cached.kind && form == cached.form) {
            copy(durationMinutes = cached.durationMinutes)
        } else this
    }
}

data class UisExamUpdate(val terms: List<UisExamTerm>, val confirmed: Boolean)

fun Course.supportsUisExams(): Boolean = isCanonicalUisCourseId(id)

/** AIS can use a different syllabus ID for the same course in its exam list and study plan. */
fun UisExamTerm.findCourse(courses: List<Course>): Course? {
    val study = sourceCourseId.substringBeforeLast(':')
    val matches = courses.filter { course ->
        course.supportsUisExams() && course.id.substringBeforeLast(':') == study &&
            course.code.equals(courseCode, ignoreCase = true)
    }
    return matches.firstOrNull { it.id == sourceCourseId } ?: matches.singleOrNull()
}
