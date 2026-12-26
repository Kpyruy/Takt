package com.kpyruy.takt.core.data

import kotlinx.coroutines.launch
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.model.UiKey
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.data.uis.UisBackgroundSession
import com.kpyruy.takt.core.data.uis.UisBackgroundState
import com.kpyruy.takt.core.data.uis.UisSession
import com.kpyruy.takt.core.data.uis.UisStudyPlan
import com.kpyruy.takt.core.data.uis.UisStudyResult
import com.kpyruy.takt.core.data.uis.UisPersonalTimetable
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.CourseStatus
import com.kpyruy.takt.core.model.CourseNameLanguage
import com.kpyruy.takt.core.model.ScheduleRule
import com.kpyruy.takt.core.model.OneOffScheduleEvent
import com.kpyruy.takt.core.model.SemesterPeriod
import com.kpyruy.takt.core.model.PassFailResult
import java.io.IOException
import java.time.LocalDate
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlinx.serialization.json.Json

class UniversityCredentials(val login: String, val password: String) {
    override fun toString() = "UniversityCredentials([redacted])"
}

/** Credentials stay on this device and are never included in Takt's study-data backup. */
data class UisImportProgress(
    val running: Boolean = false,
    val importedCourses: Int? = null,
    val summary: UisStudySummary? = null,
    val earnedCredits: Int? = null,
    val requiredCredits: Int? = null,
    val error: String? = null,
)

data class UisSyncActionState(val running: Boolean = false, val message: String? = null, val error: String? = null)

data class UisSyncPreview(
    val courses: List<Course>,
    val localCourses: List<Course>,
    val semester: Int?,
    val period: SemesterPeriod?,
    val localPeriod: SemesterPeriod?,
    val rules: List<ScheduleRule>,
    val oneOffEvents: List<OneOffScheduleEvent>,
    val localRules: List<ScheduleRule>,
    val localOneOffEvents: List<OneOffScheduleEvent>,
    val earnedCredits: Int?,
    val requiredCredits: Int?,
    val localEarnedCredits: Int?,
    val localRequiredCredits: Int?,
    val availableSections: Set<UisSyncSection> = UisSyncSection.entries.toSet(),
    val associatedCourseIds: Set<String> = emptySet(),
    internal val subjectByEventId: Map<String, String> = emptyMap(),
)

enum class UisAutoSyncOutcome { NOT_DUE, NEEDS_DEVICE_AUTH, SECOND_FACTOR, REVIEW_READY, APPLIED, FAILED }

private data class DownloadedUisPlan(
    val plan: UisStudyPlan,
    val courses: List<Course>,
    val sections: Set<UisSyncSection>,
    val period: SemesterPeriod?,
    val timetable: UisPersonalTimetable?,
)

private data class UisProgressBaseline(
    val statuses: Map<String, String> = emptyMap(),
    val passFailResults: Map<String, String> = emptyMap(),
    val earnedCredits: Int? = null,
    val requiredCredits: Int? = null,
)

