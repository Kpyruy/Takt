package com.kpyruy.takt.core.data.uis

import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UisExamRefusal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal const val UIS_EXAM_LIST = "/auth/student/terminy_seznam.pl"
internal const val UIS_EXAM_DETAILS = "/auth/student/terminy_info.pl"
internal const val UIS_EXAM_APPLICATION = "/auth/student/terminy_prihlaseni.pl"

internal object UisExamParser {
    data class Sitting(
        val term: UisExamTerm,
        val details: HttpUrl,
        val register: HttpUrl?,
        val cancel: HttpUrl?,
        val registrationForm: HttpUrl?,
    )

    data class Submission(val url: HttpUrl, val fields: List<Pair<String, String>>)

    private val id = Regex("[1-9][0-9]{0,15}")
    fun validId(value: String): Boolean = id.matches(value)
    private val timestampPattern = Regex("""\b(\d{1,2}/\d{1,2}/\d{4})\s+(\d{1,2}:\d{2})\b""")
    private val timestampFormat = DateTimeFormatter.ofPattern("M/d/uuuu H:mm", Locale.US)
        .withResolverStyle(ResolverStyle.STRICT)
    private val durationPattern = Regex("""^(\d{1,4}) minutes?$""")
    private val spaces = Regex("\\s+")
    private val registrationLabels = setOf("register for an exam date now", "register for exam date now",
        "register for an exam date", "register for exam date", "prihlásiť sa na termín", "prihlásiť sa na termín ihneď")
    private val cancelLabels = setOf("unregister from an exam date now", "unregister from an exam date",
        "odhlásiť sa z termínu ihneď", "odhlásiť sa z termínu")

    fun actionRefusal(html: String): UisExamRefusal? {
        val document = Jsoup.parse(html)
        val errors = document.select("#error, .error, .chyba, .alert-danger, .message-error")
        val feedback = (errors + document.select("[role=alert]")).map { normalizedLabel(it.text()) }
        for (message in feedback) {
            when {
                listOf("capacity", "no free places", "is full", "kapacit", "obsadený").any(message::contains) ->
                    return UisExamRefusal.FULL
                listOf("deadline", "registration is closed", "registration has ended", "after the deadline",
                    "po termíne", "už nie je možné", "prihlasovanie bolo ukončené").any(message::contains) ->
                    return UisExamRefusal.WINDOW_CLOSED
                listOf("not eligible", "not entitled", "prerequisite", "nemáte nárok", "nespĺňate", "podmienk")
                    .any(message::contains) -> return UisExamRefusal.NOT_ELIGIBLE
            }
        }
        return UisExamRefusal.REFUSED.takeIf { errors.any { it.text().isNotBlank() } }
    }

    private fun normalizedLabel(label: String) = label.replace(spaces, " ").trim().lowercase(Locale.ROOT)

    fun list(html: String, page: HttpUrl, study: String, period: String, today: LocalDate): List<Sitting> {
        val doc = Jsoup.parse(html, page.toString())
        val filters = requireNotNull(doc.selectFirst("form:has(select[name=filtr_predmet])"))
        require(filters.selectFirst("input[name=studium]")?.attr("value") == study)
        require(filters.selectFirst("input[name=obdobi]")?.attr("value") == period)
        require(filters.selectFirst("select[name=filtr_predmet] option[selected]")?.attr("value").orEmpty() in setOf("", "0"))
        val registered = rows(requireNotNull(doc.selectFirst("#table_1")), page, study, period, "Log out")
        val offered = rows(requireNotNull(doc.selectFirst("#table_2")), page, study, period, "Register") +
            rows(requireNotNull(doc.selectFirst("#table_3")), page, study, period, "Actions")
        require((registered + offered).map { it.term.id }.distinct().size == registered.size + offered.size)
        return (registered + offered.map { candidate ->
            val term = candidate.term
            val blocked = registered.any {
                it.term.canCancel && it.term.courseCode.equals(term.courseCode, ignoreCase = true) &&
                    it.term.kind.equals(term.kind, ignoreCase = true) && !it.term.start.toLocalDate().isBefore(today)
            }
            candidate.copy(term = term.copy(
                canRegister = term.canRegister && !blocked,
                conflictsWithRegistration = blocked,
            ))
        }).sortedBy { it.term.start }
    }

