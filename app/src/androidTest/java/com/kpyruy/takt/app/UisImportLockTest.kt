package com.kpyruy.takt.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.data.BackupCourse
import com.kpyruy.takt.core.data.BackupOneOffEvent
import com.kpyruy.takt.core.data.BackupPayload
import com.kpyruy.takt.core.data.BackupPayloadCodec
import com.kpyruy.takt.core.data.BackupSection
import com.kpyruy.takt.core.data.PlannedReminder
import com.kpyruy.takt.core.data.ReminderAlarmBackend
import com.kpyruy.takt.core.data.ReminderAlarmStore
import com.kpyruy.takt.core.data.ReminderDeliveryResult
import com.kpyruy.takt.core.data.ReminderNotificationDelivery
import com.kpyruy.takt.core.data.ReminderPermissionStatus
import com.kpyruy.takt.core.data.ReminderPlanner
import com.kpyruy.takt.core.data.ReminderCoordinator
import com.kpyruy.takt.core.data.TaktDataContainer
import com.kpyruy.takt.core.data.UisAutoSyncOutcome
import com.kpyruy.takt.core.data.prepareBackupRestoreReview
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.GradeLetter
import com.kpyruy.takt.core.model.ReminderCategory
import com.kpyruy.takt.core.model.ReminderRule
import com.kpyruy.takt.core.model.ReminderSettings
import java.io.File
import java.security.KeyStore
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test

class UisImportLockTest {
    @Test fun personalTimetableDayOffReachesTheDurablePlanningSnapshot() = runBlocking {
        withDelayedResults { _, data, _, _ ->
            val date = LocalDate.of(2026, 11, 17)
            data.universityAccountRepository.checkTimetableNow()
            val planning = data.readPlanningSnapshot()
            assertEquals(setOf(date), planning.settings.semesterPeriods.getValue(3).timetableDaysOff)
            val exported = BackupPayloadCodec.decode(data.backupRepository.exportJson())
            assertEquals(listOf(date.toString()), exported.settings.semesterPeriods.single { it.semester == 3 }.timetableDaysOff)
        }
    }

    @Test fun delayedUisResultsLeaveRestoreAndReminderDeliveryAvailable() = runBlocking {
        withDelayedResults { context, data, entered, release ->
            val backup = data.backupRepository
            val date = LocalDate.of(2026, 10, 14)
            val archived = BackupCourse("local", "LOCAL", "Original title", 5, 1, "enrolled", "COMPULSORY")
            backup.importJson(BackupPayloadCodec.encode(BackupPayload(
                courses = listOf(archived),
                oneOffEvents = listOf(BackupOneOffEvent("alarm", title = "Local reminder",
                    dateEpochDay = date.toEpochDay(), startMinute = 485, endMinute = 486, type = "REMINDER")),
            )))
            data.settingsRepository.setReminders(ReminderSettings(enabled = true)
                .withRule(ReminderCategory.REMINDER, ReminderRule(true, listOf(1))))
            val alarm = data.readPlanningSnapshot().let { snapshot ->
                ReminderPlanner.plan(
                    snapshot, Instant.parse("2026-10-14T08:00:00Z"), ZoneOffset.UTC,
                ).single { it.category == ReminderCategory.REMINDER }
            }
            val posted = mutableListOf<String>()
            val coordinator = ReminderCoordinator(
                context, MutableStateFlow(null), data::readPlanningSnapshot, TestAlarms,
                Clock.fixed(alarm.fireAt.plusSeconds(1), ZoneOffset.UTC), { ZoneOffset.UTC },
            )
            // A cold coordinator reads the exact durable alarm ledger and source data.
            ReminderAlarmStore(context).write(listOf(alarm))
            coordinator.start(object : ReminderNotificationDelivery {
                override fun bootstrapChannels(language: AppLanguage) = Unit
                override fun post(reminder: PlannedReminder, language: AppLanguage, zone: ZoneId): Boolean {
                    posted += reminder.id
                    return true
                }
                override fun cancel(id: String) = Unit
                override fun cancelAllReminders() = Unit
            })

            val account = data.universityAccountRepository
            val initialImport = async { account.retryImport() }
            try {
                withTimeout(5_000) { entered.await() }
                assertEquals(3, data.settingsRepository.settings.value.uisCurrentSemester)
                withTimeout(5_000) {
                    assertEquals("Original title", data.readPlanningSnapshot().courses.single().title)
                    val review = prepareBackupRestoreReview(backup.exportJson(), BackupPayloadCodec.encode(
                        BackupPayload(courses = listOf(archived.copy(title = "Restored title"))),
                    ))
                    backup.importSelection(review.select(setOf(BackupSection.SUBJECTS)))
                    assertEquals("Restored title", data.readPlanningSnapshot().courses.single().title)
                    assertEquals(ReminderDeliveryResult.DELIVERED, coordinator.deliver(alarm.id, alarm.fireAt.toEpochMilli()))
                    assertEquals(listOf(alarm.id), posted)
                }
                assertFalse(initialImport.isCompleted)
                release.countDown()
                initialImport.await()
                assertEquals(3, data.settingsRepository.settings.value.uisCurrentSemester)
                assertFalse(account.importProgress.value.running)
            } finally {
                release.countDown()
                initialImport.cancelAndJoin()
                coordinator.stopAndAwait()
            }
        }
    }

