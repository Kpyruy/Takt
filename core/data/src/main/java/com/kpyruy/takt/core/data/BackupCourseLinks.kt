package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.UiKey

/** Match only identities that can be carried into the same local subject. */
internal class BackupCourseLinks(local: BackupPayload, incoming: BackupPayload) {
    private val localByCode = local.courses.groupBy { teachingCode(it.code) }
    private val sourceByCode = incoming.courses.groupBy { teachingCode(it.code) }
    private val sourceByExactCode = incoming.courses.groupBy { it.code }
    private val localById = local.courses.associateBy { it.id }
    private val localAliases = local.courseIdAliases.associate { it.oldId to it.courseId }
    private val sourceAliases = incoming.courseIdAliases.groupBy { it.courseId }

    val hasConflictingLegacyId = incoming.courses.any { source ->
        val target = localById[source.id] ?: return@any false
        !isCanonicalUisCourseId(source.id) && teachingCode(target.code) != teachingCode(source.code)
    }

    val matched: Map<String, String> = buildMap {
        val used = mutableSetOf<String>()
        incoming.courses.forEach { source ->
            val candidates = (listOf(source.id) + sourceAliases[source.id].orEmpty().map { it.oldId })
                .mapNotNull { id -> localById[id] ?: localAliases[id]?.let(localById::get) }
                .distinctBy { it.id }
            val target = candidates.singleOrNull()
            require(candidates.size <= 1 && (target == null ||
                (source.sameOrUnknownStudy(target) && used.add(target.id)))) {
                UiKey.BACKUP_COURSE_IDENTITY_CONFLICT
            }
            if (target != null) put(source.id, target.id)
        }

        val codeCandidates = incoming.courses.filterNot { it.id in this }.flatMap { source ->
            val code = teachingCode(source.code)
            localByCode[code].orEmpty().filter { target ->
                target.id !in used && source.canMatchCode(target, code)
            }.map { target -> source.id to target.id }
        }
        val repeatedTargets = codeCandidates.groupingBy { it.second }.eachCount()
        codeCandidates.groupBy { it.first }.forEach { (source, candidates) ->
            val target = candidates.singleOrNull()?.second
            if (target != null && repeatedTargets[target] == 1) put(source, target)
        }
    }

    private fun BackupCourse.canMatchCode(other: BackupCourse, code: String): Boolean {
        val scope = studyScope(id)
        val otherScope = studyScope(other.id)
        if (scope != null && otherScope != null) return scope == otherScope
        if ((scope == null && id.startsWith("uis:")) || (otherScope == null && other.id.startsWith("uis:"))) return false
        return localByCode[code]?.size == 1 && sourceByCode[code]?.size == 1
    }

    private fun BackupCourse.sameOrUnknownStudy(other: BackupCourse): Boolean {
        val scope = studyScope(id)
        val otherScope = studyScope(other.id)
        return scope == null || otherScope == null || scope == otherScope
    }

    private fun studyScope(id: String): String? =
        id.takeIf(::isCanonicalUisCourseId)?.substringBeforeLast(':')

    fun destinationIds(includeSubjects: Boolean): Map<String, String> =
        if (includeSubjects) sourceByCode.values.flatten().associate { it.id to (matched[it.id] ?: it.id) }
        else matched

    fun sourceCourseForTeaching(code: String) = sourceByCode[teachingCode(code)]?.singleOrNull()
    fun sourceCourseForDocuments(code: String) = sourceByExactCode[code]?.singleOrNull()

    fun requireSafeMetadataOwners(local: BackupPayload, resultingCourses: List<BackupCourse>) {
        fun check(codes: List<String>, key: (String) -> String) {
            if (codes.isEmpty()) return
            val before = local.courses.groupBy { key(it.code) }
            val after = resultingCourses.groupBy { key(it.code) }
            val afterById = resultingCourses.associateBy { it.id }
            for (code in codes.map(key).distinct()) {
                val owners = before[code].orEmpty()
                if (after[code].orEmpty().map { it.id }.toSet() == owners.map { it.id }.toSet()) continue
                val owner = owners.singleOrNull()?.let { afterById[it.id] }
                require(owner != null && after[key(owner.code)]?.size == 1) {
                    UiKey.BACKUP_COURSE_IDENTITY_CONFLICT
                }
            }
        }
        check(local.teaching?.teams.orEmpty().map { it.courseCode }, ::teachingCode)
        check(local.courseDocuments.orEmpty().map { it.courseCode }) { it }
    }

    fun scheduleConflict(local: BackupPayload, incoming: BackupPayload, destinations: Map<String, String>): Boolean {
        val incomingLinkedIds = (incoming.scheduleRules.mapNotNull { it.courseId } +
            incoming.oneOffEvents.mapNotNull { it.courseId }).toSet()
        val localLinkedIds = (local.scheduleRules.mapNotNull { it.courseId } +
            local.oneOffEvents.mapNotNull { it.courseId }).toSet()
        val localLinkedCodes = local.courses.filter { it.id in localLinkedIds }.map { teachingCode(it.code) }.toSet()
        return incoming.courses.any { it.id in incomingLinkedIds && it.id !in destinations && teachingCode(it.code) in localLinkedCodes }
    }
}
