package com.kpyruy.takt.core.data.uis

import android.os.Build
import android.os.Trace
import com.kpyruy.takt.core.data.UniversityCredentials
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.TeachingAuthenticationRequired
import com.kpyruy.takt.core.data.TeachingSessionUnavailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import com.kpyruy.takt.core.model.SemesterPeriod

/** Memory-only: neither UIS cookies nor pending two-factor credentials enter backups. */
class UisSession {
    @Volatile private var client: UisClient? = null
    private val operations = Mutex()
    private val traceIds = AtomicInteger()
    private val mutableState = MutableStateFlow(UisResult.DISCONNECTED)
    val state = mutableState.asStateFlow()
    private val mutableFailure = MutableStateFlow<UisFailure?>(null)
    val failure = mutableFailure.asStateFlow()

    suspend fun login(credentials: UniversityCredentials) = withOperation("login") {
        disconnect()
        val current = UisClient()
        client = current
        execute(current) { current.login(credentials.login, credentials.password) }
    }

    suspend fun submitCode(code: String) = withOperation("submitCode") {
        val current = client ?: return@withOperation
        if (mutableState.value != UisResult.SECOND_FACTOR) return@withOperation
        execute(current) { current.submitCode(code) }
    }

    suspend fun check() = withOperation("check") {
        val current = client ?: return@withOperation
        if (mutableState.value != UisResult.CONNECTED) return@withOperation
        execute(current) { current.checkSession() }
    }

    internal suspend fun readExamTerms() = examOperation("readExamTerms") { readExamTerms() }

    internal suspend fun setExamRegistration(term: UisExamTerm, register: Boolean) =
        examOperation("setExamRegistration") { setExamRegistration(term, register) }

    private suspend fun <T> examOperation(name: String, action: UisClient.() -> T): T = withOperation(name) {
        val current = client?.takeIf { mutableState.value == UisResult.CONNECTED } ?: throw TeachingSessionUnavailable()
        try {
            request(current) { current.action() }
        } catch (expired: TeachingAuthenticationRequired) {
            if (client === current) disconnect()
            throw expired
        }
    }

    internal suspend fun readStudentHubOverview(): com.kpyruy.takt.core.model.StudentHubSnapshot = withOperation("readStudentHubOverview") {
        val current=client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        try { request(current) { current.readStudentHubOverview() } }
        catch (expired: com.kpyruy.takt.core.data.TeachingAuthenticationRequired) { if (client === current) disconnect(); throw expired }
    }
    internal suspend fun readStudentStudy(study: com.kpyruy.takt.core.model.StudentStudy): com.kpyruy.takt.core.model.StudentStudy = withOperation("readStudentStudy") {
        val current=client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        try { request(current) { current.readStudentStudy(study) } }
        catch (expired: com.kpyruy.takt.core.data.TeachingAuthenticationRequired) { if (client === current) disconnect(); throw expired }
    }