    @Test fun automaticPreviewUsesCoursesRestoredDuringRequest() = runBlocking {
        withDelayedResults(resultsResponse = {
            MockResponse().setBody("""
                $logout
                <table><tr><th>Code</th><th>Result</th><th>Entered</th></tr>
                <tr><td>RETAKE</td><td>Excellent (A)</td><td></td></tr></table>
            """.trimIndent())
        }) { _, data, entered, release ->
            val account = data.universityAccountRepository
            val refresh = async { account.checkProgressNow() }
            try {
                withTimeout(5_000) { entered.await() }
                val course = BackupCourse("uis:101:500", "RETAKE", "Restored during request", 5, 5, "enrolled", "COMPULSORY")
                withTimeout(5_000) {
                    data.backupRepository.importJson(BackupPayloadCodec.encode(BackupPayload(courses = listOf(course))))
                }
                release.countDown()
                assertEquals(UisAutoSyncOutcome.REVIEW_READY, refresh.await())
                val preview = checkNotNull(account.syncPreview.value)
                assertEquals(course.title, preview.localCourses.single().title)
                assertEquals(course.id, preview.courses.single().id)
                assertEquals(GradeLetter.A, preview.courses.single().officialGrade)
                assertNull(data.readPlanningSnapshot().courses.single().officialGrade)
            } finally {
                release.countDown()
                refresh.cancelAndJoin()
            }
        }
    }

    @Test fun removingAccountDrainsPendingAutomaticImport() = runBlocking {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assumeFalse(keyStore.containsAlias("takt_uis_credentials_v1"))
        withDelayedResults { _, data, entered, release ->
            val account = data.universityAccountRepository
            val refresh = async { account.checkProgressNow() }
            try {
                withTimeout(5_000) { entered.await() }
                assertEquals(3, data.settingsRepository.settings.value.uisCurrentSemester)
                withTimeout(5_000) { account.remove() }
                assertTrue(refresh.isCancelled)
                assertNull(data.settingsRepository.settings.value.uisCurrentSemester)
                assertNull(account.syncPreview.value)
                assertEquals(UisResult.DISCONNECTED, account.session.state.value)
                release.countDown()
                assertNull(data.settingsRepository.settings.value.uisCurrentSemester)
            } finally {
                release.countDown()
                refresh.cancelAndJoin()
            }
        }
    }

