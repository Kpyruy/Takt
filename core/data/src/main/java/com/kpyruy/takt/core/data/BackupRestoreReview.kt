package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.UiKey
import java.util.Collections

fun prepareBackupRestoreReview(localRaw: String, incomingRaw: String): BackupRestoreReview =
    BackupRestoreReview(BackupPayloadCodec.decode(localRaw), BackupPayloadCodec.decode(incomingRaw))

class BackupRestoreReview internal constructor(
    local: BackupPayload,
    incoming: BackupPayload,
) {
    val local: BackupPayload = local.immutableCopy()
    internal val incoming: BackupPayload = incoming.immutableCopy()
    private val courseLinks = BackupCourseLinks(this.local, this.incoming)
    val differing: Set<BackupSection> = Collections.unmodifiableSet(BackupMerger.changedSections(this.local, this.incoming, courseLinks))
    val sourceSummary = BackupReviewSummary(this.incoming)

    fun select(sections: Set<BackupSection>): BackupRestoreSelection {
        val selected = Collections.unmodifiableSet(sections.toSet())
        require(!courseLinks.hasConflictingLegacyId || selected.none {
            it in setOf(BackupSection.SUBJECTS, BackupSection.ICONS, BackupSection.PROGRESS,
                BackupSection.SCHEDULE, BackupSection.MATERIALS, BackupSection.TEACHERS, BackupSection.PREFERENCES)
        }) { UiKey.BACKUP_COURSE_IDENTITY_CONFLICT }
        val merged = BackupMerger.merge(local, incoming, selected, courseLinks)
        if (BackupSection.SUBJECTS in selected) courseLinks.requireSafeMetadataOwners(local, merged.courses)
        val result = merged.validated().immutableCopy()
        val unavailable = BackupMerger.unavailableSections(local, incoming, selected, courseLinks)
        return BackupRestoreSelection(result, selected, Collections.unmodifiableSet(unavailable), this)
    }
}

class BackupRestoreSelection internal constructor(
    val result: BackupPayload,
    val sections: Set<BackupSection>,
    val unavailableCourseLinks: Set<BackupSection>,
    internal val review: BackupRestoreReview,
) {
    val canApply: Boolean get() = sections.isNotEmpty() &&
        (unavailableCourseLinks.isEmpty() || result.copy(version = review.local.version) != review.local)
    val progressChanges = if (BackupSection.PROGRESS in sections) BackupProgressChanges(review.local, result) else null
}

class BackupReviewSummary(payload: BackupPayload) {
    val courses = payload.courses
    val lessons = payload.scheduleRules.size + payload.oneOffEvents.size
    val periods = payload.settings.semesterPeriods.size
    val notes = payload.courseNotes.size
    val materials = payload.examMaterials.size
}

private fun <T> List<T>.immutableCopy(): List<T> = Collections.unmodifiableList(ArrayList(this))

private fun BackupPayload.immutableCopy() = copy(
    courses = courses.immutableCopy(),
    courseIdAliases = courseIdAliases.immutableCopy(),
    courseImportDecisions = courseImportDecisions.immutableCopy(),
    scheduleRules = scheduleRules.immutableCopy(),
    oneOffEvents = oneOffEvents.immutableCopy(),
    lessonAbsences = lessonAbsences.immutableCopy(),
    scheduleExceptions = scheduleExceptions.immutableCopy(),
    gradeItems = gradeItems.immutableCopy(),
    gradeScales = gradeScales.immutableCopy(),
    gradeOverrides = gradeOverrides.immutableCopy(),
    studyTasks = studyTasks.immutableCopy(),
    courseNotes = courseNotes.map { it.copy(attachments = it.attachments.immutableCopy()) }.immutableCopy(),
    examInfo = examInfo.immutableCopy(),
    examMaterials = examMaterials.immutableCopy(),
    courseDocuments = courseDocuments?.map { entry ->
        entry.copy(listing = entry.listing.copy(
            files = entry.listing.files.immutableCopy(),
            roots = entry.listing.roots.immutableCopy(),
        ))
    }?.immutableCopy(),
    studentHub = studentHub?.copy(studies = studentHub.studies.map {
        it.copy(courses = it.courses.immutableCopy(), fees = it.fees.immutableCopy(),
            scholarships = it.scholarships.immutableCopy())
    }.immutableCopy()),
    teaching = teaching?.copy(
        profiles = teaching.profiles.immutableCopy(),
        teams = teaching.teams.map { team ->
            team.copy(teachers = team.teachers.map {
                it.copy(roles = it.roles.immutableCopy(), languages = it.languages.immutableCopy())
            }.immutableCopy())
        }.immutableCopy(),
    ),
    settings = settings.copy(
        semesterPeriods = settings.semesterPeriods.map {
            it.copy(daysOff = it.daysOff.immutableCopy(), timetableDaysOff = it.timetableDaysOff.immutableCopy())
        }.immutableCopy(),
        customThemes = settings.customThemes.immutableCopy(),
        homeWorkFilter = settings.homeWorkFilter.copy(
            types = settings.homeWorkFilter.types.immutableCopy(),
            courseIds = settings.homeWorkFilter.courseIds.immutableCopy(),
        ),
        reminders = settings.reminders.copy(rules = settings.reminders.rules.map {
            it.copy(offsetsMinutes = it.offsetsMinutes.immutableCopy())
        }.immutableCopy()),
    ),
)
