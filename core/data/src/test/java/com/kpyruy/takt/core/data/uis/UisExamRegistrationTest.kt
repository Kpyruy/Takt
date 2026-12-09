package com.kpyruy.takt.core.data.uis

import com.kpyruy.takt.core.data.UisExamRegistrationOutcome.*
import com.kpyruy.takt.core.data.UisExamRefusal
import com.kpyruy.takt.core.data.findCourse
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.CourseStatus
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class UisExamRegistrationTest {
    private val server = MockWebServer().apply { start() }
    private val client = UisClient(server.url("/"))
    private val today = LocalDate.of(2099, 1, 15)
    private val context = "studium=12;obdobi=34"
    private val list = "$UIS_EXAM_LIST?$context;zalozka=1;lang=en"
    private val logout = """<a href="/system/logout.pl">Logout</a>"""

    @After fun close() { server.shutdown() }

    @Test fun readsDurationForAnOfferedTermAndShortensOnlyTheDisplayRoom() {
        connect()
        val row = row("200", "XYZ_6B", "235", action = register("200"))
            .replace("T-201", "T02 4.207 (TT-BO-MTF-T02)")
        enqueue(sittings("", row))
        val offered = client.readExamTerms().single()
        assertFalse(offered.registered)
        assertEquals("written", offered.form)
        assertEquals("T02 4.207", offered.displayRoom)
        assertEquals("T02 4.207 (TT-BO-MTF-T02)", offered.room)
        assertEquals("Auditorium (West)", offered.copy(room = "Auditorium (West)").displayRoom)
        assertNull(offered.end)
        enqueue(duration)
        assertEquals(60, client.readExamDuration(offered))
        val saved = kotlinx.serialization.json.Json.encodeToString(offered.copy(durationMinutes = 60))
        val cached = kotlinx.serialization.json.Json.decodeFromString<com.kpyruy.takt.core.data.UisExamTerm>(saved)
        assertEquals(offered.start.plusHours(1), offered.withCachedDuration(cached).end)
        assertNull(offered.copy(startsAt = offered.start.plusDays(1).toString()).withCachedDuration(cached).end)
        assertEquals(90, offered.copy(durationMinutes = 90).withCachedDuration(cached).durationMinutes)
        assertEquals(list, server.takeRequest().path)
        val request = server.takeRequest()
        assertEquals(detail("200"), request.path)
        assertEquals("GET", request.method)
    }

    @Test fun verifiesRegistrationAndCancellationWithoutSubmittingAnotherTermsAction() {
        connect()
        val first = row("100", "ABC_6B", "121", action = cancel("100"))
        val second = row("200", "XYZ_6B", "235", action = register("200"))
        val chosen = row("200", "XYZ_6B", "235", action = cancel("200"))
        enqueue(sittings(first, second))
        val term = client.readExamTerms().single { it.id == "200" }
        assertTrue(term.canRegister)
        assertEquals("uis:12:237", term.findCourse(listOf(
            Course("uis:17:235", "XYZ_6B", "Other study", 5, 1, CourseStatus.ENROLLED),
            Course("uis:12:237", "XYZ_6B", "Correct study", 5, 1, CourseStatus.ENROLLED),
        ))?.id)

        enqueue(sittings(first, second))
        server.enqueue(MockResponse().setResponseCode(500))
        enqueue(sittings(first + chosen, ""))
        val (afterRegister, registration) = client.setExamRegistration(term, true)
        assertEquals(CONFIRMED, registration)
        assertEquals(setOf("100", "200"), afterRegister.filter { it.registered }.map { it.id }.toSet())
        assertEquals(listOf(list, list, "$UIS_EXAM_LIST?termin=200;$context;prihlasit_ihned=1", list), paths(4))

        enqueue(sittings(first + chosen, ""))
        enqueue("Action response")
        enqueue(sittings(first, "")) // The cancelled term can disappear from UIS entirely.
        val (afterCancel, cancellation) = client.setExamRegistration(afterRegister.single { it.id == "200" }, false)
        assertEquals(CONFIRMED, cancellation)
        assertEquals(listOf("100"), afterCancel.filter { it.registered }.map { it.id })
        assertEquals(listOf(list, "$UIS_EXAM_LIST?termin=200;$context;odhlasit_ihned=1", list), paths(3))
    }

    @Test fun registrationReadBackConfirmsLostResponseWithoutResubmitting() {
        verifyRegistrationReadBack { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }
    }

    @Test fun registrationReadBackConfirmsRetryable503WithoutResubmitting() {
        verifyRegistrationReadBack { MockResponse().setResponseCode(503).setHeader("Retry-After", "0") }
    }

    @Test fun registrationReadBackConfirmsMalformedRedirectWithoutResubmitting() {
        verifyRegistrationReadBack { MockResponse().setResponseCode(302) }
    }

    private fun verifyRegistrationReadBack(writeResponse: () -> MockResponse) {
        connect()
        val write = "$UIS_EXAM_LIST?termin=200;$context;prihlasit_ihned=1"
        val writesTo200 = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                write -> {
                    writesTo200.incrementAndGet()
                    writeResponse()
                }
                list -> MockResponse().setBody(logout + if (writesTo200.get() > 0) {
                    sittings(row("200", "XYZ_6B", "235", action = cancel("200")), "")
                } else {
                    sittings("", row("200", "XYZ_6B", "235", action = register("200")))
                })
                else -> MockResponse().setResponseCode(404)
            }
        }
        val selected = client.readExamTerms().single()
        val update = client.setExamRegistration(selected, true)
        assertEquals(CONFIRMED, update.outcome)
        assertTrue(update.terms.single { it.id == "200" }.registered)
        val repeated = client.setExamRegistration(selected, true)
        assertEquals(CONFIRMED, repeated.outcome)
        assertEquals(listOf(list, list, write, list, list), paths(5))
        assertEquals(1, writesTo200.get())
        assertEquals(11, server.requestCount)
    }

    @Test fun blocksAnotherSittingOfSameKindUntilTheCurrentExamDayPasses() {
        val html = sittings(
            row("100", "ABC_6B", "121", action = cancel("100")),
            row("101", "ABC_6B", "456", action = register("101")) +
                row("102", "ABC_6B", "456", kind = "exam precondition - regular", action = register("102")) +
                row("103", "XYZ_6B", "235", action = cancel("103")),
        )
        val page = server.url(list)
        val now = UisExamParser.list(html, page, "12", "34", today).associateBy { it.term.id }
        assertTrue(now.getValue("101").term.conflictsWithRegistration)
        assertFalse(now.getValue("101").term.canRegister)
        assertTrue(now.getValue("102").term.canRegister)
        assertFalse(now.getValue("103").term.canCancel)
        assertFalse(now.getValue("103").term.canRegister)
        val later = UisExamParser.list(html, page, "12", "34", today.plusDays(1))
        assertTrue(later.single { it.term.id == "101" }.term.canRegister)
    }

    @Test fun reportsChangedTermWithoutWriting() {
        connect()
        val eligible = row("200", "XYZ_6B", "235", action = register("200"))
        enqueue(sittings("", eligible))
        val selected = client.readExamTerms().single()
        enqueue(sittings("", eligible.replace("T-201", "T-202")))
        val update = client.setExamRegistration(selected, true)
        assertEquals(TERM_CHANGED, update.outcome)
        assertEquals("T-202", update.terms.single().room)
        assertEquals(listOf(list, list), paths(2))
        assertEquals(8, server.requestCount)
    }

    @Test fun reportsUnavailableActionWithoutWriting() {
        connect()
        val eligible = row("200", "XYZ_6B", "235", action = register("200"))
        enqueue(sittings("", eligible))
        val selected = client.readExamTerms().single()
        enqueue(sittings("", row("200", "XYZ_6B", "235", action = cancel("200"))))
        val (updated, outcome) = client.setExamRegistration(selected, true)
        assertEquals(ACTION_UNAVAILABLE, outcome)
        assertFalse(updated.single().registered)
        assertEquals(listOf(list, list), paths(2))
        assertEquals(8, server.requestCount)
    }

    @Test fun reportsUnconfirmedWhenReadBackShowsNoRegistration() {
        connect()
        val page = sittings("", row("200", "XYZ_6B", "235", action = register("200")))
        enqueue(page)
        val selected = client.readExamTerms().single()
        enqueue(page)
        enqueue("Action response")
        enqueue(page)
        val update = client.setExamRegistration(selected, true)
        assertEquals(NOT_CONFIRMED, update.outcome)
        assertFalse(update.terms.single().registered)
        assertEquals(listOf(list, list, "$UIS_EXAM_LIST?termin=200;$context;prihlasit_ihned=1", list), paths(4))
    }

    @Test fun recognizesScopedApplicationLinkAndReportsRefusalAfterOneSubmissionAndReadBack() {
        connect()
        val application = "$UIS_EXAM_APPLICATION?termin=200;$context;lang=en"
        val link = """<a href="$application">Go to application Register for an exam date</a>"""
        val offered = sittings("", "", actions = row("200", "XYZ_6B", "235", action = link))
        enqueue(offered)
        val selected = client.readExamTerms().single()
        assertTrue(selected.canRegister)
        enqueue(offered)
        enqueue("""
            <form method="post" action="$UIS_EXAM_APPLICATION">
              <input type="hidden" name="termin" value="200"><input type="hidden" name="studium" value="12">
              <input type="hidden" name="obdobi" value="34"><input type="hidden" name="lang" value="en">
              <input type="submit" name="prihlasit" value="Register for an exam date">
            </form>
        """)
        enqueue("""<p class="error">There are no free places for this exam date.</p>""")
        enqueue(offered)
        val result = client.setExamRegistration(selected, true)
        assertEquals(NOT_CONFIRMED, result.outcome)
        assertEquals(UisExamRefusal.FULL, result.refusal)
        assertFalse(result.terms.single().registered)
        assertEquals(listOf(list, list, application), paths(3))
        val write = requireNotNull(server.takeRequest(1, TimeUnit.SECONDS))
        assertEquals(UIS_EXAM_APPLICATION, write.path)
        assertEquals("POST", write.method)
        assertTrue(write.body.readUtf8().contains("termin=200"))
        assertEquals(listOf(list), paths(1))
    }

    @Test fun readBackDoesNotConfirmADifferentSittingWithTheSameId() {
        connect()
        val eligible = sittings("", row("200", "XYZ_6B", "235", action = register("200")))
        enqueue(eligible)
        val selected = client.readExamTerms().single()
        enqueue(eligible)
        enqueue("Action response")
        val changed = row("200", "XYZ_6B", "235", action = cancel("200")).replace("T-201", "T-202")
        enqueue(sittings(changed, ""))
        val update = client.setExamRegistration(selected, true)
        assertEquals(NOT_CONFIRMED, update.outcome)
        assertEquals("T-202", update.terms.single().room)
    }

    private fun connect() {
        server.enqueue(MockResponse().setBody("""
            <form method="post" action="/system/login.pl">
            <input name="credential_0"><input type="password" name="credential_1"></form>
        """))
        server.enqueue(MockResponse().setBody("""{"need2FA":"false"}"""))
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/auth/")
            .addHeader("Set-Cookie", "UISAuth=fixture; Path=/"))
        enqueue("")
        assertEquals(UisResult.CONNECTED, client.login("test", "fixture"))
        val plan = """<form name="formular"><input name="obdobi" value="34">
            <select name="studium"><option value="12" selected>Study</option></select></form>
            <table id="tmtab_1"><tr><td colspan="6">1st semester</td></tr><tr>
            <td><a href="/auth/katalog/syllabus.pl?predmet=237">XYZ_6B</a></td>
            <td>Test course</td><td>Exm</td><td>5</td><td>1x</td><td>ENROLLED</td></tr></table>"""
        enqueue(plan)
        enqueue(plan)
        client.readStudyPlan()
        repeat(6) { server.takeRequest() }
    }

    private fun enqueue(html: String) = server.enqueue(MockResponse().setBody(logout + html))
    private fun paths(count: Int) = List(count) { server.takeRequest(1, TimeUnit.SECONDS)?.path }
    private fun detail(id: String) = "$UIS_EXAM_DETAILS?termin=$id;$context;lang=en"
    private val duration = "<table><tr><td>Duration of event:</td><td>60 minutes</td></tr></table>"

    private fun sittings(registered: String, offered: String, actions: String = ""): String = """
        <form><input name="studium" value="12"><input name="obdobi" value="34">
        <select name="filtr_predmet"><option value="0" selected>All</option></select></form>
        ${table("table_1", "Log out", registered)}
        ${table("table_2", "Register", offered)}
        ${table("table_3", "Actions", actions)}
    """

    private fun table(id: String, action: String, rows: String) = """
        <table id="$id"><thead><tr><th>Code</th><th>Course</th><th>Date of exam sitting</th><th>Where</th>
        <th>Type (form)</th><th>Registered</th><th>Registration from<br>Register until<br>Unregister until</th>
        <th>Information</th><th>$action</th></tr></thead><tbody>
        ${rows.ifEmpty { "<tr><td colspan='9'>No suitable data found.</td></tr>" }}
        </tbody></table>
    """

    private fun row(id: String, code: String, subject: String, kind: String = "examination", action: String) = """
        <tr><td>$code</td><td><a href="/auth/katalog/syllabus.pl?predmet=$subject">Course</a></td>
        <td>01/15/2099 09:00 (Thu)</td><td>T-201</td><td>$kind<br>(written)</td><td>1/25</td>
        <td>01/10/2099 08:00<br>01/14/2099 23:00<br>01/14/2099 23:00</td>
        <td><a href="terminy_info.pl?termin=$id;$context"><span title="Details"></span></a></td><td>$action</td></tr>
    """

    private fun register(id: String) =
        """<a href="terminy_seznam.pl?termin=$id;$context;prihlasit_ihned=1"><span title="Register for an exam date now"></span></a>"""
    private fun cancel(id: String) =
        """<a href="terminy_seznam.pl?termin=$id;$context;odhlasit_ihned=1"><span title="Unregister from an exam date now"></span></a>"""
}