class UniversityAccountRepository(
    context: Context,
    private val studyPlanRepository: StudyPlanRepository? = null,
    private val scheduleRepository: ScheduleRepository? = null,
    val settingsRepository: AppSettingsRepository? = null,
    teachingStore: TeachingStore = TeachingStore(),
    private val backupCoordinator: RoomBackupRepository? = null,
    studentHubStore: StudentHubStore = InMemoryStudentHubStore(),
    documentsStore: CourseDocumentsStore = InMemoryCourseDocumentsStore(),
    private val studentScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    autoExamClock: () -> Instant = Instant::now,
) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val background = UisBackgroundSession(preferences)
    val backgroundState = background.state
    val session = UisSession(background)
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val activeState = MutableStateFlow(preferences.contains(CIPHERTEXT))
    val hasAccount = activeState.asStateFlow()
    private val exams = UisExamRepository(preferences, session) { hasAccount.value }
    private val autoExams = UisAutoExamRegistration(preferences, session, exams, hasAccount.value, autoExamClock)
    val autoExamPlans = autoExams.plans
    val examTerms = exams.examTerms
    val examRegistrations = exams.examRegistrations
    val examAttempts = exams.examAttempts
    val examAccountGeneration = exams.accountGeneration

    suspend fun cachedExamTerms(course: Course, courses: List<Course>): List<UisExamTerm> =
        accountOperations.run { exams.cachedExamTerms(course, courses) }

    suspend fun loadExamTerms(course: Course, refreshDurations: Boolean = false): UisExamTerms = withAccountSession {
        require(course.supportsUisExams())
        ensureExamSession()
        val courses = examCourses(course)
        val terms = exams.loadExamTerms(course, courses, refreshDurations)
        if (refreshDurations) {
            val periods = exams.examAttempts.value.filter { it.term.findCourse(courses)?.id == course.id }
                .map { it.term.periodId }.distinct()
            val studyId = course.id.split(':')[1]
            for (period in periods) refreshExamGrades(studyId, period)
        }
        terms
    }

    suspend fun setExamRegistration(course: Course, term: UisExamTerm, register: Boolean): UisExamUpdate = withAccountSession {
        val courses = examCourses(course)
        require(course.supportsUisExams() && term.findCourse(courses)?.id == course.id)
        ensureExamSession()
        exams.setExamRegistration(course, courses, term, register).also {
            if (it.outcome == UisExamRegistrationOutcome.CONFIRMED) autoExams.cancel(term.id)
        }
    }

    suspend fun scheduleAutoExam(course: Course, term: UisExamTerm) = withAccountSession {
        val courses = examCourses(course)
        require(hasAccount.value && course.supportsUisExams() && term.findCourse(courses)?.id == course.id)
        val known = exams.cachedExamTerms(course, courses)
            .single { it.sameSittingAs(term) && it.registrationOpens == term.registrationOpens }
        autoExams.schedule(course.id, known)
    }

    suspend fun cancelAutoExam(termId: String) = withAccountSession { autoExams.cancel(termId) }

    suspend fun setBackgroundSession(enabled: Boolean) = withAccountSession {
        if (enabled) {
            check(hasAccount.value)
            session.enableBackground()
        } else {
            background.disable()
        }
    }

    suspend fun checkAutoExams(resumedSession: Boolean, notify: (String, String, String) -> Boolean) = withAccountSession {
        if (!hasAccount.value || autoExamPlans.value.isEmpty()) return@withAccountSession
        session.resumeBackground()
        autoExams.check(resumedSession, backgroundState.value == UisBackgroundState.ACTIVE) { id, code, message ->
            if (id == "signin") background.notifyOnce { notify(id, code, message) }
            else notify(id, code, message)
        }
    }

    private suspend fun examCourses(course: Course): List<Course> =
        studyPlanRepository?.observeCourses()?.first() ?: listOf(course)

    private suspend fun ensureExamSession() {
        if (!hasAccount.value) throw TeachingAuthenticationRequired()
        if (session.state.value == UisResult.SECOND_FACTOR) throw TeachingSessionUnavailable()
        if (session.state.value != UisResult.CONNECTED) {
            session.login(readAfterAuthentication() ?: throw TeachingAuthenticationRequired())
        }
        if (session.state.value != UisResult.CONNECTED) throw TeachingSessionUnavailable()
    }

    private val mutableInitialImportComplete = MutableStateFlow(preferences.getBoolean(INITIAL_IMPORT_DONE, false))
    val initialImportComplete = mutableInitialImportComplete.asStateFlow()
    private val mutableImportProgress = MutableStateFlow(UisImportProgress(
        earnedCredits = preferences.getInt(EARNED_CREDITS, -1).takeIf { it >= 0 },
        requiredCredits = preferences.getInt(REQUIRED_CREDITS, -1).takeIf { it >= 0 },
    ))
    val importProgress = mutableImportProgress.asStateFlow()
    private val mutableLastCheckOutcome = MutableStateFlow<UisAutoSyncOutcome?>(null)
    val lastCheckOutcome = mutableLastCheckOutcome.asStateFlow()
    private val mutablePreview = MutableStateFlow<UisSyncPreview?>(null)
    val syncPreview = mutablePreview.asStateFlow()
    private val mutableSyncAction = MutableStateFlow(UisSyncActionState())
    val syncAction = mutableSyncAction.asStateFlow()
    private val accountOperations = UisAccountOperations()
    private val actionMutex = Mutex()
    private var retryAction: Pair<String, suspend () -> Unit>? = null
    suspend fun retrySyncAction() { retryAction?.let { performPreviewAction(it.first, it.second) } }

    private suspend fun performPreviewAction(success: String, action: suspend () -> Unit) = accountOperations.run {
        if (!actionMutex.tryLock()) return@run
        mutableSyncAction.value = UisSyncActionState(running = true)
        retryAction = success to action
        try {
            coordinated { action() }
            retryAction = null
            mutableSyncAction.value = UisSyncActionState(message = success)
        } catch (cancelled: CancellationException) {
            mutableSyncAction.value = UisSyncActionState()
            throw cancelled
        } catch (error: Exception) {
            mutableSyncAction.value = UisSyncActionState(error = error.message ?: UiKey.TEXT_COULD_NOT_SAVE_UIS_CHANGES_CHECK_AGAIN)
        } finally { actionMutex.unlock() }
    }

    /** Call from an unlocked app. The UIS session and credentials never enter a backup. */
    suspend fun loadLessonOptions(code: String): List<UisLessonOption> = withAccountSession {
        check(hasAccount.value) { "UIS account is not connected" }
        if (session.state.value == UisResult.CONNECTED) session.check()
        if (session.state.value != UisResult.CONNECTED) {
            val credentials = readAfterAuthentication() ?: error("UIS credentials are unavailable")
            session.login(credentials)
        }
        check(session.state.value == UisResult.CONNECTED) { "UIS login needs attention" }
        session.readCourseLessons(code).map { item ->
            UisLessonOption(item.key, item.day, item.start, item.end, item.room, item.lessonType, item.date)
        }
    }
    private val teachingCache = CachedCourseTeachingRepository(
        store = teachingStore,
        loadTeachers = { course, refresh -> withAccountSession {
            ensureTeachingSession()
            session.readCourseTeachers(course, refresh)
        } },
        loadProfile = { id, language -> withAccountSession {
            ensureTeachingSession()
            session.readTeacherProfile(id, language)
        } },
        loadPhoto = { id -> withAccountSession { session.readTeacherPhoto(id) } },
    )
    val teachingRepository: CourseTeachingRepository get() = teachingCache
    private val documentsCache = CachedCourseDocumentsRepository(
        store = documentsStore,
        details = { document -> withAccountSession {
            ensureTeachingSession()
            session.readCourseDocumentDetails(document)
        } },
        ownerKey = { preferences.getString("student_owner_key", null) },
        stableWrite = { action -> coordinated(action) },
        loadKnown = { course, activeCodes, refresh, roots -> withAccountSession {
            ensureTeachingSession()
            session.readCourseDocuments(course.code, activeCodes, refresh, roots)
        } },
        load = { course, activeCodes, refresh -> withAccountSession {
            ensureTeachingSession()
            session.readCourseDocuments(course.code, activeCodes, refresh)
        } },
        stream = { document, output -> withAccountSession {
            ensureTeachingSession()
            session.downloadCourseDocument(document, output)
        } },
    )
    val courseDocumentsRepository: CourseDocumentsRepository get() = documentsCache


    /** Called only from the unlocked app; keystore requirements are unchanged. */
    private suspend fun ensureTeachingSession() {
        if (!hasAccount.value) throw TeachingAuthenticationRequired()
        if (session.state.value != UisResult.CONNECTED) {
            val credentials = try { readAfterAuthentication() }
                catch (_: Exception) { throw TeachingAuthenticationRequired() }
                ?: throw TeachingAuthenticationRequired()
            session.login(credentials)
        }
        if (session.state.value != UisResult.CONNECTED) throw TeachingSessionUnavailable()
    }

    val studentHubRepository = CachedStudentHubRepository(studentHubStore,studentScope,
        loadOverview = { session.readStudentHubOverview() }, loadStudy = { session.readStudentStudy(it) },
        hasAccount = { hasAccount.value }, ownerKey = { preferences.getString("student_owner_key",null) },
        coordinate = { action -> withAccountSession {
            if (session.state.value == UisResult.SECOND_FACTOR) throw TeachingSessionUnavailable()
            ensureTeachingSession()
            if(preferences.getString("student_owner_key",null)==null) {
                val login=readAfterAuthentication()?.login ?: throw TeachingAuthenticationRequired()
                check(preferences.edit().putString("student_owner_key",studentOwnerKey(login)).commit())
            }
            action()
        } }, stableWrite = { action -> coordinated(action) })

    private var studentRefreshJob: kotlinx.coroutines.Job? = null

    /** Called only from successful sign-in or an unlocked foreground entry, never by a screen. */
    @Synchronized
    fun refreshStudentHubInBackground() {
        if (!hasAccount.value || session.state.value == UisResult.SECOND_FACTOR || studentRefreshJob?.isActive == true) return
        studentRefreshJob = studentScope.launch {
            studentHubRepository.refresh()
            try {
                withAccountSession {
                    ensureExamSession()
                    exams.loadExamTerms()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the last confirmed registrations available offline.
            }
        }
    }

    private fun studentOwnerKey(login:String)=java.security.MessageDigest.getInstance("SHA-256")
        .digest(login.trim().lowercase(java.util.Locale.ROOT).toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}

    private var pendingAutoSections: Set<UisSyncSection>? = null
    private val autoMutex = Mutex()

    init {
        studentScope.launch { withAccountSession { exams.loadHistory() } }
    }

    suspend fun checkStudyChanges(
        periodic: Boolean = false,
        onSignInRequired: () -> Boolean = { false },
        onChanged: () -> Unit,
    ) = withAccountSession {
        if (!hasAccount.value) return@withAccountSession
        try {
            session.resumeBackground()
            if (session.state.value == UisResult.CONNECTED) readStudyChanges(periodic, onChanged)
        } finally {
            if (backgroundState.value == UisBackgroundState.SIGN_IN_REQUIRED &&
                session.state.value != UisResult.SECOND_FACTOR) background.notifyOnce(onSignInRequired)
        }
    }

    private suspend fun readStudyChanges(periodic: Boolean, onChanged: () -> Unit) {
        val now = System.currentTimeMillis()
        val checkedAt = preferences.getLong(COURSE_WATCH_CHECKED_AT, 0)
        val minimumGap = if (periodic && backgroundState.value == UisBackgroundState.ACTIVE) 60_000L else 15 * 60_000L
        if (checkedAt in (now - minimumGap)..now) return

        val plan = session.readStudyPlan(includeSlovakNames = false)
        val report = readWatchedStudyResults(plan.studyId, plan.periodId)
        try {
            exams.refreshRegistrations()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A temporarily unavailable exam list does not discard the known attempts or subject check.
        }
        var gradesChanged = report != null && exams.recordGrades(plan.studyId, plan.periodId, report.reportedGrades)
        val olderPeriods = exams.examAttempts.value.asSequence()
            .filter { it.grade == null && it.term.sourceCourseId.startsWith("uis:${plan.studyId}:") }
            .map { it.term.periodId }.filter { it != plan.periodId }.distinct()
        for (period in olderPeriods) {
            if (refreshExamGrades(plan.studyId, period)) gradesChanged = true
        }
        val previous = preferences.getString(COURSE_WATCH, null)?.let {
            runCatching { Json.decodeFromString<UisCourseWatch>(it) }.getOrNull()
        }
        val current = plan.watchSnapshot(report?.official.orEmpty(), previous)
        withContext(Dispatchers.IO) {
            check(preferences.edit().putString(COURSE_WATCH, Json.encodeToString(current))
                .putLong(COURSE_WATCH_CHECKED_AT, now).commit())
        }
        if (current.changedSince(previous) || gradesChanged) onChanged()
    }

    private suspend fun refreshExamGrades(studyId: String, periodId: String): Boolean {
        val report = readWatchedStudyResults(studyId, periodId) ?: return false
        return exams.recordGrades(studyId, periodId, report.reportedGrades)
    }

    private suspend fun readWatchedStudyResults(studyId: String, periodId: String) = try {
        session.readStudyResults(studyId, periodId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    suspend fun setFirstCourseNameChoice(language: CourseNameLanguage) {
        require(language != CourseNameLanguage.FOLLOW_APP)
        settingsRepository?.setUkrainianCourseNameFallback(language)
        settingsRepository?.setCourseNameLanguage(language)
    }

    suspend fun signIn(credentials: UniversityCredentials) = withAccountSession {
        pendingAutoSections = null
        session.login(credentials)
        if (session.state.value == UisResult.CONNECTED) preferences.edit().remove(AUTO_INVALID_DAY).apply()
        importAfterLogin()
    }

    suspend fun submitCode(code: String) = withAccountSession {
        session.submitCode(code)
        if (session.state.value == UisResult.CONNECTED && pendingAutoSections != null) {
            val sections = pendingAutoSections.orEmpty()
            pendingAutoSections = null
            fetchAutomatic(sections, LocalDate.now())
        } else importAfterLogin()
        if (session.state.value == UisResult.CONNECTED) refreshStudentHubInBackground()
    }

    suspend fun retryImport() = withAccountSession { importAfterLogin(manual = true) }

    suspend fun checkAndImport() = withAccountSession {
        session.check()
        importAfterLogin(manual = true)
    }

    suspend fun checkProgressNow(): UisAutoSyncOutcome =
        fetchSelectedManually(setOf(UisSyncSection.PROGRESS))

    suspend fun checkTimetableNow(): UisAutoSyncOutcome =
        fetchSelectedManually(setOf(UisSyncSection.TIMETABLE))

    private suspend fun fetchSelectedManually(sections: Set<UisSyncSection>): UisAutoSyncOutcome = withAccountSession {
        if (mutablePreview.value != null) return@withAccountSession UisAutoSyncOutcome.REVIEW_READY
        session.check()
        if (session.state.value != UisResult.CONNECTED) return@withAccountSession UisAutoSyncOutcome.FAILED
        fetchAutomatic(sections, LocalDate.now(), applyAllowed = false)
    }

    /** Runs when the owner opens an unlocked app. Keystore access never runs in a background worker. */
    suspend fun runAutoSyncIfDue(today: LocalDate = LocalDate.now()): UisAutoSyncOutcome = withAccountSession {
        if (hasAccount.value) session.resumeBackground()
        if (!hasAccount.value || !preferences.getBoolean(INITIAL_IMPORT_DONE, false) ||
            mutablePreview.value != null || studyPlanRepository == null || settingsRepository == null) {
            return@withAccountSession UisAutoSyncOutcome.NOT_DUE
        }
        if (preferences.getLong(AUTO_INVALID_DAY, Long.MIN_VALUE) == today.toEpochDay()) {
            return@withAccountSession UisAutoSyncOutcome.FAILED
        }
        if (session.state.value == UisResult.SECOND_FACTOR) return@withAccountSession UisAutoSyncOutcome.SECOND_FACTOR
        if (session.state.value == UisResult.CONNECTING) return@withAccountSession UisAutoSyncOutcome.NOT_DUE
        val localCourses = studyPlanRepository.observeCourses().first()
        val settings = settingsRepository.settings.value
        val currentSemester = settings.effectiveCurrentSemester(localCourses)
        val currentPeriod = currentSemester?.let(settings.semesterPeriods::get)
        val checked = UisSyncSection.entries.mapNotNull { section ->
            preferences.getLong("uis_auto_last_${section.name}", Long.MIN_VALUE)
                .takeIf { it != Long.MIN_VALUE }?.let { section to LocalDate.ofEpochDay(it) }
        }.toMap()
        val due = UisAutoSyncPlanner.due(today, settings.uisAutoSync, checked,
            currentPeriod?.studyStart, currentPeriod?.studyEnd, currentPeriod?.examEnd)
        if (due.isEmpty() && !personalDaysOffNeedImport()) return@withAccountSession UisAutoSyncOutcome.NOT_DUE
        if (session.state.value == UisResult.CONNECTED) {
            session.check()
            if (session.state.value == UisResult.UNAVAILABLE ||
                session.state.value == UisResult.UNEXPECTED_RESPONSE) return@withAccountSession UisAutoSyncOutcome.FAILED
        }
        if (session.state.value != UisResult.CONNECTED) {
            val credentials = runCatching { readAfterAuthentication() }.getOrNull()
                ?: return@withAccountSession UisAutoSyncOutcome.NEEDS_DEVICE_AUTH
            session.login(credentials)
            if (session.state.value == UisResult.INVALID_CREDENTIALS) {
                preferences.edit().putLong(AUTO_INVALID_DAY, today.toEpochDay()).apply()
            }
            if (session.state.value == UisResult.SECOND_FACTOR) {
                pendingAutoSections = due
                return@withAccountSession UisAutoSyncOutcome.SECOND_FACTOR
            }
            if (session.state.value != UisResult.CONNECTED) return@withAccountSession UisAutoSyncOutcome.FAILED
        }
        fetchAutomatic(due, today)
    }

    private suspend fun <T> withAccountSession(action: suspend () -> T): T =
        accountOperations.run { autoMutex.withLock { action() } }

    private suspend fun <T> coordinated(action: suspend () -> T): T =
        if (backupCoordinator == null) action() else backupCoordinator.withStableData(action)

    private suspend fun <T> applyUisImport(owner: String?, action: suspend () -> T): T = coordinated {
        // Account operations cancel and join old import jobs before replacing credentials.
        currentCoroutineContext().ensureActive()
        check(preferences.getString("student_owner_key", null) == owner && session.state.value == UisResult.CONNECTED)
        action()
    }

    private suspend fun fetchAutomatic(
        sections: Set<UisSyncSection>,
        today: LocalDate,
        applyAllowed: Boolean = true,
    ): UisAutoSyncOutcome {
        val study = studyPlanRepository ?: return UisAutoSyncOutcome.FAILED
        val settingsRepo = settingsRepository ?: return UisAutoSyncOutcome.FAILED
        val owner = preferences.getString("student_owner_key", null)
        val previous = mutableImportProgress.value
        mutableImportProgress.value = previous.copy(running = true, error = null)
        return try {
            val plan = session.readStudyPlan()
            val semester = plan.currentSemester
            if (semester != null) applyUisImport(owner) { settingsRepo.setUisCurrentSemester(semester) }
            val incoming = downloadUisPlan(plan, sections)
            val refreshCalendar = if (applyAllowed) sections.isNotEmpty() && academicCalendarDue(today)
                else UisSyncSection.TIMETABLE in sections
            val calendar = incoming.period ?: if (semester != null && refreshCalendar) {
                try {
                    session.readSelectedContext(plan.studyId, plan.periodId, calendar = true, timetable = false).first
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            } else null
            val personal = incoming.timetable ?: if (semester != null && applyAllowed && personalDaysOffNeedImport()) {
                try {
                    session.readSelectedContext(plan.studyId, plan.periodId, calendar = false, timetable = true).second
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            } else null
            if (semester != null) {
                applyUisImport(owner) { saveDaysOff(settingsRepo, semester, calendar, personal, today) }
            }
            if (sections.isEmpty()) {
                mutableImportProgress.value = previous
                return if (personal != null) UisAutoSyncOutcome.APPLIED else UisAutoSyncOutcome.NOT_DUE
            }
            applyUisImport(owner) { applyAutomaticImport(study, settingsRepo, incoming, today, applyAllowed) }
        } catch (cancelled: CancellationException) {
            mutableImportProgress.value = previous
            throw cancelled
        } catch (error: Exception) {
            mutableImportProgress.value = previous.copy(running = false,
                error = if (error is InvalidUisCourseId) error.message else UiKey.TEXT_COULD_NOT_CHECK_UIS_AUTOMATICALLY_TRY_MANUALLY)
            UisAutoSyncOutcome.FAILED.also { mutableLastCheckOutcome.value = it }
        }
    }

    private fun academicCalendarDue(today: LocalDate): Boolean =
        preferences.getLong(ACADEMIC_CALENDAR_CHECKED, Long.MIN_VALUE) != today.toEpochDay()

    private fun personalDaysOffNeedImport(): Boolean = !preferences.getBoolean(PERSONAL_DAYS_OFF_IMPORTED, false)

    private suspend fun saveDaysOff(
        settingsRepo: AppSettingsRepository,
        semester: Int,
        calendar: SemesterPeriod?,
        personal: UisPersonalTimetable?,
        today: LocalDate,
    ) {
        if (calendar == null && personal == null) return
        settingsRepo.updateSemesterPeriods { periods ->
            val current = periods[semester] ?: SemesterPeriod()
            periods + (semester to current.copy(
                daysOff = calendar?.daysOff ?: current.daysOff,
                timetableDaysOff = personal?.daysOff ?: current.timetableDaysOff,
            ))
        }
        preferences.edit().apply {
            if (calendar != null) putLong(ACADEMIC_CALENDAR_CHECKED, today.toEpochDay())
            if (personal != null) putBoolean(PERSONAL_DAYS_OFF_IMPORTED, true)
        }.apply()
    }

    private suspend fun downloadUisPlan(plan: UisStudyPlan, requested: Set<UisSyncSection>): DownloadedUisPlan {
        val sections = if (plan.currentSemester == null) requested - UisSyncSection.PERIODS else requested
        val results = if (UisSyncSection.PROGRESS in sections) session.readStudyResults(plan.studyId, plan.periodId).official
            else emptyMap()
        val (period, timetable) = session.readSelectedContext(plan.studyId, plan.periodId,
            calendar = UisSyncSection.PERIODS in sections, timetable = UisSyncSection.TIMETABLE in sections)
        val periodWithDaysOff = period?.copy(timetableDaysOff = timetable?.daysOff
            ?: plan.currentSemester?.let { settingsRepository?.settings?.value?.semesterPeriods?.get(it) }
                ?.timetableDaysOff.orEmpty())
        return DownloadedUisPlan(plan, plan.toCourses(results), sections, periodWithDaysOff, timetable)
    }

    private suspend fun applyAutomaticImport(
        study: StudyPlanRepository,
        settingsRepo: AppSettingsRepository,
        incoming: DownloadedUisPlan,
        today: LocalDate,
        applyAllowed: Boolean,
    ): UisAutoSyncOutcome {
        val (plan, courses, sections, period, timetable) = incoming
        val semester = plan.currentSemester
        val applyProgress = applyAllowed && UisSyncSection.PROGRESS in sections &&
            settingsRepo.settings.value.uisAutoSync.applyProgressAutomatically
        val applySubjects = applyAllowed && UisSyncSection.SUBJECTS in sections
        if (applySubjects || applyProgress) {
            val localForImport = study.observeCourses().first()
            val prepared = prepareAutomaticCourseImports(courses, localForImport, applySubjects)
            try { study.upsertImportedCourses(prepared) }
            catch (_: AmbiguousUisCourse) { /* Keep all local records and offer explicit selection in review. */ }
        }
        val localBefore = study.observeCourses().first()
        val localPeriod = semester?.let { settingsRepo.settings.value.semesterPeriods[it] }
        val lessons = prepareUisTimetable(plan.studyId, timetable?.lessons.orEmpty(), courses, localBefore)
        val baseline = readProgressBaseline()
        val nextStatuses = baseline.statuses.toMutableMap()
        val nextResults = baseline.passFailResults.toMutableMap()
        if (applyProgress) {
            courses.forEach { remote ->
                localBefore.matchingUisCourse(remote)?.let { local ->
                    val localResult = local.passFailResult?.name ?: "none"
                    study.setOfficialResult(local.id, remote.officialGrade, remote.fulfilledOn)
                    if (UisProgressAutoMerge.shouldApply(local.status.storageValue,
                            remote.status.storageValue, baseline.statuses[remote.code],
                            localResult.takeIf { remote.gradingType == com.kpyruy.takt.core.model.CourseGradingType.PASS_FAIL },
                            (remote.passFailResult?.name ?: "none").takeIf {
                                remote.gradingType == com.kpyruy.takt.core.model.CourseGradingType.PASS_FAIL
                            },
                            baseline.passFailResults[remote.code])) {
                        study.updateStatus(local.id, remote.status)
                        if (remote.gradingType == com.kpyruy.takt.core.model.CourseGradingType.PASS_FAIL) {
                            study.setPassFailResult(local.id, remote.passFailResult)
                            nextResults[remote.code] = remote.passFailResult?.name ?: "none"
                        }
                        nextStatuses[remote.code] = remote.status.storageValue
                    } else if (UisProgressAutoMerge.canRemember(local.status.storageValue,
                            remote.status.storageValue)) {
                        nextStatuses[remote.code] = remote.status.storageValue
                        if (local.passFailResult == remote.passFailResult) {
                            nextResults[remote.code] = localResult
                        }
                    }
                }
            }
            val localEarned = preferences.getInt(EARNED_CREDITS, -1).takeIf { it >= 0 }
            val localRequired = preferences.getInt(REQUIRED_CREDITS, -1).takeIf { it >= 0 }
            if (baseline.earnedCredits != null && baseline.requiredCredits != null &&
                localEarned == baseline.earnedCredits && localRequired == baseline.requiredCredits) {
                saveCredits(plan.earnedCredits, plan.requiredCredits)
                writeProgressBaseline(baseline.copy(statuses = nextStatuses, passFailResults = nextResults,
                    earnedCredits = plan.earnedCredits, requiredCredits = plan.requiredCredits))
            } else {
                writeProgressBaseline(baseline.copy(statuses = nextStatuses, passFailResults = nextResults,
                    earnedCredits = if (localEarned == plan.earnedCredits) plan.earnedCredits else baseline.earnedCredits,
                    requiredCredits = if (localRequired == plan.requiredCredits) plan.requiredCredits else baseline.requiredCredits))
            }
        } else if (UisSyncSection.PROGRESS in sections) {
            courses.forEach { remote ->
                localBefore.matchingUisCourse(remote)?.takeIf { it.status == remote.status }
                    ?.let {
                        nextStatuses[remote.code] = remote.status.storageValue
                        if (it.passFailResult == remote.passFailResult) {
                            nextResults[remote.code] = it.passFailResult?.name ?: "none"
                        }
                    }
            }
            writeProgressBaseline(baseline.copy(statuses = nextStatuses, passFailResults = nextResults))
        }
        val localAfter = study.observeCourses().first()
        val localRules = if (UisSyncSection.TIMETABLE in sections) scheduleRepository?.observeRules()?.first().orEmpty()
            else emptyList()
        val localEvents = if (UisSyncSection.TIMETABLE in sections) scheduleRepository?.observeOneOffEvents()?.first().orEmpty()
            else emptyList()
        val review = UisSyncPreview(courses, localAfter, semester, period, localPeriod,
            lessons.rules, lessons.oneOffEvents, localRules, localEvents, plan.earnedCredits, plan.requiredCredits,
            preferences.getInt(EARNED_CREDITS, -1).takeIf { it >= 0 },
            preferences.getInt(REQUIRED_CREDITS, -1).takeIf { it >= 0 }, sections,
            subjectByEventId = lessons.subjectByEventId)
        markChecked(sections, today)
        mutableImportProgress.value = UisImportProgress(
            earnedCredits = preferences.getInt(EARNED_CREDITS, -1).takeIf { it >= 0 },
            requiredCredits = preferences.getInt(REQUIRED_CREDITS, -1).takeIf { it >= 0 })
        val refreshed = refreshPreview(review)
        val changed = refreshed.hasRelevantDifferences()
        mutablePreview.value = refreshed.takeIf { changed }
        return (if (changed) UisAutoSyncOutcome.REVIEW_READY else UisAutoSyncOutcome.APPLIED)
            .also { mutableLastCheckOutcome.value = it }
    }

    private fun markChecked(sections: Set<UisSyncSection>, date: LocalDate) {
        val edit = preferences.edit()
        sections.forEach { edit.putLong("uis_auto_last_${it.name}", date.toEpochDay()) }
        edit.apply()
    }

    private suspend fun importAfterLogin(manual: Boolean = false) {
        if (session.state.value != UisResult.CONNECTED) return
        val owner = preferences.getString("student_owner_key", null)
        val study = studyPlanRepository
        val alreadyImported = preferences.getBoolean(INITIAL_IMPORT_DONE, false)
        val previous = mutableImportProgress.value
        if (study != null) mutableImportProgress.value = UisImportProgress(running = true)
        try {
            applyUisImport(owner) { settingsRepository?.setCurrentSemester(null) }
            if (study == null) return
            val plan = session.readStudyPlan()
            // The authenticated plan is sufficient to determine the semester, even when
            // results fail or reconnecting does not need to repeat the initial import.
            plan.currentSemester?.let { semester ->
                applyUisImport(owner) { settingsRepository?.setUisCurrentSemester(semester) }
            }
            if (!manual && alreadyImported) {
                mutableImportProgress.value = previous
                return
            }
            val incoming = downloadUisPlan(plan, UisSyncSection.entries.toSet())
            applyUisImport(owner) { applyInitialImport(study, incoming) }
        } catch (cancelled: CancellationException) {
            mutableImportProgress.value = previous
            throw cancelled
        } catch (error: Exception) {
            mutableImportProgress.value = previous.copy(running = false, error = when (error) {
                is InvalidUisCourseId -> error.message
                is IOException -> UiKey.TEXT_COULD_NOT_DOWNLOAD_UIS_DATA_CHECK_YOUR_CONNECTION
                is IllegalStateException, is IllegalArgumentException -> UiKey.TEXT_COULD_NOT_READ_THE_UIS_STUDY_PLAN_CALENDAR_OR_TIMETABLE
                else -> UiKey.TEXT_COULD_NOT_IMPORT_UIS_DATA
            })
        } finally {
            if (currentCoroutineContext().isActive && session.state.value == UisResult.CONNECTED) refreshStudentHubInBackground()
        }
    }

    private suspend fun applyInitialImport(study: StudyPlanRepository, incoming: DownloadedUisPlan) {
        val (plan, courses, sections, period, timetable) = incoming
        val semester = plan.currentSemester
        val localCourses = study.observeCourses().first()
        val localRules = scheduleRepository?.observeRules()?.first().orEmpty()
        val localOneOffs = scheduleRepository?.observeOneOffEvents()?.first().orEmpty()
        val localPeriod = semester?.let { settingsRepository?.settings?.value?.semesterPeriods?.get(it) }
        val first = !preferences.getBoolean(INITIAL_IMPORT_DONE, false)
        val count = if (first) {
            try { study.upsertImportedCourses(courses) }
            catch (_: AmbiguousUisCourse) { 0 }
        } else 0
        val importedCourses = study.observeCourses().first()
        val lessons = prepareUisTimetable(plan.studyId, timetable?.lessons.orEmpty(), courses, importedCourses)
        val canonicalIds = courses.mapTo(mutableSetOf()) { it.id }
        scheduleRepository?.let { schedule ->
            importInitialUisTimetable(first, localRules, localOneOffs,
                lessons.rules.map { it.copy(courseId = it.courseId?.takeIf(canonicalIds::contains)) },
                lessons.oneOffEvents.map { it.copy(courseId = it.courseId?.takeIf(canonicalIds::contains)) },
                schedule::replaceSchedule)
        }
        if (first && semester != null && period != null && (localPeriod == null || localPeriod.isEmpty)) {
            val current = settingsRepository?.settings?.value?.semesterPeriods.orEmpty()
            settingsRepository?.setSemesterPeriods(current + (semester to period))
        }
        if (semester != null) {
            settingsRepository?.let { saveDaysOff(it, semester, period, timetable, LocalDate.now()) }
        }
        if (count > 0) saveCredits(plan.earnedCredits, plan.requiredCredits)
        val baseline = readProgressBaseline()
        val known = baseline.statuses.toMutableMap()
        val knownResults = baseline.passFailResults.toMutableMap()
        courses.forEach { remote ->
            val local = if (count > 0) remote else localCourses.matchingUisCourse(remote)
            if (local?.status == remote.status) known[remote.code] = remote.status.storageValue
            if (local?.passFailResult == remote.passFailResult) {
                knownResults[remote.code] = remote.passFailResult?.name ?: "none"
            }
        }
        writeProgressBaseline(baseline.copy(statuses = known, passFailResults = knownResults,
            earnedCredits = if (count > 0) plan.earnedCredits else baseline.earnedCredits,
            requiredCredits = if (count > 0) plan.requiredCredits else baseline.requiredCredits))
        val review = UisSyncPreview(courses, importedCourses, semester, period, localPeriod,
            lessons.rules, lessons.oneOffEvents, localRules, localOneOffs, plan.earnedCredits, plan.requiredCredits,
            preferences.getInt(EARNED_CREDITS, -1).takeIf { it >= 0 },
            preferences.getInt(REQUIRED_CREDITS, -1).takeIf { it >= 0 }, sections,
            subjectByEventId = lessons.subjectByEventId)
        val refreshed = refreshPreview(review)
        val hasChanges = refreshed.hasRelevantDifferences()
        mutablePreview.value = refreshed.takeIf { hasChanges }
        mutableLastCheckOutcome.value = if (hasChanges) UisAutoSyncOutcome.REVIEW_READY
            else UisAutoSyncOutcome.APPLIED
        mutableImportProgress.value = UisImportProgress(
            importedCourses = count.takeIf { it > 0 },
            summary = UisStudySummary(courses),
            earnedCredits = preferences.getInt(EARNED_CREDITS, -1).takeIf { it >= 0 },
            requiredCredits = preferences.getInt(REQUIRED_CREDITS, -1).takeIf { it >= 0 },
        )
        preferences.edit().putBoolean(INITIAL_IMPORT_DONE, true).apply()
        markChecked(sections, LocalDate.now())
        mutableInitialImportComplete.value = true
    }

    suspend fun applyCourse(courseId: String, selectedLocalId: String? = null) = performPreviewAction(UiKey.TEXT_COURSE_UPDATED) {
        val preview = mutablePreview.value ?: return@performPreviewAction
        val remote = preview.courses.firstOrNull { it.id == courseId } ?: return@performPreviewAction
        studyPlanRepository?.upsertImportedCourses(listOf(remote),
            selectedLocalId?.let { mapOf(courseId to it) }.orEmpty())
        updateBaselineProgress(remote.code, remote.status, remote.passFailResult)
        refreshLocalPreview()
    }

    suspend fun applyProgress(courseId: String) = performPreviewAction(UiKey.TEXT_PROGRESS_UPDATED) {
        val preview = mutablePreview.value ?: return@performPreviewAction
        if (UisSyncSection.PROGRESS !in preview.availableSections) return@performPreviewAction
        val remote = preview.courses.firstOrNull { it.id == courseId } ?: return@performPreviewAction
        if (preview.localCourses.matchingUisCourse(remote) == null) return@performPreviewAction
        studyPlanRepository?.upsertImportedCourses(listOf(remote))
        studyPlanRepository?.setOfficialResult(remote.id, remote.officialGrade, remote.fulfilledOn)
        updateBaselineProgress(remote.code, remote.status, remote.passFailResult)
        refreshLocalPreview()
    }

    suspend fun applyAllProgress() = accountOperations.run {
        val preview = mutablePreview.value ?: return@run
        preview.courses.forEach { applyProgress(it.id) }
        applyCredits()
    }

    suspend fun applyCredits() = accountOperations.run {
        val preview = mutablePreview.value ?: return@run
        if (UisSyncSection.PROGRESS !in preview.availableSections) return@run
        saveCredits(preview.earnedCredits, preview.requiredCredits)
        val baseline = readProgressBaseline()
        writeProgressBaseline(baseline.copy(earnedCredits = preview.earnedCredits,
            requiredCredits = preview.requiredCredits))
        mutableImportProgress.value = mutableImportProgress.value.copy(
            earnedCredits = preview.earnedCredits, requiredCredits = preview.requiredCredits)
        mutablePreview.value = preview.copy(localEarnedCredits = preview.earnedCredits,
            localRequiredCredits = preview.requiredCredits)
    }

    suspend fun applyPeriod() = accountOperations.run {
        val preview = mutablePreview.value ?: return@run
        val semester = preview.semester ?: return@run
        if (UisSyncSection.PERIODS !in preview.availableSections || preview.period == null) return@run
        settingsRepository?.updateSemesterPeriods { current ->
            current + (semester to preview.period.copy(timetableDaysOff = current[semester]?.timetableDaysOff.orEmpty()))
        }
        refreshLocalPreview()
    }

    suspend fun addRule(id: String) = performPreviewAction(UiKey.TEXT_LESSON_ADDED) {
        val shown = mutablePreview.value ?: return@performPreviewAction
        if (UisSyncSection.TIMETABLE !in shown.availableSections) return@performPreviewAction
        val expected = shown.rules.firstOrNull { it.id == id } ?: return@performPreviewAction
        refreshLocalPreview()
        val current = mutablePreview.value ?: return@performPreviewAction
        val rule = current.rules.firstOrNull { it.id == id } ?: return@performPreviewAction
        check(rule.courseId == expected.courseId) { UiKey.TEXT_COULD_NOT_SAVE_UIS_CHANGES_CHECK_AGAIN }
        validateTimetableLinks(current, listOf(rule.id to rule.courseId))
        scheduleRepository?.upsertRule(rule)
        refreshLocalPreview()
    }

    suspend fun addOneOff(id: String) = performPreviewAction(UiKey.TEXT_LESSON_ADDED) {
        val shown = mutablePreview.value ?: return@performPreviewAction
        if (UisSyncSection.TIMETABLE !in shown.availableSections) return@performPreviewAction
        val expected = shown.oneOffEvents.firstOrNull { it.id == id } ?: return@performPreviewAction
        refreshLocalPreview()
        val current = mutablePreview.value ?: return@performPreviewAction
        val event = current.oneOffEvents.firstOrNull { it.id == id } ?: return@performPreviewAction
        check(event.courseId == expected.courseId) { UiKey.TEXT_COULD_NOT_SAVE_UIS_CHANGES_CHECK_AGAIN }
        validateTimetableLinks(current, listOf(event.id to event.courseId))
        scheduleRepository?.upsertOneOffEvent(event)
        refreshLocalPreview()
    }

    suspend fun replaceSchedule() = performPreviewAction(UiKey.TEXT_UIS_TIMETABLE_SAVED) {
        val shown = mutablePreview.value ?: return@performPreviewAction
        refreshLocalPreview()
        val preview = mutablePreview.value ?: return@performPreviewAction
        if (UisSyncSection.TIMETABLE !in preview.availableSections) return@performPreviewAction
        val schedule = scheduleRepository ?: return@performPreviewAction
        check(shown.rules == preview.rules && shown.oneOffEvents == preview.oneOffEvents) {
            UiKey.TEXT_COULD_NOT_SAVE_UIS_CHANGES_CHECK_AGAIN
        }
        validateTimetableLinks(preview, preview.rules.map { it.id to it.courseId } + preview.oneOffEvents.map { it.id to it.courseId })
        schedule.replaceSchedule(preview.rules, preview.oneOffEvents)
        refreshLocalPreview()
    }

    private fun validateTimetableLinks(preview: UisSyncPreview, events: List<Pair<String, String?>>) {
        val ids = preview.localCourses.mapTo(mutableSetOf()) { it.id }
        val courseBySubject = preview.courses.associateBy { it.id.substringAfterLast(':') }
        events.forEach { (id, courseId) ->
            val subjectId = preview.subjectByEventId[id]
            val remote = subjectId?.let(courseBySubject::get)
            require((subjectId == null || remote != null && courseId == remote.id) && (courseId == null || courseId in ids)) {
                uiMessage(UiKey.FORMAT_IMPORT_COURSE_VALUE_FROM_UIS_FIRST_THEN_TRY_ADDING_THE_TIMETABLE_AGAIN,
                    remote?.code ?: subjectId.orEmpty())
            }
        }
    }

    fun dismissPreview() {
        if (mutableSyncAction.value.running) return
        mutablePreview.value = null
        mutableSyncAction.value = UisSyncActionState()
        mutableLastCheckOutcome.value = null
    }

    private suspend fun refreshLocalPreview() {
        val current = mutablePreview.value ?: return
        mutablePreview.compareAndSet(current, refreshPreview(current))
    }

    private suspend fun refreshPreview(current: UisSyncPreview): UisSyncPreview {
        val local = studyPlanRepository?.observeCourses()?.first().orEmpty()
        val canonicalBySubject = current.courses.associateBy { it.id.substringAfterLast(':') }
        suspend fun resolve(eventId: String, previousId: String?): String? {
            current.subjectByEventId[eventId]?.let { subject ->
                canonicalBySubject[subject]?.let { remote ->
                    return local.matchingUisCourse(remote)?.id
                }
                return null
            }
            return previousId?.let { studyPlanRepository?.observeCourse(it)?.first()?.id }
        }
        return current.copy(
            localCourses = local,
            associatedCourseIds = studyPlanRepository?.importedCourseChoices().orEmpty(),
            courses = current.courses.map { remote ->
                val existing = local.matchingUisCourse(remote)
                remote.copy(officialGrade = remote.officialGrade ?: existing?.officialGrade,
                    fulfilledOn = remote.fulfilledOn ?: existing?.fulfilledOn)
            },
            rules = current.rules.map { it.copy(courseId = resolve(it.id, it.courseId)) },
            oneOffEvents = current.oneOffEvents.map { it.copy(courseId = resolve(it.id, it.courseId)) },
            localPeriod = current.semester?.let { settingsRepository?.settings?.value?.semesterPeriods?.get(it) },
            localRules = scheduleRepository?.observeRules()?.first().orEmpty(),
            localOneOffEvents = scheduleRepository?.observeOneOffEvents()?.first().orEmpty(),
        )
    }

    private fun saveCredits(earned: Int?, required: Int?) {
        preferences.edit().putInt(EARNED_CREDITS, earned ?: -1)
            .putInt(REQUIRED_CREDITS, required ?: -1).apply()
    }

    private fun readProgressBaseline(): UisProgressBaseline = runCatching {
        val raw = preferences.getString(PROGRESS_BASELINE, null) ?: return@runCatching UisProgressBaseline()
        val json = JSONObject(raw)
        val statuses = json.optJSONObject("statuses") ?: JSONObject()
        val results = json.optJSONObject("results") ?: JSONObject()
        UisProgressBaseline(statuses.keys().asSequence().associateWith { statuses.getString(it) },
            results.keys().asSequence().associateWith { results.getString(it) },
            json.optInt("earned", -1).takeIf { it >= 0 },
            json.optInt("required", -1).takeIf { it >= 0 })
    }.getOrDefault(UisProgressBaseline())

    private fun writeProgressBaseline(baseline: UisProgressBaseline) {
        val statuses = JSONObject()
        baseline.statuses.forEach { (code, status) -> statuses.put(code, status) }
        val results = JSONObject()
        baseline.passFailResults.forEach { (code, result) -> results.put(code, result) }
        val json = JSONObject().put("statuses", statuses).put("results", results)
            .put("earned", baseline.earnedCredits ?: -1)
            .put("required", baseline.requiredCredits ?: -1)
        preferences.edit().putString(PROGRESS_BASELINE, json.toString()).apply()
    }

    private fun updateBaselineProgress(code: String, status: CourseStatus, result: PassFailResult?) {
        val baseline = readProgressBaseline()
        writeProgressBaseline(baseline.copy(
            statuses = baseline.statuses + (code to status.storageValue),
            passFailResults = baseline.passFailResults + (code to (result?.name ?: "none"))))
    }

    /** Call only after a successful device authentication. */
    suspend fun save(login: String, password: String) = accountOperations.change {
        session.invalidate()
        pendingAutoSections = null
        retryAction = null
        mutablePreview.value = null
        mutableSyncAction.value = UisSyncActionState()
        mutableLastCheckOutcome.value = null
        val cleanLogin = login.trim()
        require(cleanLogin.isNotEmpty() && cleanLogin.length <= 254)
        require(password.isNotEmpty() && password.length <= 1024)
        val sameAccount = runCatching { readAfterAuthentication()?.login == cleanLogin }.getOrDefault(false)
        val plain = JSONObject().put("login", cleanLogin).put("password", password)
            .toString().toByteArray(StandardCharsets.UTF_8)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val ciphertext = cipher.doFinal(plain)
            val edit = preferences.edit()
                .putString(CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .putString(IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            if (!sameAccount) {
                background.disable()
                studentHubRepository.clear()
                teachingCache.clear()
                documentsCache.clear()
                autoExams.clearFrom(exams.clearFrom(edit)).remove(EARNED_CREDITS).remove(REQUIRED_CREDITS).remove(INITIAL_IMPORT_DONE)
                    .remove(PROGRESS_BASELINE).remove(AUTO_INVALID_DAY).remove(ACADEMIC_CALENDAR_CHECKED)
                    .remove(PERSONAL_DAYS_OFF_IMPORTED).remove(COURSE_WATCH).remove(COURSE_WATCH_CHECKED_AT)
                UisSyncSection.entries.forEach { edit.remove("uis_auto_last_${it.name}") }
            }
            edit.putString("student_owner_key",studentOwnerKey(cleanLogin))
            check(edit.commit()) { "Could not save UIS credentials" }
            if (!sameAccount) {
                exams.clearMemory()
                autoExams.clearMemory()
            }
            if (!sameAccount) documentsCache.clear() // Publish the new owner after its durable preference commit.
            if (!sameAccount) settingsRepository?.setUisCurrentSemester(null)
            activeState.value = true
            if (!sameAccount) mutableInitialImportComplete.value = false
            mutableImportProgress.value = if (sameAccount) mutableImportProgress.value.copy(
                running = false, importedCourses = null, error = null,
            ) else UisImportProgress()
        } finally {
            plain.fill(0)
        }
    }

    /** The keystore rejects decryption unless the owner recently authenticated. */
    fun readAfterAuthentication(): UniversityCredentials? {
        val encoded = preferences.getString(CIPHERTEXT, null) ?: return null
        val iv = preferences.getString(IV, null) ?: error("Missing UIS credential IV")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        val plain = cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP))
        return try {
            val json = JSONObject(String(plain, StandardCharsets.UTF_8))
            UniversityCredentials(json.getString("login"), json.getString("password"))
        } finally {
            plain.fill(0)
        }
    }

    /** Call only after a successful device authentication. */
    suspend fun remove() = accountOperations.change {
        studentHubRepository.clear()
        teachingCache.clear()
        documentsCache.clear()
        session.disconnect()
        pendingAutoSections = null
        retryAction = null
        mutablePreview.value = null
        mutableSyncAction.value = UisSyncActionState()
        mutableLastCheckOutcome.value = null
        check(autoExams.clearFrom(exams.clearFrom(preferences.edit())).remove(CIPHERTEXT).remove(IV).remove("student_owner_key")
            .remove(EARNED_CREDITS).remove(REQUIRED_CREDITS).remove(INITIAL_IMPORT_DONE)
            .remove(PROGRESS_BASELINE).remove(AUTO_INVALID_DAY).remove(ACADEMIC_CALENDAR_CHECKED).apply {
                remove(PERSONAL_DAYS_OFF_IMPORTED)
                remove(COURSE_WATCH)
                remove(COURSE_WATCH_CHECKED_AT)
                UisSyncSection.entries.forEach { remove("uis_auto_last_${it.name}") }
            }.commit()) { UiKey.TEXT_COULD_NOT_REMOVE_UIS_CREDENTIALS }
        exams.clearMemory()
        autoExams.clearMemory()
        keyStore.deleteEntry(KEY_ALIAS)
        settingsRepository?.setUisCurrentSemester(null)
        activeState.value = false
        mutableInitialImportComplete.value = false
        mutableImportProgress.value = UisImportProgress()
    }

    private fun secretKey(): SecretKey {
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(
                AUTH_SECONDS,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(AUTH_SECONDS)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(builder.build()) }.generateKey()
    }

    private companion object {
        const val PREFERENCES = "takt_university_account"
        const val CIPHERTEXT = "credentials"
        const val IV = "iv"
        const val EARNED_CREDITS = "uis_earned_credits"
        const val REQUIRED_CREDITS = "uis_required_credits"
        const val INITIAL_IMPORT_DONE = "uis_initial_import_done"
        const val PROGRESS_BASELINE = "uis_progress_baseline"
        const val AUTO_INVALID_DAY = "uis_auto_invalid_day"
        const val ACADEMIC_CALENDAR_CHECKED = "uis_academic_calendar_checked"
        const val PERSONAL_DAYS_OFF_IMPORTED = "uis_personal_days_off_imported"
        const val COURSE_WATCH = "uis_course_watch"
        const val COURSE_WATCH_CHECKED_AT = "uis_course_watch_checked_at"
        const val KEY_ALIAS = "takt_uis_credentials_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val AUTH_SECONDS = 30
    }
}

private fun UisStudyPlan.toCourses(results: Map<String, UisStudyResult> = emptyMap()): List<Course> = courses.map { source ->
    Course(
        id = "uis:$studyId:${source.subjectId}",
        code = source.code,
        title = source.title,
        titleEn = source.title,
        titleSk = source.titleSk,
        credits = source.credits,
        semester = source.semester,
        status = source.status,
        requirementType = source.requirementType,
        syllabusUrl = source.syllabusUrl,
        gradingType = source.gradingType,
        passFailResult = if (source.gradingType == com.kpyruy.takt.core.model.CourseGradingType.PASS_FAIL &&
            source.status == CourseStatus.FULFILLED) PassFailResult.PASSED else null,
        officialGrade = results[source.code]?.grade,
        fulfilledOn = results[source.code]?.fulfilledOn,
    )
}

private fun UisSyncPreview.hasRelevantDifferences(): Boolean {
    // ID adoption remains reviewable even when only progress/timetable was fetched.
    if (courses.any { remote -> remote.id !in associatedCourseIds && localCourses.filter { it.matchesUisCourse(remote) }.any { it.id != remote.id } }) return true
    if (UisSyncSection.PROGRESS in availableSections &&
        (earnedCredits != localEarnedCredits || requiredCredits != localRequiredCredits ||
            courses.any { remote -> localCourses.matchingUisCourse(remote)?.let { local ->
                local.status != remote.status || local.passFailResult != remote.passFailResult ||
                    local.officialGrade != (remote.officialGrade ?: local.officialGrade) || local.fulfilledOn != (remote.fulfilledOn ?: local.fulfilledOn)
            } == true })) return true
    if (UisSyncSection.SUBJECTS in availableSections && courses.any { remote ->
            localCourses.matchingUisCourse(remote)?.let { local ->
                local.id != remote.id || local.titleEn != remote.titleEn || local.titleSk != remote.titleSk ||
                    local.credits != remote.credits || local.semester != remote.semester ||
                    local.gradingType != remote.gradingType || local.requirementType != remote.requirementType
            } ?: true
        }) return true
    if (UisSyncSection.PERIODS in availableSections && period != localPeriod) return true
    if (UisSyncSection.TIMETABLE in availableSections &&
        (rules.toSet() != localRules.toSet() || oneOffEvents.toSet() != localOneOffEvents.toSet())) return true
    return false
}

/** A first connection fills an empty timetable in one step, including classes without a plan match.
 * Their UIS title remains usable with a null course link. Existing local schedules require review.
 */
internal suspend fun importInitialUisTimetable(
    firstImport: Boolean,
    localRules: List<ScheduleRule>,
    localEvents: List<OneOffScheduleEvent>,
    remoteRules: List<ScheduleRule>,
    remoteEvents: List<OneOffScheduleEvent>,
    replaceSchedule: suspend (List<ScheduleRule>, List<OneOffScheduleEvent>) -> Unit,
): Boolean {
    if (!firstImport || localRules.isNotEmpty() || localEvents.isNotEmpty()) return false
    replaceSchedule(remoteRules, remoteEvents)
    return true
}