    private suspend fun withDelayedResults(
        resultsResponse: () -> MockResponse = { MockResponse().setResponseCode(503) },
        test: suspend (Context, TaktDataContainer, CompletableDeferred<Unit>, CountDownLatch) -> Unit,
    ) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = createTempDirectory(app.cacheDir.toPath(), "uis-import-lock-").toFile()
        val preferenceNames = ConcurrentHashMap.newKeySet<String>()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = root
            override fun getDatabasePath(name: String): File = File(root, name)
            override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(getDatabasePath(name))
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val isolated = "${root.name}-$name"
                preferenceNames += isolated
                return app.getSharedPreferences(isolated, mode)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val data = TaktDataContainer(context, scope)
        val server = MockWebServer()
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/auth/" -> MockResponse().setBody(logout)
                "/auth/studijni/studijni_povinnosti.pl" -> MockResponse().setBody("""
                    $logout
                    <form name=formular><input name=obdobi value=741><select name=studium>
                    <option value=101 selected>Study [term 1, year 2]</option></select></form>
                    <table id=tmtab_1><tr><td colspan=6>5th semester</td></tr>
                    <tr><td><a href='syllabus.pl?predmet=500'>RETAKE</a></td><td>Retake</td>
                    <td>Exm</td><td>5</td><td>1x</td><td>ENROLLED</td></tr></table>
                """.trimIndent())
                "/auth/student/pruchod_studiem.pl" -> {
                    entered.complete(Unit)
                    check(release.await(20, TimeUnit.SECONDS)) { "UIS test barrier must be released by the test" }
                    resultsResponse()
                }
                "/auth/student/moje_studium.pl" -> MockResponse().setBody("""
                    $logout<a href='/auth/katalog/rozvrhy_view.pl?rozvrh_student=101'>Timetable</a>
                """.trimIndent())
                "/auth/katalog/rozvrhy_view.pl" -> MockResponse().setBody(if (request.method == "POST") """
                    $logout<table id='tmtab_1'><tbody><tr><td colspan='9'>Day off: 11/17/2026</td></tr></tbody></table>
                """.trimIndent() else """
                    $logout<form method='post' action='/auth/katalog/rozvrhy_view.pl'>
                    <input type='hidden' name='rozvrh_student' value='101'>
                    <select name='format'><option value='list'>List</option></select></form>
                """.trimIndent())
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val session = data.universityAccountRepository.session
        try {
            val clientType = Class.forName("com.kpyruy.takt.core.data.uis.UisClient")
            val origin = server.url("/")
            val client = clientType.getDeclaredConstructor(HttpUrl::class.java).newInstance(origin)
            val transportField = clientType.getDeclaredField("http").apply { isAccessible = true }
            val transport = transportField.get(client) as OkHttpClient
            transport.cookieJar.saveFromResponse(origin, listOf(Cookie.Builder().name("UISAuth")
                .value("fixture").domain("localhost").path("/").build()))
            transportField.set(client, transport.newBuilder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build())
            session.javaClass.getDeclaredField("client").apply { isAccessible = true }.set(session, client)
            @Suppress("UNCHECKED_CAST")
            val state = session.javaClass.getDeclaredField("mutableState").apply { isAccessible = true }
                .get(session) as MutableStateFlow<UisResult>
            state.value = UisResult.CONNECTED
            test(context, data, entered, release)
        } finally {
            release.countDown()
            session.disconnect()
            scope.coroutineContext.job.cancelAndJoin()
            server.shutdown()
            data.database.close()
            preferenceNames.forEach(app::deleteSharedPreferences)
            root.deleteRecursively()
        }
    }

    private object TestAlarms : ReminderAlarmBackend {
        override fun permissions() = ReminderPermissionStatus(notificationsAllowed = true, exactAlarmsAllowed = true)
        override fun schedule(reminder: PlannedReminder, triggerAt: Instant) = true
        override fun cancel(id: String) = Unit
        override fun scheduleMaintenance(at: Instant) = Unit
        override fun cancelMaintenance() = Unit
    }

    private val logout = "<a href='/auth/system/logout.pl'>Logout</a>"
}
