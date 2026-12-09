package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.GradeLetter
import java.time.LocalDateTime
import java.time.ZoneId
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
    val isExam: Boolean get() = kind.substringBefore('(').trim().equals("examination", ignoreCase = true)

    fun hasEnded(now: LocalDateTime): Boolean =
        end?.let { now >= it } ?: now.toLocalDate().isAfter(start.toLocalDate())

    internal fun sameSittingAs(other: UisExamTerm): Boolean =
        id == other.id && sourceCourseId == other.sourceCourseId && periodId == other.periodId &&
            startsAt == other.startsAt && room == other.room && kind == other.kind

    internal fun withCachedDuration(cached: UisExamTerm?): UisExamTerm {
        if (durationMinutes != null || cached?.durationMinutes == null) return this
        return if (sameSittingAs(cached) && form == cached.form) copy(durationMinutes = cached.durationMinutes) else this
    }

    internal fun withAutoOpening(saved: UisExamTerm): UisExamTerm =
        if (opensAt == null) copy(opensAt = saved.opensAt) else this
}

@Serializable
data class UisExamAttempt(val term: UisExamTerm, val grade: GradeLetter? = null)

fun uisExamNow(): LocalDateTime = LocalDateTime.now(ZoneId.of("Europe/Bratislava"))

fun List<UisExamAttempt>.attemptNumber(term: UisExamTerm): Int = 1 + count {
    it.term.periodId == term.periodId && it.term.kind == term.kind && it.term.start < term.start
}

enum class UisExamRegistrationOutcome { CONFIRMED, TERM_CHANGED, ACTION_UNAVAILABLE, NOT_CONFIRMED }
enum class UisExamRefusal { FULL, WINDOW_CLOSED, NOT_ELIGIBLE, REFUSED }

data class UisExamTerms(val terms: List<UisExamTerm>, val requiresSignIn: Boolean)

data class UisExamUpdate(
    val terms: List<UisExamTerm>,
    val outcome: UisExamRegistrationOutcome,
    val requiresSignIn: Boolean = false,
    val refusal: UisExamRefusal? = null,
)

fun Course.supportsUisExams(): Boolean = isCanonicalUisCourseId(id)

/** UIS can use a different syllabus ID for the same course in its exam list and study plan. */
fun UisExamTerm.findCourse(courses: List<Course>): Course? {
    val study = sourceCourseId.substringBeforeLast(':')
    val matches = courses.filter { course ->
        course.supportsUisExams() && course.id.substringBeforeLast(':') == study &&
            course.code.equals(courseCode, ignoreCase = true)
    }
    return matches.firstOrNull { it.id == sourceCourseId } ?: matches.singleOrNull()
}
