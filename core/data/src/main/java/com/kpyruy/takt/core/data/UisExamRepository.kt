package com.kpyruy.takt.core.data

import android.content.SharedPreferences
import com.kpyruy.takt.core.data.uis.UisSession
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
    private val generation = MutableStateFlow(0L)
    val accountGeneration = generation.asStateFlow()
    @Volatile private var termsCache: List<UisExamTerm>? = null

    suspend fun cachedExamTerms(course: Course, courses: List<Course>): List<UisExamTerm> =
        readTermsCache().forCourse(course, courses).ifEmpty { registrations.value.forCourse(course, courses) }

    suspend fun loadExamTerms(
        course: Course? = null,
        courses: List<Course> = emptyList(),
        refreshDurations: Boolean = false,
    ): List<UisExamTerm> = reconcile(session.readExamTerms(), course, courses, refreshDurations)

    suspend fun setExamRegistration(
        course: Course,
        courses: List<Course>,
        term: UisExamTerm,
        register: Boolean,
    ): UisExamUpdate {
        val update = session.setExamRegistration(term, register)
        return update.copy(terms = reconcile(update.terms, course, courses))
    }

    fun clearFrom(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor.remove(TERMS).remove(REGISTRATIONS)

    fun clearMemory() {
        termsCache = emptyList()
        registrations.value = emptyList()
        generation.value++
    }

    private suspend fun reconcile(
        terms: List<UisExamTerm>,
        course: Course?,
        courses: List<Course>,
        refreshDurations: Boolean = false,
    ): List<UisExamTerm> {
        val previous = readTermsCache()
        val cachedTerms = previous.associateBy { it.id }
        val cachedRegistrations = registrations.value.associateBy { it.id }
        val confirmed = terms.map { it.withCachedDuration(cachedTerms[it.id]).withCachedDuration(cachedRegistrations[it.id]) }
        persist(previous, confirmed)

        val complete = confirmed.map { term ->
            val requested = course != null && term.findCourse(courses)?.id == course.id
            val needsDuration = (term.registered || requested) && term.durationMinutes == null
            if (!needsDuration && !(requested && refreshDurations)) return@map term
            val duration = try {
                session.readExamDuration(term)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (duration == null) term else term.copy(durationMinutes = duration)
        }
        if (complete != confirmed) persist(confirmed, complete)
        return if (course == null) complete else complete.forCourse(course, courses)
    }

    private fun List<UisExamTerm>.forCourse(course: Course, courses: List<Course>): List<UisExamTerm> =
        filter { it.findCourse(courses)?.id == course.id }

    private suspend fun readTermsCache(): List<UisExamTerm> =
        termsCache ?: withContext(Dispatchers.IO) { termsCache ?: readCache(TERMS) }

    private fun readCache(key: String): List<UisExamTerm> = if (isAccountActive()) runCatching {
        Json.decodeFromString<List<UisExamTerm>>(preferences.getString(key, null) ?: "[]")
    }.getOrDefault(emptyList()) else emptyList()

    private suspend fun persist(previous: List<UisExamTerm>, terms: List<UisExamTerm>) {
        val registered = terms.filter { it.registered }
        if (terms == previous && registered == registrations.value) {
            termsCache = terms
            return
        }
        withContext(Dispatchers.IO) {
            check(preferences.edit().putString(TERMS, Json.encodeToString(terms))
                .putString(REGISTRATIONS, Json.encodeToString(registered)).commit())
            termsCache = terms
            registrations.value = registered
        }
    }

    private companion object {
        const val TERMS = "exam_terms"
        const val REGISTRATIONS = "exam_registrations"
    }
}