    private fun rows(table: Element, page: HttpUrl, study: String, period: String, actionHeader: String): List<Sitting> {
        val enrolled = actionHeader == "Log out"
        val headers = table.select("thead th").map { it.text() }
        val codeColumn = headers.indexOf("Code")
        val subjectColumn = headers.indexOf("Course")
        val dateColumn = headers.indexOf("Date of exam sitting")
        val roomColumn = headers.indexOf("Where")
        val kindColumn = headers.indexOf("Type (form)")
        val occupancyColumn = headers.indexOf("Registered")
        val windowColumn = headers.indexOfFirst { it.startsWith("Registration from") }
        val actionColumn = headers.indexOf(actionHeader)
        require(listOf(codeColumn, subjectColumn, dateColumn, roomColumn, kindColumn, occupancyColumn, windowColumn, actionColumn).all { it >= 0 })
        return table.select("tbody > tr").mapNotNull { row ->
            val cells = row.children()
            if (cells.size == 1 && cells[0].text() == "No suitable data found.") return@mapNotNull null
            require(cells.size == headers.size)
            val courseCode = cells[codeColumn].text()
            require(courseCode.matches(Regex("[A-Za-z0-9_.-]{2,32}")))
            val subject = cells[subjectColumn].select("a[href]").mapNotNull { link ->
                page.resolve(link.attr("href"))?.takeIf { sameOrigin(page, it) && it.encodedPath == "/auth/katalog/syllabus.pl" }
                    ?.let { query(it)["predmet"] }?.takeIf(id::matches)
            }.distinct().single()
            val details = row.select("a[href]").mapNotNull { link ->
                page.resolve(link.attr("href"))?.takeIf {
                    sameOrigin(page, it) && it.encodedPath == UIS_EXAM_DETAILS &&
                        query(it).let { args -> args["studium"] == study && args["obdobi"] == period && args["termin"]?.matches(id) == true }
                }
            }.distinct().single()
            val termId = query(details).getValue("termin")
            val actionLinks = cells[actionColumn].select("a[href]")
            fun exactAction(path: String, key: String, title: (String) -> Boolean): HttpUrl? =
                actionLinks.mapNotNull { link ->
                    val label = normalizedLabel(link.attr("title")
                        .ifBlank { link.selectFirst("[title]")?.attr("title").orEmpty() }.ifBlank { link.text() })
                    if (!title(label)) return@mapNotNull null
                    page.resolve(link.attr("href"))?.takeIf {
                        sameOrigin(page, it) && it.encodedPath == path &&
                            actionQuery(it) == mapOf("studium" to study, "obdobi" to period, "termin" to termId, key to "1")
                    }
                }.singleOrNull()
            val register = if (enrolled) null else exactAction(UIS_EXAM_LIST, "prihlasit_ihned", registrationLabels::contains)
            val cancel = if (enrolled) exactAction(UIS_EXAM_LIST, "odhlasit_ihned", cancelLabels::contains) else null
            val registrationForm = if (enrolled) null else actionLinks.mapNotNull { link ->
                val label = normalizedLabel(link.attr("title")
                    .ifBlank { link.selectFirst("[title]")?.attr("title").orEmpty() }.ifBlank { link.text() })
                if (label.removePrefix("go to application ") !in registrationLabels) return@mapNotNull null
                page.resolve(link.attr("href"))?.takeIf {
                    sameOrigin(page, it) && it.encodedPath == UIS_EXAM_APPLICATION &&
                        actionQuery(it) == mapOf("studium" to study, "obdobi" to period, "termin" to termId)
                }
            }.singleOrNull()
            val starts = timestamps(cells[dateColumn].text()).single()
            val kind = cells[kindColumn].ownText().trim().ifEmpty { cells[kindColumn].text().substringBefore('(').trim() }
            require(kind.isNotBlank())
            val form = cells[kindColumn].text().substringAfter('(', "").substringBefore(')').ifBlank { null }
            Sitting(UisExamTerm(
                id = termId, sourceCourseId = "uis:$study:$subject", courseCode = courseCode, periodId = period, startsAt = starts.toString(),
                durationMinutes = null, room = cells[roomColumn].text().ifBlank { null }, kind = kind, form = form,
                places = cells[occupancyColumn].text().ifBlank { null },
                opensAt = timestamps(cells[windowColumn].text()).firstOrNull()?.toString(),
                registered = enrolled, canRegister = register != null || registrationForm != null, canCancel = cancel != null,
            ), details, register, cancel, registrationForm)
        }
    }

    fun duration(html: String): Int? = Jsoup.parse(html).select("tr").firstNotNullOfOrNull { row ->
        val cells = row.children()
        if (cells.size != 2 || cells[0].text() != "Duration of event:") return@firstNotNullOfOrNull null
        durationPattern.matchEntire(cells[1].text())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..1440 }
    }

    fun registrationSubmission(html: String, page: HttpUrl, sitting: Sitting): Submission? {
        val identity = query(sitting.details).filterKeys { it in setOf("studium", "obdobi", "termin") }
        if (page.encodedPath != UIS_EXAM_APPLICATION || query(page).filterKeys { it in identity } != identity) return null
        return Jsoup.parse(html, page.toString()).select("form[method=post]").mapNotNull { form ->
            val action = page.resolve(form.attr("action")) ?: return@mapNotNull null
            if (!sameOrigin(page, action) || action.encodedPath != UIS_EXAM_APPLICATION || action.query != null) return@mapNotNull null
            val submit = form.select("input[type=submit][name=prihlasit],button[type=submit][name=prihlasit]")
                .singleOrNull()?.takeUnless { it.hasAttr("disabled") } ?: return@mapNotNull null
            val label = if (submit.tagName() == "button") submit.text() else submit.attr("value")
            if (normalizedLabel(label) !in registrationLabels) return@mapNotNull null
            val fields = form.select("input[type=hidden][name]:not([disabled])").map { it.attr("name") to it.attr("value") }
            val values = fields.toMap()
            if (values.size != fields.size || values.filterKeys { it in identity } != identity ||
                values.keys.any { it !in identity && it != "lang" }) return@mapNotNull null
            Submission(action, fields + ("prihlasit" to submit.attr("value")))
        }.singleOrNull()
    }

    private fun timestamps(text: String): List<LocalDateTime> = timestampPattern.findAll(text).map {
        val (date, time) = it.destructured
        LocalDateTime.parse("$date $time", timestampFormat)
    }.toList()

    private fun query(url: HttpUrl): Map<String, String> =
        url.encodedQuery.orEmpty().split(';', '&').mapNotNull {
            val parts = it.split('=', limit = 2)
            if (parts.size == 2) parts[0] to parts[1] else null
        }.let { pairs -> pairs.toMap().takeIf { it.size == pairs.size }.orEmpty() }

    private fun actionQuery(url: HttpUrl) = query(url).let { values ->
        if (values["lang"] in setOf("en", "sk")) values - "lang" else values
    }

    private fun sameOrigin(a: HttpUrl, b: HttpUrl) =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port && b.username.isEmpty() && b.password.isEmpty()
}