    internal suspend fun readStudyPlan(): UisStudyPlan = withOperation("readStudyPlan") {
        val current = client ?: error("UIS session is not connected")
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) { current.readStudyPlan() }
    }

    internal suspend fun readStudyResults(studyId: String, periodId: String): Map<String, UisStudyResult> = withOperation("readStudyResults") {
        val current = client ?: error("UIS session is not connected")
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) { current.readStudyResults(studyId, periodId) }
    }

    internal suspend fun readCourseLessons(code: String): List<UisTimetableItem> = withOperation("readCourseLessons") {
        val current = client ?: error("UIS session is not connected")
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) { current.readCourseLessons(code) }
    }

    internal suspend fun readCourseTeachers(course: com.kpyruy.takt.core.model.Course, refresh: Boolean): List<com.kpyruy.takt.core.model.CourseTeacher> = withOperation("readCourseTeachers") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation try { request(current) { current.readCourseTeachers(
            course.syllabusUrl?.let(UisTeachingLinks::subjectId) ?: course.id.substringAfterLast(':'),
            course.code,
            course.id.takeIf { it.matches(Regex("uis:[1-9][0-9]*:[1-9][0-9]*")) }?.split(':')?.get(1),
            refresh) } }
        catch (expired: com.kpyruy.takt.core.data.TeachingAuthenticationRequired) { if (client === current) disconnect(); throw expired }
    }
    internal suspend fun readCourseDocuments(code: String, activeCodes: Set<String>, refresh: Boolean,
        knownFolders: List<com.kpyruy.takt.core.model.CourseDocumentFolder> = emptyList()): com.kpyruy.takt.core.model.CourseDocumentListing = withOperation("readCourseDocuments") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation try { request(current) { current.readCourseDocuments(code, activeCodes, refresh, knownFolders) } }
        catch (expired: com.kpyruy.takt.core.data.TeachingAuthenticationRequired) { if (client === current) disconnect(); throw expired }
    }
    internal suspend fun readCourseDocumentDetails(document: com.kpyruy.takt.core.model.CourseDocumentFile): com.kpyruy.takt.core.model.CourseDocumentFile = withOperation("readCourseDocumentDetails") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        try { request(current) { current.readCourseDocumentDetails(document) } }
        catch (expired: com.kpyruy.takt.core.data.TeachingAuthenticationRequired) { if (client === current) disconnect(); throw expired }
    }

    internal suspend fun downloadCourseDocument(document: com.kpyruy.takt.core.model.CourseDocumentFile, output: java.io.OutputStream): com.kpyruy.takt.core.model.DownloadedCourseDocument = withOperation("downloadCourseDocument") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        try { request(current) { current.downloadCourseDocument(document, output) } }
        catch (expired: com.kpyruy.takt.core.data.TeachingAuthenticationRequired) { if (client === current) disconnect(); throw expired }
    }

    internal suspend fun readTeacherProfile(personId: String, language: com.kpyruy.takt.core.model.AppLanguage): com.kpyruy.takt.core.model.TeacherProfile = withOperation("readTeacherProfile") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation try { request(current) { current.readTeacherProfile(personId, language) } }
        catch (expired: com.kpyruy.takt.core.data.TeachingAuthenticationRequired) { if (client === current) disconnect(); throw expired }
    }
    internal suspend fun readTeacherPhoto(personId: String): ByteArray? = withOperation("readTeacherPhoto") {
        val current = client ?: return@withOperation null
        if (mutableState.value != UisResult.CONNECTED) return@withOperation null
        return@withOperation request(current) { current.readTeacherPhoto(personId) }
    }

    internal suspend fun readStudyContext(studyId: String, periodId: String): Pair<SemesterPeriod, List<com.kpyruy.takt.core.data.uis.UisTimetableItem>> = withOperation("readStudyContext") {
        val current = client ?: error("UIS session is not connected")
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) {
            val links = current.readStudyLinks(studyId, periodId)
            current.readAcademicCalendar(requireNotNull(links.calendar) { "UIS academic calendar link missing" }) to
                current.readTimetable(requireNotNull(links.timetable) { "UIS personal timetable link missing" })
        }
    }

    internal suspend fun readSelectedContext(
        studyId: String,
        periodId: String,
        calendar: Boolean,
        timetable: Boolean,
    ): Pair<SemesterPeriod?, List<UisTimetableItem>?> = withOperation("readSelectedContext") {
        if (!calendar && !timetable) return@withOperation null to null
        val current = client ?: error("UIS session is not connected")
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) {
            val links = current.readStudyLinks(studyId, periodId)
            (if (calendar) current.readAcademicCalendar(
                requireNotNull(links.calendar) { "UIS academic calendar link missing" }) else null) to
                (if (timetable) current.readTimetable(
                    requireNotNull(links.timetable) { "UIS personal timetable link missing" }) else null)
        }
    }

    fun disconnect() {
        client?.close()
        client = null
        mutableFailure.value = null
        mutableState.value = UisResult.DISCONNECTED
    }

    private suspend inline fun <T> withOperation(name: String, action: () -> T): T {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !Trace.isEnabled()) {
            return operations.withLock(action = action)
        }
        val id = traceIds.incrementAndGet()
        val waiting = "Takt.UIS.queue.$name"
        val running = "Takt.UIS.work.$name"
        Trace.beginAsyncSection(waiting, id)
        try {
            operations.lock()
        } finally {
            Trace.endAsyncSection(waiting, id)
        }
        Trace.beginAsyncSection(running, id)
        try {
            return action()
        } finally {
            Trace.endAsyncSection(running, id)
            operations.unlock()
        }
    }

    private suspend fun <T> request(current: UisClient, action: () -> T): T = supervisorScope {
        val cancellation = AtomicBoolean(false)
        val worker = async(Dispatchers.IO) { current.withCancellation(cancellation, action) }
        try {
            worker.await()
        } catch (cancelled: CancellationException) {
            // The token also rejects a redirect/follow-up racing with socket cancellation.
            cancellation.set(true)
            current.cancelActiveRequest()
            // The session lock must outlive cookie parsing and writes to download output.
            withContext(NonCancellable) { worker.join() }
            throw cancelled
        }
    }

    private suspend fun execute(current: UisClient, action: () -> UisResult) {
        mutableFailure.value = null
        mutableState.value = UisResult.CONNECTING
        try {
            val result = request(current) { action() }
            if (client === current) {
                mutableFailure.value = current.failure
                mutableState.value = result
                if (result !in listOf(UisResult.CONNECTED, UisResult.SECOND_FACTOR)) {
                    current.close()
                    client = null
                }
            }
        } catch (cancelled: CancellationException) {
            if (client === current) disconnect()
            throw cancelled
        }
    }
}
