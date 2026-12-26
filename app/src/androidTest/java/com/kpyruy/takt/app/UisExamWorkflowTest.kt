package com.kpyruy.takt.app

import android.content.Context
import android.app.job.JobScheduler
import android.app.NotificationManager
import android.content.ContextWrapper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.longClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.data.UisExamRegistrationOutcome.CONFIRMED
import com.kpyruy.takt.core.data.AndroidReminderPermissions
import com.kpyruy.takt.core.data.PlanningSnapshot
import com.kpyruy.takt.core.data.UisAutoExamPlan
import com.kpyruy.takt.core.data.StudyPlanRepository
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.data.uis.UisBackgroundState
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.CourseStatus
import com.kpyruy.takt.core.model.ExamLayout
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.feature.settings.SettingsScreen
import com.kpyruy.takt.core.model.GradeItem
import com.kpyruy.takt.core.model.GradeItemType
import com.kpyruy.takt.core.model.GradeLetter
import com.kpyruy.takt.core.model.HomeWorkFilter
import com.kpyruy.takt.core.model.HomeWorkPeriod
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.home.HomeScreen
import com.kpyruy.takt.feature.subjects.SubjectDetailScreen
import java.security.KeyStore
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class UisExamWorkflowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun examCardShowsOnePlanControlAndUpdatesAfterBackgroundRegistration() {
        Fixture().use { fixture ->
            fixture.registrationOffered = false
            val account = fixture.connectedAccount()
            val layout = mutableStateOf(ExamLayout.AGENDA)
            compose.setContent {
                TaktTheme {
                    UisExamTermsScreen(course, listOf(course), account, layout.value,
                        authenticateDevice = null, onBack = {}, onOpenUisSettings = {})
                }
            }
            val arm = "uis-auto-exam-200"
            val planned = "uis-auto-exam-planned-200"
            val cancel = "uis-auto-exam-cancel-200"
            fun awaitArm() = compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag(arm) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            for (mode in ExamLayout.entries) {
                compose.runOnIdle { layout.value = mode }
                awaitArm()
                compose.onNodeWithTag("exam-registration-status").assertDoesNotExist()
                compose.onNodeWithTag(arm).assertTouchHeightIsEqualTo(48.dp)
                compose.onNodeWithTag(arm).performScrollTo().performClick()
                compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(planned)).fetchSemanticsNodes().isNotEmpty() }
                assertEquals("200", account.autoExamPlans.value.single().term.id)
                compose.onNodeWithTag(arm).assertDoesNotExist()
                compose.onNodeWithTag(cancel).assertTouchHeightIsEqualTo(48.dp)
                compose.onNodeWithTag(cancel).performScrollTo().performClick()
                awaitArm()
                assertTrue(account.autoExamPlans.value.isEmpty())
            }
            assertEquals(0, fixture.writes.get())
            compose.onNodeWithTag(arm).performClick()
            compose.waitUntil(5_000) { account.autoExamPlans.value.isNotEmpty() }
            fixture.registrationOffered = true
            fixture.autoExamNow = account.autoExamPlans.value.single().opensAt
            runBlocking { account.checkAutoExams(false) { _, _, _ -> true } }
            compose.onNodeWithTag("uis-exam-cancel-200").assertIsEnabled()
            compose.onNodeWithTag(cancel).assertDoesNotExist()
            compose.onNodeWithTag(arm).assertDoesNotExist()
            assertEquals(1, fixture.writes.get())
        }
    }

    @Test fun plannedRegistrationFollowsOpeningChangesAndResumesAfterSignIn() = runBlocking {
        Fixture().use { fixture ->
            val zone = ZoneId.of("Europe/Bratislava")
            fun at(day: Int, hour: Int) = LocalDateTime.of(2099, 1, day, hour, 0).atZone(zone).toInstant()
            fixture.autoExamNow = at(1, 8)
            val initial = fixture.connectedAccount()
            val term = initial.loadExamTerms(course).terms.single()
            initial.scheduleAutoExam(course, term)
            assertEquals(at(2, 8).toEpochMilli(), initial.autoExamPlans.value.single().nextCheckMillis)

            val account = fixture.connectedAccount()
            val notices = mutableListOf<String>()
            val notify: (String, String, String) -> Boolean = { id, _, message ->
                notices += "$id:$message"
                true
            }
            fixture.openingDate = "01/11/2099"
            fixture.autoExamNow = at(10, 8)
            account.checkAutoExams(false, notify)
            assertEquals(at(11, 8), account.autoExamPlans.value.single().opensAt)
            assertEquals(at(10, 9).toEpochMilli(), account.autoExamPlans.value.single().nextCheckMillis)
            assertEquals(0, fixture.writes.get())

            account.session.disconnect()
            fixture.autoExamNow = at(10, 9)
            account.checkAutoExams(false, notify)
            fixture.autoExamNow = at(11, 8)
            account.checkAutoExams(false, notify)
            assertEquals(listOf("signin:${com.kpyruy.takt.core.model.UiKey.UIS_AUTO_EXAM_SIGN_IN}"), notices)
            assertEquals(0, fixture.writes.get())
            assertTrue(account.autoExamPlans.value.single().needsSignIn)

            fixture.connect(account)
            account.checkAutoExams(true, notify)
            account.checkAutoExams(true, notify)
            assertEquals(1, fixture.writes.get())
            assertEquals("200:${com.kpyruy.takt.core.model.UiKey.UIS_AUTO_EXAM_SUCCESS}", notices.last())
            assertTrue(account.autoExamPlans.value.isEmpty())
            assertEquals("200", account.examRegistrations.value.single().id)
        }
    }

    @Test fun androidAcceptsThePeriodicUisCheck() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scheduler = context.getSystemService(JobScheduler::class.java)
        try {
            UisChangeCheckService.schedule(context, enabled = true)
            val job = scheduler.allPendingJobs.single { it.service.className == UisChangeCheckService::class.java.name }
            assertTrue(job.isPeriodic)
            assertEquals(30 * 60_000L, job.intervalMillis)
            assertFalse(job.isPersisted)
            UisChangeCheckService.schedule(context, enabled = true, keepAlive = true)
            val monitor = scheduler.getPendingJob(job.id)!!
            assertTrue(monitor.isPersisted)
            assertEquals(15 * 60_000L, monitor.intervalMillis)
            assertNotNull(monitor.requiredNetwork)
        } finally {
            UisChangeCheckService.schedule(context, enabled = false)
        }
    }

    @Test fun permissionGuideLeavesBackgroundSessionOffUntilExplicitConsent() {
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            compose.setContent {
                TaktTheme {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.4f)) {
                        PermissionGuide(account, hasAccount = true, missing = emptySet(), refresh = {}, onDismiss = {})
                    }
                }
            }
            val toggle = compose.onNodeWithTag("uis-background-session")
            toggle.performScrollTo().assertIsEnabled()
            compose.onNodeWithTag("help-${UiKey.UIS_BACKGROUND_TITLE}").performClick()
            compose.onNodeWithText(t(UiKey.ACCESS_HELP_UIS)).assertExists()
            compose.onNodeWithText(t(UiKey.ACTION_CLOSE)).performClick()
            val shield = compose.onNodeWithTag("access-shield")
            val initial = shield.fetchSemanticsNode().boundsInWindow
            compose.onNodeWithTag("access-content").performTouchInput { swipeUp() }
            compose.onNodeWithText(t(UiKey.ACCESS_DATA)).performScrollTo().assertIsDisplayed()
            assertEquals(initial, shield.assertIsDisplayed().fetchSemanticsNode().boundsInWindow)
            compose.onNodeWithTag("access-continue").assertIsDisplayed()
            assertEquals(UisBackgroundState.OFF, account.backgroundState.value)
            assertFalse(fixture.preferences.contains("uis_background_session"))
        }
    }

    @Test fun xiaomiPowerModeIsNotConfirmedByAndroidExemption() {
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            compose.setContent {
                TaktTheme {
                    PermissionGuide(account, hasAccount = true, missing = setOf(UiKey.ACCESS_XIAOMI_POWER, UiKey.ACCESS_UNUSED),
                        refresh = {}, onDismiss = {})
                }
            }
            compose.onNodeWithText(t(UiKey.ACCESS_MANUAL_CHECK)).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("help-${UiKey.ACCESS_BATTERY}").performClick()
            compose.onNodeWithText(t(UiKey.ACCESS_HELP_XIAOMI)).assertExists()
            compose.onNodeWithText(t(UiKey.ACTION_CLOSE)).performClick()
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                compose.onNodeWithTag("help-${UiKey.ACCESS_UNUSED}").performScrollTo().performClick()
                compose.onNodeWithText(t(UiKey.ACCESS_HELP_UNUSED)).assertExists()
            }
        }
    }

    @Test fun activeSessionShowsTheActualNotificationStatus() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            runBlocking { account.setBackgroundSession(true) }
            val allowed = AndroidReminderPermissions.read(context).notificationsAllowed &&
                !AndroidReminderPermissions.uisChannelBlocked(context)
            compose.setContent {
                TaktTheme {
                    PermissionGuide(account, hasAccount = true, missing = emptySet(), refresh = {}, onDismiss = {})
                }
            }
            compose.onNodeWithText(t(if (allowed) UiKey.UIS_SESSION_READY else UiKey.UIS_SESSION_MUTED))
                .performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(t(UiKey.UIS_BACKGROUND_TITLE)).performClick()
            compose.waitUntil(5_000) { account.backgroundState.value == UisBackgroundState.OFF }
            compose.onNodeWithTag("uis-background-status").assertDoesNotExist()
        }
    }

    @Test fun automaticUpdatesSwitchPersistsConsentAndRemovesTheSessionWhenOff() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(AndroidReminderPermissions.read(context).notificationsAllowed)
        val app = context.applicationContext as TaktApplication
        val data = app.dataContainer
        val previous = TaktI18n.language
        try {
            Fixture().use { fixture ->
                val account = fixture.connectedAccount()
                TaktI18n.use(AppLanguage.ENGLISH)
                compose.setContent {
                    TaktTheme {
                        SettingsScreen(data.settingsRepository, data.backupRepository, data.documentStore,
                            data.studyPlanRepository, account, { _, reply -> reply(DeviceAuthenticationResult.CANCELLED) },
                            app.appReleaseRepository, onBack = {})
                    }
                }
                compose.onNodeWithText("Automatic UIS updates").performScrollTo().performClick()
                val toggle = compose.onNodeWithTag("uis-background-session")
                toggle.performScrollTo().assertIsEnabled()
                compose.onNodeWithText(t(UiKey.UIS_BACKGROUND_TITLE)).performClick()
                compose.waitUntil(5_000) { account.backgroundState.value == UisBackgroundState.ACTIVE }
                compose.onNodeWithText(t(UiKey.UIS_SESSION_READY)).assertIsDisplayed()
                assertEquals(UisBackgroundState.ACTIVE, fixture.reopen().backgroundState.value)
                toggle.performClick()
                compose.waitUntil(5_000) { account.backgroundState.value == UisBackgroundState.OFF }
                assertFalse(fixture.preferences.contains("uis_background_session"))
            }
        } finally {
            TaktI18n.use(previous)
        }
    }

    @Test fun encryptedSessionResumesGradeChecksAfterReopeningAndRotatesTheCookie() = runBlocking {
        Fixture().use { fixture ->
            fixture.sittingDate = "12/08/2020"
            fixture.registered = true
            val original = fixture.connectedAccount()
            original.loadExamTerms(course)
            assertEquals(UisBackgroundState.OFF, original.backgroundState.value)
            assertFalse(fixture.preferences.contains("uis_background_session"))
            original.setBackgroundSession(true)
            original.session.endInteractiveSession()
            assertEquals(UisResult.CONNECTED, original.session.state.value)
            val encrypted = fixture.preferences.getString("uis_background_session", null)!!
            assertFalse(encrypted.contains("fixture"))
            fixture.result = "good (C)"
            fixture.listResponse = { authenticated(sittings(registered = false, offered = false)) }
            val reopened = fixture.reopen()
            fixture.sessionResponse = { request ->
                if (request.getHeader("Cookie") == "UISAuth=fixture") {
                    authenticated("").setHeader("Set-Cookie", "UISAuth=renewed; Path=/; Secure; HttpOnly")
                } else loginPage()
            }
            var alerts = 0
            reopened.checkStudyChanges { alerts++ }
            assertEquals(1, alerts)
            assertEquals(GradeLetter.C, reopened.examAttempts.value.single().grade)
            assertNotEquals(encrypted, fixture.preferences.getString("uis_background_session", null))
            fixture.sessionResponse = { request ->
                if (request.getHeader("Cookie") == "UISAuth=renewed") authenticated("") else loginPage()
            }
            val rotated = fixture.reopen()
            rotated.checkStudyChanges { alerts++ }
            assertEquals(UisResult.CONNECTED, rotated.session.state.value)
            assertEquals(1, alerts)
            rotated.setBackgroundSession(false)
            rotated.session.endInteractiveSession()
            assertEquals(UisResult.DISCONNECTED, rotated.session.state.value)
            assertFalse(fixture.preferences.contains("uis_background_session"))
            val disabled = fixture.reopen()
            disabled.checkStudyChanges { fail("Unexpected check after disabling the session") }
            assertEquals(UisResult.DISCONNECTED, disabled.session.state.value)
        }
    }

    @Test fun savedSessionCannotBeResumedByAnotherOwner() = runBlocking {
        Fixture().use { fixture ->
            val original = fixture.connectedAccount()
            original.setBackgroundSession(true)
            check(fixture.preferences.edit().putString("student_owner_key", "different-owner").commit())
            val reopened = fixture.reopen()
            reopened.checkStudyChanges { fail("Unexpected grade check for another owner") }
            assertEquals(UisBackgroundState.SIGN_IN_REQUIRED, reopened.backgroundState.value)
            assertNotEquals(UisResult.CONNECTED, reopened.session.state.value)
            assertEquals(0, fixture.writes.get())
        }
    }

    @Test fun offlineResumeKeepsSessionButExpiryNotifiesOnceAndLogoutRemovesIt() = runBlocking {
        Fixture().use { fixture ->
            val original = fixture.connectedAccount()
            original.setBackgroundSession(true)
            val cold = fixture.reopen()
            var notices = 0
            suspend fun check() = cold.checkStudyChanges(onSignInRequired = { notices++; true }) { }
            fixture.sessionResponse = { MockResponse().setResponseCode(503) }
            check()
            assertEquals(UisBackgroundState.ACTIVE, cold.backgroundState.value)
            assertEquals(0, notices)
            fixture.sessionResponse = { loginPage() }
            check()
            check()
            assertEquals(UisBackgroundState.SIGN_IN_REQUIRED, cold.backgroundState.value)
            assertEquals(1, notices)
            assertEquals("", fixture.preferences.getString("uis_background_session", null))
            cold.session.disconnect()
            assertEquals(UisBackgroundState.OFF, fixture.reopen().backgroundState.value)
        }
    }

    @Test fun savedSessionRegistersOnceAfterColdStart() = runBlocking {
        Fixture().use { fixture ->
            val original = fixture.connectedAccount()
            val term = original.loadExamTerms(course).terms.single()
            original.setBackgroundSession(true)
            original.scheduleAutoExam(course, term)
            fixture.autoExamNow = original.autoExamPlans.value.single().opensAt
            val cold = fixture.reopen()
            cold.checkAutoExams(false) { _, _, _ -> true }
            cold.checkAutoExams(true) { _, _, _ -> true }
            assertEquals(1, fixture.writes.get())
            assertEquals("200", cold.examRegistrations.value.single().id)
            assertTrue(cold.autoExamPlans.value.isEmpty())
        }
    }

    @Test fun androidRunsTheJobWithAReopenedSession() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("uisSystemJob") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as TaktApplication
        val data = app.dataContainer
        val original = data.universityAccountRepository
        assumeFalse(original.hasAccount.value)
        val field = data.javaClass.getDeclaredField("universityAccountRepository").apply { isAccessible = true }
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            val term = account.loadExamTerms(course).terms.single()
            account.setBackgroundSession(true)
            account.scheduleAutoExam(course, term)
            val plan = account.autoExamPlans.value.single()
            fixture.autoExamNow = plan.opensAt
            val reopened = fixture.reopen()
            try {
                instrumentation.runOnMainSync {
                    field.set(data, reopened)
                    // Let Android dispatch the actual service while the synthetic UIS clock is at opening time.
                    UisAutoExamJob.rearm(app, listOf(plan.copy(nextCheckMillis = System.currentTimeMillis() + 2_000)))
                }
                withTimeout(60_000) { reopened.autoExamPlans.first { it.isEmpty() } }
                assertEquals(1, fixture.writes.get())
                assertEquals("200", reopened.examRegistrations.value.single().id)
            } finally {
                instrumentation.runOnMainSync {
                    field.set(data, original)
                    UisAutoExamJob.rearm(app, original.autoExamPlans.value)
                }
            }
        }
    }

    @Test fun expiryDuringPreflightDoesNotConsumeThePlannedWrite() = runBlocking {
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            val term = account.loadExamTerms(course).terms.single()
            account.scheduleAutoExam(course, term)
            fixture.autoExamNow = account.autoExamPlans.value.single().opensAt
            val normal = fixture.listResponse
            val reads = AtomicInteger()
            fixture.listResponse = { if (reads.incrementAndGet() == 2) loginPage() else normal() }
            account.checkAutoExams(false) { _, _, _ -> true }
            assertEquals(0, fixture.writes.get())
            assertFalse(account.autoExamPlans.value.single().submitted)
            assertTrue(account.autoExamPlans.value.single().needsSignIn)
            fixture.connect(account)
            account.checkAutoExams(true) { _, _, _ -> true }
            assertEquals(1, fixture.writes.get())
            assertTrue(account.autoExamPlans.value.isEmpty())
        }
    }

    @Test fun expiryAfterTheWriteOnlyChecksItsResultAfterSignIn() = runBlocking {
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            val term = account.loadExamTerms(course).terms.single()
            account.scheduleAutoExam(course, term)
            fixture.autoExamNow = account.autoExamPlans.value.single().opensAt
            val normal = fixture.listResponse
            fixture.listResponse = { if (fixture.writes.get() == 1) loginPage() else normal() }
            account.checkAutoExams(false) { _, _, _ -> true }
            assertTrue(account.autoExamPlans.value.single().submitted)
            assertEquals(1, fixture.writes.get())
            fixture.registered = false
            fixture.listResponse = normal
            fixture.connect(account)
            account.checkAutoExams(true) { _, _, _ -> true }
            assertEquals(1, fixture.writes.get())
            assertTrue(account.autoExamPlans.value.isEmpty())
        }
    }

    @Test fun androidKeepsOnePersistentAutoExamCheckForTheEarliestPlan() {
        Fixture().use { fixture ->
            val term = runBlocking { fixture.connectedAccount().loadExamTerms(course).terms.single() }
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val later = UisAutoExamPlan(course.id, term, System.currentTimeMillis() + 120_000L)
            val sooner = later.copy(courseId = "other", nextCheckMillis = later.nextCheckMillis - 60_000L)
            fun job() = scheduler.allPendingJobs.single { it.service.className == UisAutoExamJob::class.java.name }
            fun schedule(vararg plans: UisAutoExamPlan) = instrumentation.runOnMainSync {
                UisAutoExamJob.rearm(context, plans.toList())
            }
            try {
                schedule(later)
                val initial = job()
                assertTrue(initial.isPersisted)
                assertFalse(initial.isPeriodic)
                assertNotNull(initial.requiredNetwork)
                assertTrue(initial.minLatencyMillis in 110_000L..120_000L)
                schedule(later, sooner)
                val rearmed = job()
                assertEquals(initial.id, rearmed.id)
                assertTrue(rearmed.minLatencyMillis in 50_000L..60_000L)
                schedule(sooner, later)
                assertEquals(rearmed, job())
            } finally {
                schedule()
            }
            assertTrue(scheduler.allPendingJobs.none { it.service.className == UisAutoExamJob::class.java.name })
        }
    }

    @Test fun androidPostsTheUisUpdateNotification() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(AndroidReminderPermissions.read(context).notificationsAllowed)
        val manager = context.getSystemService(NotificationManager::class.java)
        try {
            UisChangeCheckService.notifyChanges(context, AppLanguage.ENGLISH)
            compose.waitUntil(5_000) {
                manager.activeNotifications.any { it.notification.channelId == "takt_uis_updates_v1" }
            }
            val posted = manager.activeNotifications.single { it.notification.channelId == "takt_uis_updates_v1" }
            assertNotNull(posted.notification.contentIntent)
        } finally {
            manager.activeNotifications.filter { it.notification.channelId == "takt_uis_updates_v1" }
                .forEach { manager.cancel(it.id) }
        }
    }

    @Test fun todayShowsExamActionsAndOnlySeparatesWaitingWhenOtherWorkIsVisible() {
        Fixture().use { fixture ->
            fixture.registered = true
            val account = fixture.connectedAccount()
            val term = runBlocking { account.loadExamTerms(course).terms.single() }
            val data = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TaktApplication).dataContainer
            val waiting = GradeItem("awaiting", course.id, "Waiting quiz", GradeItemType.TEST,
                0.0, 20.0, completed = false, awaitingResult = true)
            val plan = MutableStateFlow<PlanningSnapshot?>(PlanningSnapshot(
                courses = listOf(course), absences = emptyList(), rules = emptyList(), oneOffEvents = emptyList(),
                exceptions = emptyList(), tasks = emptyList(), assessments = listOf(waiting),
                settings = AppSettings(homeWorkFilter = HomeWorkFilter(period = HomeWorkPeriod.ALL)),
            ))
            val exams = androidx.compose.runtime.mutableStateOf(emptyList<com.kpyruy.takt.core.data.UisExamTerm>())
            var destination: String? = null
            var cancellation: String? = null
            compose.setContent {
                TaktTheme {
                    HomeScreen(plan, data.studyContentRepository, data.settingsRepository, {}, {},
                        onOpenCourse = {}, onOpenAssessment = {}, onEventLongClick = {},
                        registeredExams = exams.value, onOpenExamTerms = { destination = it.id },
                        onCancelExam = { cancellation = it.id })
                }
            }
            compose.onNodeWithTag("home-awaiting-heading").assertExists()
            compose.onNodeWithTag("home-work-period").assertDoesNotExist()
            compose.onNodeWithTag("home-awaiting-divider").assertDoesNotExist()
            compose.runOnIdle { exams.value = listOf(term) }
            compose.onNodeWithTag("home-work-period").assertExists()
            compose.onNodeWithTag("home-awaiting-divider").assertExists()
            val row = compose.onNodeWithTag("home-exam-200")
            row.performScrollTo().performTouchInput { longClick() }
            compose.onNodeWithText("Відкрити терміни").performClick()
            compose.runOnIdle { assertEquals(course.id, destination) }
            row.performTouchInput { longClick() }
            compose.onNodeWithText("Скасувати реєстрацію").performClick()
            compose.runOnIdle { assertEquals(term.id, cancellation) }
            assertEquals(0, fixture.writes.get())
        }
    }

    @Test fun finishedExamSurvivesItsRemovalAndShowsTheGradeWhenUisPublishesIt() {
        Fixture().use { fixture ->
            fixture.sittingDate = "12/08/2020"
            fixture.registered = true
            fixture.detailsResponse = { duration(60) }
            val account = fixture.connectedAccount()
            val data = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TaktApplication).dataContainer
            val plan = MutableStateFlow<PlanningSnapshot?>(PlanningSnapshot(
                courses = listOf(course), absences = emptyList(), rules = emptyList(), oneOffEvents = emptyList(),
                exceptions = emptyList(), tasks = emptyList(), assessments = emptyList(), settings = AppSettings(),
            ))
            runBlocking { account.loadExamTerms(course) }
            fixture.listResponse = { authenticated(sittings(registered = false, offered = false)) }
            var notifications = 0
            runBlocking { account.checkStudyChanges { notifications++ } }
            assertEquals(0, notifications)
            assertTrue(account.examRegistrations.value.isEmpty())
            assertEquals("200", account.examAttempts.value.single().term.id)

            val screen = mutableStateOf("home")
            val planning = plan.value
            val subjectRepository = object : StudyPlanRepository by data.studyPlanRepository {
                override fun observeCourse(courseId: String) = flowOf(course)
            }
            compose.setContent {
                TaktTheme {
                    val attempts = account.examAttempts.collectAsStateWithLifecycle().value
                    when (screen.value) {
                        "terms" -> UisExamTermsScreen(course, listOf(course), account, ExamLayout.AGENDA,
                            authenticateDevice = null, onBack = {}, onOpenUisSettings = {})
                        "subject" -> SubjectDetailScreen(subjectRepository, data.gradeRepository, data.scheduleRepository,
                            data.settingsRepository, data.studyContentRepository, data.examRepository, data.documentStore,
                            courseId = course.id, onBack = {}, initialTab = "exam", planning = planning,
                            examAttempts = attempts, onOpenExamTerms = { screen.value = "terms" })
                        else -> HomeScreen(plan, data.studyContentRepository, data.settingsRepository, {}, {},
                            onOpenCourse = {}, onOpenAssessment = {}, onEventLongClick = {},
                            examAttempts = attempts, onOpenExamTerms = { screen.value = "terms" })
                    }
                }
            }
            compose.onNodeWithTag("home-awaiting-heading").assertExists()
            compose.onNodeWithTag("home-awaiting-divider").assertDoesNotExist()
            compose.onNodeWithTag("home-exam-200").performScrollTo().performClick()
            compose.onNodeWithTag("uis-exam-history").assertExists()
            compose.onNodeWithText("Спроба 1").assertExists()
            compose.onNodeWithText("Очікую оцінку").assertExists()
            compose.onNodeWithTag("uis-exam-cancel-200").assertDoesNotExist()

            fixture.result = "good (C)"
            check(fixture.preferences.edit().remove("uis_course_watch_checked_at").commit())
            runBlocking {
                account.checkStudyChanges { notifications++ }
                account.checkStudyChanges { notifications++ }
                val reopened = fixture.reopen()
                assertEquals(GradeLetter.C, withTimeout(5_000) {
                    reopened.examAttempts.first { it.isNotEmpty() }.single().grade
                })
            }
            assertEquals(1, notifications)
            assertEquals(0, fixture.writes.get())
            compose.onNodeWithText("Очікую оцінку").assertDoesNotExist()
            compose.onNodeWithText("C").assertExists()
            compose.runOnIdle { screen.value = "home" }
            compose.onNodeWithTag("home-exam-200").assertDoesNotExist()
            compose.runOnIdle { screen.value = "subject" }
            compose.onNodeWithTag("subject-exam-date").assertTextContains("C")
        }
    }

    @Test fun cancelAsksFirstThenOffersRegistrationForTheSameSitting() {
        Fixture().use { fixture ->
            fixture.registered = true
            val account = fixture.connectedAccount()
            val layout = mutableStateOf(ExamLayout.DATE_TILES)
            compose.setContent {
                TaktTheme {
                    UisExamTermsScreen(course, listOf(course), account, layout.value,
                        authenticateDevice = null, onBack = {}, onOpenUisSettings = {})
                }
            }
            val cancel = "uis-exam-cancel-200"
            val register = "uis-exam-register-200"
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag(cancel) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            for (mode in ExamLayout.entries) {
                compose.runOnIdle { layout.value = mode }
                val places = compose.onNodeWithText("1/25").getUnclippedBoundsInRoot()
                val term = compose.onNodeWithTag("uis-exam-term-200").getUnclippedBoundsInRoot()
                compose.onNodeWithText("Зареєстровано в UIS").assertExists()
                val registered = compose.onNodeWithTag("exam-registration-status").getUnclippedBoundsInRoot()
                val cancelButton = compose.onNodeWithTag(cancel)
                val cancelBounds = cancelButton.getUnclippedBoundsInRoot()
                cancelButton.assertTouchHeightIsEqualTo(48.dp)
                val startInset = if (mode == ExamLayout.AGENDA) 34.dp else 16.dp
                assertTrue(kotlin.math.abs((registered.left - term.left - startInset).value) <= 1f)
                assertTrue(kotlin.math.abs((cancelBounds.left - registered.right - 8.dp).value) <= 1f)
                assertTrue(kotlin.math.abs((term.right - cancelBounds.right - 16.dp).value) <= 1f)
                assertTrue(kotlin.math.abs((places.right - cancelBounds.right).value) <= 1f)
            }
            compose.onNodeWithTag(cancel).performClick()
            compose.onNodeWithTag("uis-exam-cancel-confirmation").assertExists()
            assertEquals(0, fixture.writes.get())
            compose.onNodeWithText("Залишити реєстрацію").performClick()
            compose.onNodeWithTag("uis-exam-cancel-confirmation").assertDoesNotExist()
            assertEquals(0, fixture.writes.get())
            compose.onNodeWithTag(cancel).performClick()
            compose.onNodeWithTag("uis-exam-confirm-cancel").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag(register) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, fixture.writes.get())
            assertTrue(account.examRegistrations.value.isEmpty())
            val registerButton = compose.onNodeWithTag(register)
            val card = compose.onNodeWithTag("uis-exam-term-200").getUnclippedBoundsInRoot()
            val button = registerButton.getUnclippedBoundsInRoot()
            val buttonStartInset = if (layout.value == ExamLayout.AGENDA) 34.dp else 16.dp
            assertTrue(kotlin.math.abs((button.left - card.left - buttonStartInset).value) <= 1f)
            assertTrue(kotlin.math.abs((card.right - button.right - 16.dp).value) <= 1f)
            registerButton.assertTouchHeightIsEqualTo(48.dp)
            compose.onNodeWithText("0/25").assertExists()
            registerButton.performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag(cancel) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("200", account.examRegistrations.value.single().id)
            assertEquals(2, fixture.writes.get())
        }
    }

    @Test fun expiredDetailsKeepConfirmedSittingAndRequireRefreshBeforeActions() {
        Fixture().use { fixture ->
            fixture.registered = true
            fixture.detailsResponse = ::loginPage
            val account = fixture.connectedAccount()
            compose.setContent {
                TaktTheme {
                    UisExamTermsScreen(
                        course, listOf(course), account, ExamLayout.DATE_TILES,
                        authenticateDevice = null, onBack = {}, onOpenUisSettings = {},
                    )
                }
            }
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText(signInMessage)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(UisResult.DISCONNECTED, account.session.state.value)
            compose.onNodeWithTag("uis-exam-term-200").assertExists()
            compose.onNodeWithText(signInMessage).assertExists()
            compose.onNodeWithTag("uis-exam-cancel-200").assertIsNotEnabled()
            val persisted = fixture.reopen()
            assertEquals("200", account.examRegistrations.value.single().id)
            assertEquals(account.examRegistrations.value, persisted.examRegistrations.value)
            assertEquals(account.examRegistrations.value, runBlocking { persisted.cachedExamTerms(course, listOf(course)) })

            fixture.detailsResponse = { duration(60) }
            fixture.connect(account)
            compose.onNodeWithTag("uis-exam-cancel-200").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Оновити терміни").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag("uis-exam-cancel-200") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(60, account.examRegistrations.value.single().durationMinutes)
            compose.onNodeWithText(signInMessage).assertDoesNotExist()
            compose.onNodeWithTag("uis-exam-cancel-200").assertIsEnabled()
            assertEquals(0, fixture.writes.get())
        }
    }

    @Test fun confirmedRegistrationSurvivesSignInPageFromDetails() = runBlocking {
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            val offered = account.loadExamTerms(course).terms.single()
            fixture.detailsResponse = ::loginPage

            val result = account.setExamRegistration(course, offered, true)

            assertEquals(CONFIRMED, result.outcome)
            assertTrue(result.requiresSignIn)
            assertTrue(result.terms.single().registered)
            assertEquals(UisResult.DISCONNECTED, account.session.state.value)
            assertEquals(result.terms, fixture.reopen().examRegistrations.value)
            assertEquals(1, fixture.writes.get())
        }
    }

    @Test fun registrationSurvivesUnavailableDurationAndRepositoryRecreation() = runBlocking {
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            val offered = account.loadExamTerms(course).terms.single()
            assertNull(offered.end)
            val details = CompletableDeferred<Unit>()
            val respond = CountDownLatch(1)
            fixture.detailsResponse = {
                details.complete(Unit)
                respond.await(10, TimeUnit.SECONDS)
                MockResponse().setResponseCode(503)
            }
            val update = async { account.setExamRegistration(course, offered, true) }
            try {
                withTimeout(5_000) { details.await() }
                assertEquals("200", account.examRegistrations.value.single().id)
            } finally {
                respond.countDown()
            }
            val result = update.await()
            assertEquals(CONFIRMED, result.outcome)
            assertFalse(result.requiresSignIn)
            assertNull(result.terms.single().end)
            val persisted = fixture.reopen().examRegistrations.value.single()
            assertEquals("200", persisted.id)
            assertNull(persisted.end)
            assertEquals(1, fixture.writes.get())
        }
    }

    @Test fun reusesCachedDurationUntilExplicitRefreshAndClearsRegistrationsOnEmptyList() = runBlocking {
        Fixture().use { fixture ->
            fixture.registered = true
            fixture.detailsResponse = { duration(90) }
            val term = fixture.connectedAccount().loadExamTerms(course).terms.single()
            assertEquals(term.start.plusMinutes(90), term.end)
            assertEquals(1, fixture.detailsRequests.get())

            assertTrue(fixture.preferences.edit().remove("exam_terms").commit())
            val account = fixture.connectedAccount()
            assertEquals(listOf(term), account.cachedExamTerms(course, listOf(course)))
            assertEquals(term.end, account.loadExamTerms(course).terms.single().end)
            assertEquals(1, fixture.detailsRequests.get())

            fixture.detailsResponse = { duration(60) }
            assertEquals(term.start.plusHours(1), account.loadExamTerms(course, refreshDurations = true).terms.single().end)
            assertEquals(2, fixture.detailsRequests.get())

            fixture.listResponse = { MockResponse().setResponseCode(503) }
            try {
                account.loadExamTerms(course)
                fail("A failed list read must be distinguishable from a successful empty list")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                assertEquals("200", account.cachedExamTerms(course, listOf(course)).single().id)
                assertEquals("200", account.examRegistrations.value.single().id)
            }

            fixture.listResponse = { authenticated(sittings(registered = false, offered = false)) }
            assertTrue(account.loadExamTerms(course).terms.isEmpty())
            assertTrue(account.cachedExamTerms(course, listOf(course)).isEmpty())
            assertTrue(account.examRegistrations.value.isEmpty())
            assertTrue(fixture.reopen().examRegistrations.value.isEmpty())
        }
    }

    @Test fun replacingAccountCancelsTheOldListReadAndClearsItsCache() = runBlocking {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assumeFalse(keyStore.containsAlias(keyAlias))
        try {
            // A disposable key lets save follow the production account transition without a device unlock prompt.
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
            Fixture(savedAccount = false).use { fixture ->
                val account = fixture.reopen()
                account.save("fixture-A", "fixture")
                fixture.connect(account)
                fixture.registered = true
                assertEquals("200", account.loadExamTerms(course).terms.single().id)
                val previousGeneration = account.examAccountGeneration.value

                val entered = CompletableDeferred<Unit>()
                fixture.listResponse = {
                    entered.complete(Unit)
                    MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                }
                val oldLoad = launch { account.loadExamTerms(course) }
                try {
                    withTimeout(5_000) { entered.await() }
                    withTimeout(5_000) { account.save("fixture-B", "fixture") }
                    assertTrue(oldLoad.isCancelled)
                    assertEquals("fixture-B", account.readAfterAuthentication()?.login)
                    assertTrue(account.examAccountGeneration.value > previousGeneration)
                    assertTrue(account.examRegistrations.value.isEmpty())
                    assertTrue(account.cachedExamTerms(course, listOf(course)).isEmpty())
                    val reopened = fixture.reopen()
                    assertTrue(reopened.examRegistrations.value.isEmpty())
                    assertTrue(reopened.cachedExamTerms(course, listOf(course)).isEmpty())
                } finally {
                    oldLoad.cancel()
                }
            }
        } finally {
            keyStore.deleteEntry(keyAlias)
        }
    }

    private class Fixture(savedAccount: Boolean = true) : AutoCloseable {
        private val app = InstrumentationRegistry.getInstrumentation().targetContext
        private val prefix = "uis-exams-${System.nanoTime()}"
        private val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$prefix-$name", mode)
        }
        val preferences = context.getSharedPreferences("takt_university_account", Context.MODE_PRIVATE)
        private val scopeJob = SupervisorJob()
        private val scope = CoroutineScope(scopeJob + Dispatchers.IO)
        private val uis = UisSessionFixture()
        val detailsRequests = AtomicInteger()
        val writes = AtomicInteger()
        @Volatile var registered = false
        @Volatile var registrationOffered = true
        @Volatile var sittingDate = "01/15/2099"
        @Volatile var openingDate = "01/10/2099"
        @Volatile var autoExamNow: Instant? = null
        @Volatile var result = ""
        @Volatile var sessionResponse: (RecordedRequest) -> MockResponse = { request ->
            if (request.getHeader("Cookie") == "UISAuth=fixture") authenticated("") else loginPage()
        }
        @Volatile var detailsResponse: () -> MockResponse = { MockResponse().setResponseCode(503) }
        @Volatile var listResponse: () -> MockResponse = {
            authenticated(sittings(registered, offered = !registered, date = sittingDate, opening = openingDate,
                actionOffered = registrationOffered))
        }
        init {
            uis.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/auth/?lang=sk" -> sessionResponse(request)
                    "$examList?termin=200;$study;prihlasit_ihned=1" -> {
                        writes.incrementAndGet()
                        registered = true
                        authenticated("")
                    }
                    "$examList?termin=200;$study;odhlasit_ihned=1" -> {
                        writes.incrementAndGet()
                        registered = false
                        authenticated("")
                    }
                    "$examList?$study;zalozka=1;lang=en" -> listResponse()
                    "/auth/studijni/studijni_povinnosti.pl?lang=en",
                    "/auth/studijni/studijni_povinnosti.pl?$study;lang=en" -> authenticated("""
                        <form name="formular"><input name="obdobi" value="34">
                        <select name="studium"><option value="12" selected>Study</option></select></form>
                        <table id="tmtab_1"><tr><td colspan="6">1st semester</td></tr>
                        <tr><td><a href="/auth/katalog/syllabus.pl?predmet=235">XYZ_6B</a></td>
                        <td>Synthetic UIS course</td><td>exm</td><td>5</td><td>1x</td><td>ENROLLED</td></tr></table>
                    """.trimIndent())
                    "/auth/student/pruchod_studiem.pl?$study;vyber=podrobne_vybrane_obdobi;lang=en" -> authenticated("""
                        <table><tr><th>Code</th><th>Result</th><th>Entered</th></tr>
                        <tr><td>XYZ_6B</td><td>$result</td><td>12/09/2020 (fulfilled: 08.12.2020)</td></tr></table>
                    """.trimIndent())
                    "/auth/student/terminy_info.pl?termin=200;$study;lang=en" -> {
                        detailsRequests.incrementAndGet()
                        detailsResponse()
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
            uis.server.start()
            if (savedAccount) check(preferences.edit().putString("credentials", "fixture")
                .putString("student_owner_key", prefix).commit())
        }

        fun reopen(): UniversityAccountRepository =
            UniversityAccountRepository(context, studentScope = scope, autoExamClock = { autoExamNow ?: Instant.now() })
                .also { uis.useServerForNewClients(it.session) }

        fun connectedAccount(): UniversityAccountRepository = reopen().also(::connect)

        fun connect(account: UniversityAccountRepository) = uis.connect(account.session, "12" to "34")

        override fun close() {
            try {
                uis.close()
            } finally {
                runBlocking { scopeJob.cancelAndJoin() }
                app.deleteSharedPreferences("$prefix-takt_university_account")
            }
        }
    }

    private companion object {
        val course = Course("uis:12:235", "XYZ_6B", "Synthetic UIS course", 5, 1, CourseStatus.ENROLLED)
        const val keyAlias = "takt_uis_credentials_v1"
        const val study = "studium=12;obdobi=34"
        const val examList = "/auth/student/terminy_seznam.pl"
        const val signInMessage = "Увійди в UIS або підтвердь код у налаштуваннях."

        fun authenticated(html: String) = MockResponse().setBody("<a href='/system/logout.pl'>Logout</a>$html")
        fun loginPage() = MockResponse().setBody("<form><input name='credential_1'></form>")
        fun duration(minutes: Int) = authenticated("<table><tr><td>Duration of event:</td><td>$minutes minutes</td></tr></table>")

        fun sittings(registered: Boolean, offered: Boolean, date: String = "01/15/2099", opening: String = "01/10/2099",
            actionOffered: Boolean = true): String {
            val action = if (registered) "odhlasit_ihned" else "prihlasit_ihned"
            val label = if (registered) "Unregister from an exam date now" else "Register for an exam date now"
            val actionLink = if (registered || actionOffered)
                "<a href='$examList?termin=200;$study;$action=1' title='$label'>Action</a>" else ""
            val row = """
                <tr><td>XYZ_6B</td><td><a href='/auth/katalog/syllabus.pl?predmet=235'>Course</a></td>
                <td>$date 09:00</td><td>T-201</td><td>examination<br>(written and oral)</td><td>${if (registered) 1 else 0}/25</td>
                <td>$opening 08:00<br>01/14/2099 23:00<br>01/14/2099 23:00</td>
                <td><a href='terminy_info.pl?termin=200;$study'>Details</a></td>
                <td>$actionLink</td></tr>
            """.trimIndent()
            return """
                <form><input name='studium' value='12'><input name='obdobi' value='34'>
                <select name='filtr_predmet'><option value='0' selected>All</option></select></form>
                ${table("table_1", "Log out", row.takeIf { registered })}
                ${table("table_2", "Register", row.takeIf { offered })}
                ${table("table_3", "Actions", null)}
            """.trimIndent()
        }

        fun table(id: String, action: String, row: String?) = """
            <table id='$id'><thead><tr><th>Code</th><th>Course</th><th>Date of exam sitting</th><th>Where</th>
            <th>Type (form)</th><th>Registered</th><th>Registration from<br>Register until<br>Unregister until</th>
            <th>Information</th><th>$action</th></tr></thead><tbody>
            ${row ?: "<tr><td colspan='9'>No suitable data found.</td></tr>"}</tbody></table>
        """.trimIndent()
    }
}
