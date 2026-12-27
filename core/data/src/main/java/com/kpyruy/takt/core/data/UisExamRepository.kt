package com.kpyruy.takt.core.data

import android.content.SharedPreferences
import com.kpyruy.takt.core.data.uis.UisSession
import com.kpyruy.takt.core.data.uis.UisReportedGrade
import com.kpyruy.takt.core.model.Course
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Exam operations are serialized by the account session and drained before its cache is cleared. */
internal class UisExamRepository(
    private val preferences: SharedPreferences,
    private val session: UisSession,
    private val isAccountActive: () -> Boolean,
) {
    private val registrations = MutableStateFlow(readCache(REGISTRATIONS))
    val examRegistrations = registrations.asStateFlow()
    private val attempts = MutableStateFlow(emptyList<UisExamAttempt>())
    val examAttempts = attempts.asStateFlow()
    private var historyLoaded = false
    private val generation = MutableStateFlow(0L)
    val accountGeneration = generation.asStateFlow()
    private val termsCache = MutableStateFlow<List<UisExamTerm>?>(null)
    val examTerms = termsCache.asStateFlow()

    suspend fun cachedExamTerms(course: Course, courses: List<Course>): List<UisExamTerm> =
        readTermsCache().forCourse(course, courses).ifEmpty { registrations.value.forCourse(course, courses) }

    suspend fun loadExamTerms(
        course: Course? = null,
        courses: List<Course> = emptyList(),
        refreshDurations: Boolean = false,
    ): UisExamTerms = reconcile(session.readExamTerms(), course, courses, refreshDurations)

    suspend fun refreshRegistrations(): List<UisExamTerm> {
        val previous = readTermsCache()
        val current = withKnownDurations(session.readExamTerms(), previous)
        persist(previous, current)
        return current
    }

    suspend fun submitAutoRegistration(term: UisExamTerm, beforeWrite: () -> Unit): UisExamUpdate {
        val update = session.setExamRegistration(term, register = true, beforeWrite = beforeWrite)
        val previous = readTermsCache()
        persist(previous, withKnownDurations(update.terms, previous))
        return update
    }

    suspend fun recordGrades(studyId: String, periodId: String, grades: Map<String, List<UisReportedGrade>>): Boolean {
        loadHistory()
        val previous = attempts.value
        val updated = previous.withReportedGrades(studyId, periodId, grades)
        if (updated == previous) return false
        saveAttempts(updated)
        return true
    }

    suspend fun setExamRegistration(
        course: Course,
        courses: List<Course>,
        term: UisExamTerm,
        register: Boolean,
    ): UisExamUpdate {
        val update = session.setExamRegistration(term, register)
        val cancelledId = term.id.takeIf { !register && update.outcome == UisExamRegistrationOutcome.CONFIRMED }
        val result = reconcile(update.terms, course, courses, cancelledId = cancelledId)
        return update.copy(terms = result.terms, requiresSignIn = result.requiresSignIn)
    }

    fun clearFrom(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor.remove(TERMS).remove(REGISTRATIONS).remove(ATTEMPTS)

    fun clearMemory() {
        termsCache.value = emptyList()
        registrations.value = emptyList()
        attempts.value = emptyList()
        historyLoaded = true
        generation.value++
    }

    private suspend fun reconcile(
        terms: List<UisExamTerm>,
        course: Course?,
        courses: List<Course>,
        refreshDurations: Boolean = false,
        cancelledId: String? = null,
    ): UisExamTerms {
        val previous = readTermsCache()
        val confirmed = withKnownDurations(terms, previous)
        persist(previous, confirmed, cancelledId)

        val complete = confirmed.toMutableList()
        var requiresSignIn = false
        for ((index, term) in confirmed.withIndex()) {
            val requested = course != null && term.findCourse(courses)?.id == course.id
            val needsDuration = (term.registered || requested) && term.durationMinutes == null
            if (!needsDuration && !(requested && refreshDurations)) continue
            val duration = try {
                session.readExamDuration(term)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (error is TeachingAuthenticationRequired || error is TeachingSessionUnavailable) {
                    requiresSignIn = true
                    break
                }
                null
            }
            if (duration != null) complete[index] = term.copy(durationMinutes = duration)
        }
        if (complete != confirmed) persist(confirmed, complete)
        return UisExamTerms(if (course == null) complete else complete.forCourse(course, courses), requiresSignIn)
    }

    private fun List<UisExamTerm>.forCourse(course: Course, courses: List<Course>): List<UisExamTerm> =
        filter { it.findCourse(courses)?.id == course.id }

    private suspend fun readTermsCache(): List<UisExamTerm> =
        termsCache.value ?: withContext(Dispatchers.IO) {
            termsCache.value ?: readCache(TERMS).ifEmpty { registrations.value }.also { termsCache.value = it }
        }

    private fun withKnownDurations(terms: List<UisExamTerm>, previous: List<UisExamTerm>): List<UisExamTerm> {
        val cachedTerms = previous.associateBy { it.id }
        val cachedRegistrations = registrations.value.associateBy { it.id }
        return terms.map { it.withCachedDuration(cachedTerms[it.id]).withCachedDuration(cachedRegistrations[it.id]) }
    }

    private fun readCache(key: String): List<UisExamTerm> = if (isAccountActive()) runCatching {
        Json.decodeFromString<List<UisExamTerm>>(preferences.getString(key, null) ?: "[]")
    }.getOrDefault(emptyList()) else emptyList()

    private fun readAttempts(): List<UisExamAttempt> = if (isAccountActive()) runCatching {
        Json.decodeFromString<List<UisExamAttempt>>(preferences.getString(ATTEMPTS, null) ?: "[]")
    }.getOrDefault(emptyList()) else emptyList()

    suspend fun loadHistory() {
        if (historyLoaded) return
        attempts.value = withContext(Dispatchers.IO) { readAttempts() }
        historyLoaded = true
    }

    private suspend fun saveAttempts(history: List<UisExamAttempt>) = withContext(Dispatchers.IO) {
        check(preferences.edit().putString(ATTEMPTS, Json.encodeToString(history)).commit())
        attempts.value = history
    }

    private suspend fun persist(previous: List<UisExamTerm>, terms: List<UisExamTerm>, cancelledId: String? = null) {
        loadHistory()
        val registered = terms.filter { it.registered }
        val history = archiveExamAttempts(attempts.value, registrations.value, terms, uisExamNow(), cancelledId)
        if (terms == previous && registered == registrations.value && history == attempts.value) {
            termsCache.value = terms
            return
        }
        withContext(Dispatchers.IO) {
            check(preferences.edit().putString(TERMS, Json.encodeToString(terms))
                .putString(REGISTRATIONS, Json.encodeToString(registered))
                .apply { if (history != attempts.value) putString(ATTEMPTS, Json.encodeToString(history)) }
                .commit())
            termsCache.value = terms
            attempts.value = history
            registrations.value = registered
        }
    }

    private companion object {
        const val TERMS = "exam_terms"
        const val REGISTRATIONS = "exam_registrations"
        const val ATTEMPTS = "exam_attempts"
    }
}
