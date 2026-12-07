package com.kpyruy.takt.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.data.*
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.database.TaktDatabase
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.io.path.createTempDirectory

/** Real restore, settings and authenticated import boundary; only HTTPS responses are synthetic. */
class UisRestoredSemesterTest {
    private val restoredSemester = BackupPayload(
        courses = listOf(BackupCourse("retake", "RETAKE", "Retake", 5, 5, "enrolled", "COMPULSORY")),
        settings = BackupSettings(currentSemester = 5),
        studentHub = BackupStudentHub(studies = listOf(
            BackupStudentStudy("101", "Current", active = true, currentSemester = 3),
            BackupStudentStudy("102", "Archive", active = false, currentSemester = 7),
        ), currentStudyId = "101", viewedStudyId = "102"),
    )

    @Test fun restoredPlanningMatchesFreshReadWithCachedSemester() = runBlocking {
        withPlanningData { data ->
            withTimeout(10_000) {
                data.backupRepository.importJson(planningBackup())
                val fresh = data.readPlanningSnapshot()
                assertRestoredPlanning(fresh)
                val live = data.planningSnapshot.first { it?.settings?.cachedStudySemester == 3 }
                assertEquals(fresh, live)
            }
        }
    }

    @Test fun publishesNoPartialSnapshotWhileRestoreIsPending() = runBlocking {
        val publicationPending = CompletableDeferred<Unit>()
        val finishRestore = CountDownLatch(1)
        withPlanningData(beforeSettingsPublication = {
            publicationPending.complete(Unit)
            check(finishRestore.await(10, TimeUnit.SECONDS)) { "Restore test did not release publication" }
        }) { data ->
            withTimeout(10_000) {
                val observed = Channel<PlanningSnapshot>(Channel.UNLIMITED)
                val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                    data.planningSnapshot.filterNotNull().collect { observed.send(it) }
                }
                val before = observed.receive()
                val restore = async { data.backupRepository.importJson(planningBackup()) }
                val fresh = try {
                    publicationPending.await()
                    assertEquals(BackupRestoreStatus.RESTORING, data.backupRepository.restoreStatus.value)
                    assertEquals("retake", data.studyPlanRepository.observeCourses().first().single().id)
                    val read = async(start = CoroutineStart.UNDISPATCHED) { data.readPlanningSnapshot() }
                    assertNull("A fresh read must wait for restore", withTimeoutOrNull(500) { read.await() })
                    assertEquals(before, data.planningSnapshot.value)
                    assertTrue("No new frame may be published during restore", observed.tryReceive().isFailure)
                    read
                } finally {
                    finishRestore.countDown()
                }
                restore.await()
                val after = fresh.await()
                assertRestoredPlanning(after)
                assertEquals(after, observed.receive())
                collector.cancelAndJoin()
            }
        }
    }

    private fun planningBackup() = BackupPayloadCodec.encode(restoredSemester.copy(
        scheduleRules = listOf(BackupScheduleRule("lesson", "retake", "Lesson", 1, 480, 540, "WEEKLY")),
        examInfo = listOf(BackupExamInfo("retake", dateEpochDay = 21_000, startMinute = 600, endMinute = 660)),
    ))

    private fun assertRestoredPlanning(snapshot: PlanningSnapshot) {
        assertEquals(5, snapshot.settings.currentSemester)
        val resolvedSemester = snapshot.settings.effectiveCurrentSemester(snapshot.courses)
        assertEquals(3, resolvedSemester)
        assertEquals("retake", snapshot.courses.single().id)
        assertEquals("lesson", snapshot.rules.single().id)
        assertEquals("retake", snapshot.examInfos.single().courseId)
    }

    private suspend fun withPlanningData(
        beforeSettingsPublication: (() -> Unit)? = null,
        test: suspend (TaktDataContainer) -> Unit,
    ) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = createTempDirectory(app.cacheDir.toPath(), "restored-planning-").toFile()
        val preferenceNames = mutableSetOf<String>()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = root
            override fun getDatabasePath(name: String): File = File(root, name)
            override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(getDatabasePath(name))
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val isolatedName = "${root.name}-$name"
                preferenceNames.add(isolatedName)
                val prefs = app.getSharedPreferences(isolatedName, mode)
                if (name != "takt_settings" || beforeSettingsPublication == null) return prefs
                val persisted = AtomicBoolean()
                return object : SharedPreferences by prefs {
                    override fun getString(key: String?, defValue: String?): String? {
                        // The first settings reload after persistence follows the Room commit.
                        if (persisted.getAndSet(false)) beforeSettingsPublication()
                        return prefs.getString(key, defValue)
                    }

                    override fun edit(): SharedPreferences.Editor {
                        val editor = prefs.edit()
                        return object : SharedPreferences.Editor by editor {
                            override fun commit(): Boolean = editor.commit().also(persisted::set)
                        }
                    }
                }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val data = TaktDataContainer(context, scope)
        try {
            test(data)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
            data.database.close()
            preferenceNames.forEach(app::deleteSharedPreferences)
            root.deleteRecursively()
        }
    }

    @Test fun offlineRestoreResolvesCurrentStudyBeforeRetakesAndIgnoresViewedArchive() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = "offline-semester-${System.nanoTime()}"
        val settings = SharedPreferencesAppSettingsRepository(context, preferences)
        val database = Room.inMemoryDatabaseBuilder(context, TaktDatabase::class.java).build()
        try {
            val backup = RoomBackupRepository(database, settings)
            val studyPlan = RoomStudyPlanRepository(database, settings)
            backup.importJson(BackupPayloadCodec.encode(restoredSemester))
            val persisted = settings.settings.value
            assertNull(persisted.uisCurrentSemester)
            val cached = RoomStudentHubStore(database).read()
            val courses = studyPlan.observeCourses().first()
            assertEquals(5, persisted.effectiveCurrentSemester(courses))
            assertEquals(3, persisted.withCachedStudySemester(cached).effectiveCurrentSemester(courses))

            settings.setUisCurrentSemester(3)
            val exported = backup.exportJson()
            settings.setUisCurrentSemester(null)
            backup.importJson(exported)
            assertEquals(3, settings.settings.value.uisCurrentSemester)
            assertEquals(3, settings.settings.value.effectiveCurrentSemester(courses))
        } finally {
            database.close()
            context.deleteSharedPreferences(preferences)
        }
    }

    @Test fun restoreBeforeUisImportKeepsDetectedSemesterWhenResultsFail() = runBlocking {
        verifyPostLogin(alreadyImported = false)
    }

    @Test fun reconnectRefreshesSemesterWithoutRepeatingTheCompletedImport() = runBlocking {
        verifyPostLogin(alreadyImported = true)
    }

    private suspend fun verifyPostLogin(alreadyImported: Boolean) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "restored-semester-${System.nanoTime()}"
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$prefix-$name", mode)
        }
        val database = Room.inMemoryDatabaseBuilder(context, TaktDatabase::class.java).build()
        val settings = SharedPreferencesAppSettingsRepository(context, prefix)
        val backup = RoomBackupRepository(database, settings)
        val studyPlan = RoomStudyPlanRepository(database, settings)
        val preferences = context.getSharedPreferences("takt_university_account", 0)
        val server = MockWebServer()
        val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.useHttps(serverTls.sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path.orEmpty().contains("studijni_povinnosti.pl") -> MockResponse().setBody("""
                    <a href='/auth/system/logout.pl'>Logout</a>
                    <form name=formular><input name=obdobi value=741><select name=studium>
                    <option value=101 selected>Study [term 1, year 2]</option></select></form>
                    <table id=tmtab_1><tr><td colspan=6>5th semester</td></tr>
                    <tr><td><a href='syllabus.pl?predmet=500'>RETAKE</a></td><td>Retake</td>
                    <td>Exm</td><td>5</td><td>1x</td><td>ENROLLED</td></tr></table>
                """.trimIndent())
                else -> MockResponse().setResponseCode(503)
            }
        }
        server.start()
        val account = UniversityAccountRepository(context, studyPlan, settingsRepository = settings, backupCoordinator = backup)
        try {
            // This is a fresh-device restore: the portable backup has no locally detected UIS semester.
            backup.importJson(BackupPayloadCodec.encode(BackupPayload(
                courses = listOf(BackupCourse("restored", "RETAKE", "Retake", 5, 5, "enrolled", "COMPULSORY")),
                settings = BackupSettings(currentSemester = 5))))
            assertNull(settings.settings.value.uisCurrentSemester)
            preferences.edit().putBoolean("uis_initial_import_done", alreadyImported).commit()
            val clientType = Class.forName("com.kpyruy.takt.core.data.uis.UisClient")
            val client = clientType.getDeclaredConstructor(HttpUrl::class.java).newInstance(server.url("/"))
            val transportField = clientType.getDeclaredField("http").apply { isAccessible = true }
            val transport = transportField.get(client) as OkHttpClient
            transport.cookieJar.saveFromResponse(server.url("/"), listOf(Cookie.Builder().name("UISAuth")
                .value("fixture").domain("localhost").path("/").build()))
            transportField.set(client, transport.newBuilder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build())
            account.session.javaClass.getDeclaredField("client").apply { isAccessible = true }.set(account.session, client)
            @Suppress("UNCHECKED_CAST")
            (account.session.javaClass.getDeclaredField("mutableState").apply { isAccessible = true }
                .get(account.session) as MutableStateFlow<UisResult>).value = UisResult.CONNECTED
            // Enter the exact post-authentication branch used by signIn/submitCode, without device credentials.
            suspendCoroutine<Unit> { continuation ->
                val method = account.javaClass.getDeclaredMethod("importAfterLogin", Boolean::class.javaPrimitiveType, Continuation::class.java)
                    .apply { isAccessible = true }
                if (method.invoke(account, false, continuation) !== COROUTINE_SUSPENDED) continuation.resume(Unit)
            }
            assertEquals("UIS term/year must be recorded independently of results/import completion", 3, settings.settings.value.uisCurrentSemester)
            assertEquals(3, settings.settings.value.effectiveCurrentSemester(studyPlan.observeCourses().first()))
            assertNull(settings.settings.value.currentSemester)
            assertFalse(account.importProgress.value.running)
            assertEquals(if (alreadyImported) 2 else 3, server.requestCount)
            assertEquals("Restored courses must survive a failed or already completed import", listOf("restored"), studyPlan.observeCourses().first().map { it.id })
        } finally {
            account.session.disconnect()
            server.shutdown()
            database.close()
            preferences.edit().clear().commit()
        }
    }
}
