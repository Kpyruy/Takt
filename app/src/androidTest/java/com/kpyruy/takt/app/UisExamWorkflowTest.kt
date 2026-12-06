package com.kpyruy.takt.app

import android.content.Context
import android.content.ContextWrapper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.data.UisExamRegistrationOutcome.CONFIRMED
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.CourseStatus
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test

class UisExamWorkflowTest {
    @Test fun registrationSurvivesUnavailableDurationAndRepositoryRecreation() = runBlocking {
        Fixture().use { fixture ->
            val account = fixture.connectedAccount()
            val offered = account.loadExamTerms(course).single()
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
            val term = fixture.connectedAccount().loadExamTerms(course).single()
            assertEquals(term.start.plusMinutes(90), term.end)
            assertEquals(1, fixture.detailsRequests.get())

            assertTrue(fixture.preferences.edit().remove("exam_terms").commit())
            val account = fixture.connectedAccount()
            assertEquals(listOf(term), account.cachedExamTerms(course, listOf(course)))
            assertEquals(term.end, account.loadExamTerms(course).single().end)
            assertEquals(1, fixture.detailsRequests.get())

            fixture.detailsResponse = { duration(60) }
            assertEquals(term.start.plusHours(1), account.loadExamTerms(course, refreshDurations = true).single().end)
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
            assertTrue(account.loadExamTerms(course).isEmpty())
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
                assertEquals("200", account.loadExamTerms(course).single().id)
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
        private val accounts = mutableListOf<UniversityAccountRepository>()
        private val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        private val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val detailsRequests = AtomicInteger()
        val writes = AtomicInteger()
        @Volatile var registered = false
        @Volatile var detailsResponse: () -> MockResponse = { MockResponse().setResponseCode(503) }
        @Volatile var listResponse: () -> MockResponse = { authenticated(sittings(registered, offered = !registered)) }
        private val server = MockWebServer().apply {
            useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "$examList?termin=200;$study;prihlasit_ihned=1" -> {
                        writes.incrementAndGet()
                        registered = true
                        authenticated("")
                    }
                    "$examList?$study;zalozka=1;lang=en" -> listResponse()
                    "/auth/student/terminy_info.pl?termin=200;$study;lang=en" -> {
                        detailsRequests.incrementAndGet()
                        detailsResponse()
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
            start()
        }

        init {
            if (savedAccount) check(preferences.edit().putString("credentials", "fixture").commit())
        }

        fun reopen(): UniversityAccountRepository = UniversityAccountRepository(context).also { accounts += it }

        fun connectedAccount(): UniversityAccountRepository = reopen().also(::connect)

        @Suppress("UNCHECKED_CAST")
        fun connect(account: UniversityAccountRepository) {
            val clientType = Class.forName("com.kpyruy.takt.core.data.uis.UisClient")
            val origin = server.url("/")
            val client = clientType.getDeclaredConstructor(HttpUrl::class.java).newInstance(origin)
            val transportField = clientType.getDeclaredField("http").apply { isAccessible = true }
            val transport = transportField.get(client) as OkHttpClient
            transport.cookieJar.saveFromResponse(origin, listOf(Cookie.Builder().name("UISAuth")
                .value("fixture").domain("localhost").path("/").build()))
            transportField.set(client, transport.newBuilder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build())
            clientType.getDeclaredField("primaryStudyContext").apply { isAccessible = true }.set(client, "12" to "34")
            account.session.javaClass.getDeclaredField("client").apply { isAccessible = true }.set(account.session, client)
            (account.session.javaClass.getDeclaredField("mutableState").apply { isAccessible = true }
                .get(account.session) as MutableStateFlow<UisResult>).value = UisResult.CONNECTED
        }

        override fun close() {
            accounts.forEach { it.session.disconnect() }
            server.shutdown()
            app.deleteSharedPreferences("$prefix-takt_university_account")
        }
    }

    private companion object {
        val course = Course("uis:12:235", "XYZ_6B", "Synthetic UIS course", 5, 1, CourseStatus.ENROLLED)
        const val keyAlias = "takt_uis_credentials_v1"
        const val study = "studium=12;obdobi=34"
        const val examList = "/auth/student/terminy_seznam.pl"

        fun authenticated(html: String) = MockResponse().setBody("<a href='/system/logout.pl'>Logout</a>$html")
        fun duration(minutes: Int) = authenticated("<table><tr><td>Duration of event:</td><td>$minutes minutes</td></tr></table>")

        fun sittings(registered: Boolean, offered: Boolean): String {
            val action = if (registered) "odhlasit_ihned" else "prihlasit_ihned"
            val label = if (registered) "Unregister from an exam date now" else "Register for an exam date now"
            val row = """
                <tr><td>XYZ_6B</td><td><a href='/auth/katalog/syllabus.pl?predmet=235'>Course</a></td>
                <td>01/15/2099 09:00 (Thu)</td><td>T-201</td><td>examination<br>(written)</td><td>1/25</td>
                <td>01/10/2099 08:00<br>01/14/2099 23:00<br>01/14/2099 23:00</td>
                <td><a href='terminy_info.pl?termin=200;$study'>Details</a></td>
                <td><a href='$examList?termin=200;$study;$action=1' title='$label'>Action</a></td></tr>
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
