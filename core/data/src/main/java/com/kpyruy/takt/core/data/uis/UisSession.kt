package com.kpyruy.takt.core.data.uis

import android.os.Build
import android.os.Trace
import com.kpyruy.takt.core.data.UniversityCredentials
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UisExamUpdate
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

class UisSession internal constructor(private val background: UisBackgroundSession?) {
    constructor() : this(null)

    private val newClient: () -> UisClient = { UisClient() }
    @Volatile private var client: UisClient? = null
    private val operations = Mutex()
    private val traceIds = AtomicInteger()
    private val mutableState = MutableStateFlow(UisResult.DISCONNECTED)
    val state = mutableState.asStateFlow()
    private val mutableFailure = MutableStateFlow<UisFailure?>(null)
    val failure = mutableFailure.asStateFlow()

    suspend fun login(credentials: UniversityCredentials) = withOperation("login") {
        invalidate()
        val current = newClient()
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

    internal suspend fun enableBackground() = withOperation("enableBackground") {
        val current = checkNotNull(client)
        check(mutableState.value == UisResult.CONNECTED)
        withContext(Dispatchers.IO) {
            val saved = checkNotNull(current.sessionCookie())
            checkNotNull(background).save(saved, enable = true)
            if (client !== current) background.disable()
        }
    }

    internal suspend fun resumeBackground() = withOperation("resumeBackground") {
        val store = background ?: return@withOperation
        if (client != null || store.state.value != UisBackgroundState.ACTIVE) return@withOperation
        val current = newClient()
        client = current
        execute(current) {
            val saved = store.read() ?: return@execute UisResult.EXPIRED
            current.resumeSession(saved)
        }
    }

    internal suspend fun readExamTerms() = examOperation("readExamTerms") { readExamTerms() }

    internal suspend fun readExamDuration(term: UisExamTerm) = examOperation("readExamDuration") { readExamDuration(term) }

    internal suspend fun setExamRegistration(term: UisExamTerm, register: Boolean, beforeWrite: () -> Unit = {}): UisExamUpdate =
        examOperation("setExamRegistration") { setExamRegistration(term, register, beforeWrite) }

    private suspend fun <T> examOperation(name: String, action: UisClient.() -> T): T = withOperation(name) {
        val current = client?.takeIf { mutableState.value == UisResult.CONNECTED } ?: throw TeachingSessionUnavailable()
        request(current) { current.action() }
    }

    internal suspend fun readStudentHubOverview(): com.kpyruy.takt.core.model.StudentHubSnapshot = withOperation("readStudentHubOverview") {
        val current=client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        request(current) { current.readStudentHubOverview() }
    }
    internal suspend fun readStudentStudy(study: com.kpyruy.takt.core.model.StudentStudy): com.kpyruy.takt.core.model.StudentStudy = withOperation("readStudentStudy") {
        val current=client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        request(current) { current.readStudentStudy(study) }
    }

    internal suspend fun readStudyPlan(includeSlovakNames: Boolean = true): UisStudyPlan = withOperation("readStudyPlan") {
        val current = client ?: error("UIS session is not connected")
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) { current.readStudyPlan(includeSlovakNames) }
    }

    internal suspend fun readStudyResults(studyId: String, periodId: String): UisStudyResults = withOperation("readStudyResults") {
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
        return@withOperation request(current) { current.readCourseTeachers(
            course.syllabusUrl?.let(UisTeachingLinks::subjectId) ?: course.id.substringAfterLast(':'),
            course.code,
            course.id.takeIf { it.matches(Regex("uis:[1-9][0-9]*:[1-9][0-9]*")) }?.split(':')?.get(1),
            refresh) }
    }
    internal suspend fun readCourseDocuments(code: String, activeCodes: Set<String>, refresh: Boolean,
        knownFolders: List<com.kpyruy.takt.core.model.CourseDocumentFolder> = emptyList()): com.kpyruy.takt.core.model.CourseDocumentListing = withOperation("readCourseDocuments") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) { current.readCourseDocuments(code, activeCodes, refresh, knownFolders) }
    }
    internal suspend fun readCourseDocumentDetails(document: com.kpyruy.takt.core.model.CourseDocumentFile): com.kpyruy.takt.core.model.CourseDocumentFile = withOperation("readCourseDocumentDetails") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        request(current) { current.readCourseDocumentDetails(document) }
    }

    internal suspend fun downloadCourseDocument(document: com.kpyruy.takt.core.model.CourseDocumentFile, output: java.io.OutputStream): com.kpyruy.takt.core.model.DownloadedCourseDocument = withOperation("downloadCourseDocument") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        request(current) { current.downloadCourseDocument(document, output) }
    }

    internal suspend fun readTeacherProfile(personId: String, language: com.kpyruy.takt.core.model.AppLanguage): com.kpyruy.takt.core.model.TeacherProfile = withOperation("readTeacherProfile") {
        val current = client ?: throw com.kpyruy.takt.core.data.TeachingSessionUnavailable()
        check(mutableState.value == UisResult.CONNECTED)
        return@withOperation request(current) { current.readTeacherProfile(personId, language) }
    }
    internal suspend fun readTeacherPhoto(personId: String): ByteArray? = withOperation("readTeacherPhoto") {
        val current = client ?: return@withOperation null
        if (mutableState.value != UisResult.CONNECTED) return@withOperation null
        return@withOperation request(current) { current.readTeacherPhoto(personId) }
    }

    internal suspend fun readSelectedContext(
        studyId: String,
        periodId: String,
        calendar: Boolean,
        timetable: Boolean,
    ): Pair<SemesterPeriod?, UisPersonalTimetable?> = withOperation("readSelectedContext") {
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
        background?.disable()
        dropClient()
    }

    fun endInteractiveSession() {
        if (background?.state?.value != UisBackgroundState.ACTIVE) dropClient()
    }

    internal fun invalidate() {
        background?.expire()
        dropClient()
    }

    private fun dropClient() {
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
        val worker = async(Dispatchers.IO) {
            val result = current.withCancellation(cancellation, action)
            if (background != null && background.state.value != UisBackgroundState.OFF &&
                client === current && (result == UisResult.CONNECTED || mutableState.value == UisResult.CONNECTED)) {
                try {
                    current.sessionCookie()?.let { background.save(it) } ?: background.expire()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A storage failure must not turn a confirmed UIS response into a failed request.
                    background.expire()
                }
            }
            result
        }
        try {
            worker.await()
        } catch (expired: TeachingAuthenticationRequired) {
            if (client === current) invalidate()
            throw expired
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
                if (result == UisResult.EXPIRED) background?.expire()
                mutableState.value = result
                if (result !in listOf(UisResult.CONNECTED, UisResult.SECOND_FACTOR)) {
                    current.close()
                    client = null
                }
            }
        } catch (cancelled: CancellationException) {
            if (client === current) dropClient()
            throw cancelled
        }
    }
}
