package com.kpyruy.takt.core.data.uis

import android.os.Build
import android.os.Trace
import java.io.IOException
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.io.InterruptedIOException
import javax.net.ssl.SSLException
import kotlinx.serialization.SerializationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Call
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.LocalDate
import com.kpyruy.takt.core.model.SemesterPeriod
import com.kpyruy.takt.core.data.TeachingAuthenticationRequired
import com.kpyruy.takt.core.data.UisExamRegistrationOutcome.*
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UisExamUpdate
import java.time.ZoneId

/** Blocking, single-session client. Used only on Dispatchers.IO; never logs request data. */
internal class UisClient(private val origin: HttpUrl = "https://is.stuba.sk/".toHttpUrl()) {
    var failure: UisFailure? = null
        private set
    private var stage = UisStage.LOGIN_FORM
    private val closed = AtomicBoolean(false)
    private val activeCall = AtomicReference<Call?>(null)
    private var operationCancellation: AtomicBoolean? = null
    private val cookies = mutableListOf<Cookie>()
    private var challenge: LoginForm? = null
    private var primaryStudyContext: Pair<String, String>? = null
    private var teachingPlan: UisStudyPlan? = null
    private var documentFolders: Pair<Set<String>, List<UisDocumentsParser.Folder>>? = null
    private val teachingSyllabi = linkedMapOf<Pair<String, String>, Map<String, String>>()
    private val documentReadLinks = linkedMapOf<String, HttpUrl>()
    private object ExamWrite

    private val http = OkHttpClient.Builder()
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            if (request.tag(ExamWrite::class.java) == null || response.code != 503) return@addNetworkInterceptor response
            // OkHttp can retry a 503 with Retry-After: 0 even when connection retries are disabled.
            response.newBuilder().removeHeader("Retry-After").build()
        }
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(false)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, incoming: List<Cookie>) {
                incoming.forEach { cookie ->
                    cookies.removeAll { it.name == cookie.name && it.path == cookie.path && it.domain == cookie.domain }
                    cookies.add(cookie)
                }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.filter {
                it.expiresAt > System.currentTimeMillis() && it.matches(url)
            }
        }).build()

    fun login(login: String, password: String): UisResult = safely {
        stage = UisStage.LOGIN_FORM
        cookies.clear(); challenge = null; primaryStudyContext = null; teachingPlan = null; teachingSyllabi.clear(); documentFolders = null; documentReadLinks.clear()
        val page = exchange(origin.resolve("system/login.pl?lang=sk")!!)
        val form = form(page) ?: throw ProtocolFailure(UisFailureReason.LOGIN_FORM_MISSING)
        form.fields["credential_0"] = login
        form.fields["credential_1"] = password
        // UIS's own login page performs this preflight before submitting the form.
        stage = UisStage.PREFLIGHT
        val preflight = exchange(origin.resolve("system/ajax_handler.pl")!!,
            mapOf("login" to login, "password" to password, "lang" to "sk"))
        val json = Json.parseToJsonElement(preflight.html).jsonObject
        if (json["error"]?.jsonPrimitive?.content?.let { it != "false" && it != "null" && it.isNotEmpty() } == true)
            return@safely rejectCredentials()
        when (json["need2FA"]?.jsonPrimitive?.content) {
            "true" -> {
                form.fields["auth_id_hidden"] = json["authID"]?.jsonPrimitive?.content ?: "0"
                form.fields["auth_2fa_type"] = json["type"]?.jsonPrimitive?.content
                    ?: throw ProtocolFailure(UisFailureReason.SECOND_FACTOR_CONFIGURATION)
                challenge = form
                UisResult.SECOND_FACTOR
            }
            "false" -> { stage = UisStage.SIGN_IN; classify(exchange(form.url, form.fields)) }
            else -> throw ProtocolFailure(UisFailureReason.RESPONSE_FORMAT)
        }
    }

    fun submitCode(code: String): UisResult = safely {
        stage = UisStage.SECOND_FACTOR
        val pending = challenge ?: return@safely UisResult.EXPIRED
        pending.fields["credential_k"] = code.trim().replace(" ", "")
        classify(exchange(pending.url, pending.fields))
    }

    fun sessionCookie(): String? {
        val target = origin.resolve("auth/")!!
        return cookies.singleOrNull { it.name == "UISAuth" && it.expiresAt > System.currentTimeMillis() &&
            it.matches(target) }?.toString()
    }

    fun resumeSession(saved: String): UisResult {
        val target = origin.resolve("auth/")!!
        val cookie = Cookie.parse(target, saved) ?: return UisResult.EXPIRED
        if (cookie.name != "UISAuth" || !cookie.matches(target) || cookie.expiresAt <= System.currentTimeMillis()) {
            return UisResult.EXPIRED
        }
        cookies.add(cookie)
        return checkSession()
    }

    fun checkSession(): UisResult = safely {
        stage = UisStage.SESSION_CHECK
        val page = exchange(origin.resolve("auth/?lang=sk")!!)
        if (isAuthenticated(page)) UisResult.CONNECTED else {
            cookies.clear(); challenge = null
            UisResult.EXPIRED
        }
    }

    fun readStudyPlan(includeSlovakNames: Boolean = true): UisStudyPlan {
        val target = primaryStudyContext?.let { (id, period) -> "auth/studijni/studijni_povinnosti.pl?studium=$id;obdobi=$period;lang=en" } ?: "auth/studijni/studijni_povinnosti.pl?lang=en"
        val page = exchange(origin.resolve(target)!!)
        if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        val english = UisStudyPlanParser.parse(page.html)
        primaryStudyContext = english.studyId to english.periodId
        teachingPlan = english
        if (!includeSlovakNames) return english
        val slovakPage = exchange(origin.resolve("auth/studijni/studijni_povinnosti.pl?studium=${english.studyId};obdobi=${english.periodId};lang=sk")!!)
        check(isAuthenticated(slovakPage)) { "UIS session expired while reading Slovak course names" }
        val slovak = UisStudyPlanParser.slovakTitles(slovakPage.html)
        return english.copy(courses = english.courses.map { course ->
            course.copy(titleSk = slovak[course.code])
        })
    }

    /** All requests are read-only and scoped explicitly; archive browsing cannot select the live import. */
    fun readStudentHubOverview(): com.kpyruy.takt.core.model.StudentHubSnapshot {
        val page = exchange(origin.resolve("auth/student/moje_studium.pl?lang=en")!!)
        if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        val portal = UisStudentParser.portal(page.html)
        // Visiting another portal context must not replace the study already used by live imports.
        val currentId = primaryStudyContext?.first?.takeIf { id -> portal.studies.any { it.id == id } }
            ?: portal.currentStudyId
        val overview = portal.copy(currentStudyId = currentId, viewedStudyId = currentId)
        var personId: String? = null
        val studies = overview.studies.map { study ->
            val details = exchange(origin.resolve("auth/student/studium.pl?studium=${study.id};lang=en")!!)
            if (!isAuthenticated(details)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
            val (enriched, id) = UisStudentParser.studyDetails(details.html, study)
            if (study.id == overview.currentStudyId) personId = id
            val slovakDetails = exchange(origin.resolve("auth/student/studium.pl?studium=${study.id};lang=sk")!!)
            if (!isAuthenticated(slovakDetails)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
            val planSemester = teachingPlan?.takeIf { it.studyId == study.id && it.periodId == study.periodId }?.currentSemester
            enriched.copy(titleSk = UisStudentParser.programmeTitle(slovakDetails.html),
                currentSemester = planSemester ?: enriched.currentSemester)
        }
        studies.firstOrNull { it.id == overview.currentStudyId }?.let { current ->
            current.periodId?.let { primaryStudyContext = current.id to it }
        }
        return overview.copy(studies=studies, identity=overview.identity?.copy(personId=personId,studentNumber=personId))
    }

    fun readStudentStudy(study: com.kpyruy.takt.core.model.StudentStudy): com.kpyruy.takt.core.model.StudentStudy {
        require(study.id.matches(Regex("[1-9][0-9]*")))
        val period = requireNotNull(study.periodId) { "UIS study period missing" }
        require(period.matches(Regex("[1-9][0-9]*")))
        val target = origin.resolve("auth/studijni/studijni_povinnosti.pl?studium=${study.id};obdobi=$period;lang=en")!!
        val planPage = exchange(target)
        if (!isAuthenticated(planPage)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        val plan = UisStudyPlanParser.parse(planPage.html)
        require(plan.studyId == study.id) { "UIS returned a different study" }
        val slovakPage = exchange(origin.resolve("auth/studijni/studijni_povinnosti.pl?studium=${study.id};obdobi=${plan.periodId};lang=sk")!!)
        if (!isAuthenticated(slovakPage)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        val slovakTitles = UisStudyPlanParser.slovakTitles(slovakPage.html)
        val results = readStudyResults(study.id,plan.periodId).official
        val courses = plan.courses.map { c ->
            val r=results[c.code]
            val cached=study.courses.firstOrNull { it.id=="uis:${study.id}:${c.subjectId}" }
            com.kpyruy.takt.core.model.Course("uis:${study.id}:${c.subjectId}",c.code,c.title,c.credits,c.semester,c.status,
                c.requirementType,c.syllabusUrl,c.gradingType,titleEn=c.title,titleSk=slovakTitles[c.code]?:cached?.titleSk,officialGrade=if(r?.gradeState==UisResultFieldState.CONFIRMED)r.grade else cached?.officialGrade,fulfilledOn=if(r?.fulfilledOnState==UisResultFieldState.CONFIRMED)r.fulfilledOn else cached?.fulfilledOn)
        }
        val feesPage = exchange(origin.resolve("auth/student/financovani.pl?studium=${study.id};obdobi=${plan.periodId};lang=en")!!)
        if (!isAuthenticated(feesPage)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        val fees=UisStudentParser.fees(feesPage.html,study.id)
        var scholarshipsPage=exchange(origin.resolve("auth/student/vypl_stip_student.pl?studium=${study.id};obdobi=${plan.periodId};lang=en")!!)
        if (!isAuthenticated(scholarshipsPage)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        val document=Jsoup.parse(scholarshipsPage.html,scholarshipsPage.url.toString())
        // Some accounts require submitting the date-range form. Preserve duplicate hidden fields.
        val range=document.select("form").firstOrNull { it.selectFirst("select[name=od_mesic]")!=null }
        if(range!=null) {
            val fields=range.select("input[name],select[name]").filter { !it.hasAttr("disabled") }.mapNotNull { element ->
                val name=element.attr("name")
                if(element.tagName()=="select") name to (element.selectFirst("option[selected]")?:element.selectFirst("option"))!!.attr("value")
                else if(element.attr("type")=="hidden"||name=="zobraz") name to element.attr("value") else null
            }.toMutableList()
            // Include every period returned by UIS for the chosen study, with a complete year window.
            fields.removeAll { it.first in setOf("od_mesic","od_rok","do_mesic","do_rok","lang") }
            val now=LocalDate.now()
            val firstYear=range.select("select[name=od_rok] option[value]").mapNotNull { it.attr("value").toIntOrNull() }.minOrNull()?:now.year
            val lastYear=range.select("select[name=do_rok] option[value]").mapNotNull { it.attr("value").toIntOrNull() }.maxOrNull()?:now.year
            fields.addAll(listOf("od_mesic" to "1","od_rok" to firstYear.toString(),"do_mesic" to "12","do_rok" to lastYear.toString(),"lang" to "en"))
            val url=scholarshipsPage.url.resolve(range.attr("action"))?:error("UIS scholarship form missing")
            require(url.encodedPath=="/auth/student/vypl_stip_student.pl")
            scholarshipsPage=exchange(url,referer=scholarshipsPage.url,repeatedFields=fields)
            if (!isAuthenticated(scholarshipsPage)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        }
        val scholarships=UisStudentParser.scholarships(scholarshipsPage.html,study.id)
        return study.copy(courses=courses,earnedCredits=study.earnedCredits?:plan.earnedCredits,
            requiredCredits=study.requiredCredits?:plan.requiredCredits,currentSemester=plan.currentSemester?:study.currentSemester,
            fees=fees,scholarships=scholarships,feesLoaded=true,scholarshipsLoaded=true,updatedAtEpochMillis=System.currentTimeMillis(),periodId=plan.periodId)
    }

    fun readExamTerms(): List<UisExamTerm> = readExamList().map { it.term }

    fun readExamDuration(term: UisExamTerm): Int? {
        val study = term.sourceCourseId.split(':').getOrNull(1).orEmpty()
        require(listOf(study, term.periodId, term.id).all(UisExamParser::validId))
        val details = origin.resolve("$UIS_EXAM_DETAILS?termin=${term.id};studium=$study;obdobi=${term.periodId};lang=en")!!
        val page = exchange(details, destinationAllowed = {
            it == details || it.encodedPath in setOf("/system/login.pl", "/auth/system/login.pl")
        })
        if (!isAuthenticated(page)) throw TeachingAuthenticationRequired()
        return UisExamParser.duration(page.html)
    }

    fun setExamRegistration(selected: UisExamTerm, register: Boolean, beforeWrite: () -> Unit = {}): UisExamUpdate {
        fun matchesSelected(term: UisExamTerm): Boolean =
            term.sameSittingAs(selected) && term.courseCode == selected.courseCode

        val sittings = readExamList()
        val terms = sittings.map { it.term }
        val target = sittings.singleOrNull { matchesSelected(it.term) }
            ?: return UisExamUpdate(terms, TERM_CHANGED)
        if (target.term.registered == register) return UisExamUpdate(terms, CONFIRMED)
        val allowed = if (register) target.term.canRegister else target.term.canCancel
        if (!allowed) return UisExamUpdate(terms, ACTION_UNAVAILABLE)

        val link = if (register) target.register else target.cancel
        val refusal = if (link != null) {
            beforeWrite()
            submitExamAction(link)
        } else {
            val form = target.registrationForm ?: return UisExamUpdate(terms, ACTION_UNAVAILABLE)
            val page = exchange(form)
            if (!isAuthenticated(page)) throw TeachingAuthenticationRequired()
            val submission = UisExamParser.registrationSubmission(page.html, page.url, target)
                ?: return UisExamUpdate(terms, ACTION_UNAVAILABLE, refusal = UisExamParser.actionRefusal(page.html))
            beforeWrite()
            submitExamAction(submission.url, page.url, submission.fields)
        }
        val updated = readExamTerms()
        val readBack = updated.firstOrNull { it.id == selected.id }
        val confirmed = if (readBack == null) !register else matchesSelected(readBack) && readBack.registered == register
        return UisExamUpdate(updated, if (confirmed) CONFIRMED else NOT_CONFIRMED,
            refusal = refusal.takeUnless { confirmed })
    }

    private fun submitExamAction(url: HttpUrl, referer: HttpUrl? = null, fields: List<Pair<String, String>>? = null):
        com.kpyruy.takt.core.data.UisExamRefusal? =
        try {
            val response = exchange(url, referer = referer, repeatedFields = fields, examWrite = true, destinationAllowed = { next ->
                next.encodedPath in setOf(UIS_EXAM_LIST, UIS_EXAM_APPLICATION) &&
                    next.encodedQuery.orEmpty().split(';', '&').all { part ->
                        part.isEmpty() || part.substringBefore('=') in setOf("studium", "obdobi", "termin", "zalozka", "lang")
                    }
            })
            UisExamParser.actionRefusal(response.html)
        } catch (failure: Exception) {
            // UIS may have received the request. Read it back before reporting the result.
            if (failure !is IOException && failure !is HttpFailure && failure !is ProtocolFailure) throw failure
            null
        }

    private fun readExamList(): List<UisExamParser.Sitting> {
        val (study, period) = primaryStudyContext ?: readStudyPlan(includeSlovakNames = false).let { it.studyId to it.periodId }
        val url = origin.resolve("$UIS_EXAM_LIST?studium=$study;obdobi=$period;zalozka=1;lang=en")!!
        val page = exchange(url)
        if (!isAuthenticated(page)) throw TeachingAuthenticationRequired()
        require(page.url.encodedPath == UIS_EXAM_LIST)
        return UisExamParser.list(page.html, page.url, study, period, LocalDate.now(ZoneId.of("Europe/Bratislava")))
    }

    fun readStudyResults(studyId: String, periodId: String): UisStudyResults {
        require(studyId.all(Char::isDigit) && periodId.all(Char::isDigit))
        val page = exchange(origin.resolve(
            "auth/student/pruchod_studiem.pl?studium=$studyId;obdobi=$periodId;vyber=podrobne_vybrane_obdobi;lang=en")!!)
        if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        rememberTeachingSyllabi(studyId, periodId, page.html)
        return UisStudyResultsParser.parseReport(page.html)
    }

    fun readCourseTeachers(
        subjectId: String,
        code: String? = null,
        studyIdHint: String? = null,
        refresh: Boolean = false,
    ): List<com.kpyruy.takt.core.model.CourseTeacher> {
        require(UisTeachingLinks.validId(subjectId))
        var plan = teachingPlan
        // A fresh session needs the selected study and period, not all Slovak course names.
        if ((code != null || plan != null) && (plan == null || refresh)) {
            val selected = exchange(origin.resolve("auth/studijni/studijni_povinnosti.pl?lang=en")!!)
            if (!isAuthenticated(selected)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
            plan = UisStudyPlanParser.parse(selected.html)
            teachingPlan = plan
        }
        val courseCode = (code ?: plan?.courses?.firstOrNull { it.subjectId == subjectId }?.code)
            ?.uppercase(java.util.Locale.ROOT)
        var currentSubject = subjectId
        if (plan != null && courseCode != null && (studyIdHint == null || studyIdHint == plan.studyId)) {
            val key = plan.studyId to plan.periodId
            if (refresh || key !in teachingSyllabi) {
                val progress = exchange(origin.resolve("auth/student/pruchod_studiem.pl?studium=${plan.studyId};obdobi=${plan.periodId};vyber=podrobne_vybrane_obdobi;lang=en")!!)
                if (!isAuthenticated(progress)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
                rememberTeachingSyllabi(plan.studyId, plan.periodId, progress.html)
            }
            // Courses absent from the selected period retain their explicit stored syllabus.
            currentSubject = teachingSyllabi[key]?.get(courseCode) ?: subjectId
        }
        val page = exchange(origin.resolve("auth/katalog/syllabus.pl?predmet=$currentSubject;lang=en")!!)
        if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        return UisTeachingParser.teachers(page.html)
    }

    // Keep the three-argument JVM entry point for existing callers and reflection users.
    fun readCourseDocuments(code: String, activeCourseCodes: Set<String>, refresh: Boolean = false): com.kpyruy.takt.core.model.CourseDocumentListing =
        readCourseDocuments(code, activeCourseCodes, refresh, emptyList())

    fun readCourseDocuments(code: String, activeCourseCodes: Set<String>, refresh: Boolean,
        knownFolders: List<com.kpyruy.takt.core.model.CourseDocumentFolder>): com.kpyruy.takt.core.model.CourseDocumentListing {
        if (code !in activeCourseCodes) return com.kpyruy.takt.core.model.CourseDocumentListing(emptyList(), false)
        val documentBase = origin.resolve("auth/dok_server/")!!
        fun discover(): List<UisDocumentsParser.Folder> {
            val page = exchange(documentBase.resolve("?lang=en")!!, destinationAllowed = { next ->
                next.encodedPath in setOf("/auth/dok_server/", "/auth/dok_server/index.pl", "/system/login.pl", "/auth/system/login.pl")
            })
            if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
            val roots = UisDocumentsParser.courseFolders(page.html, activeCourseCodes, documentBase)
            documentFolders = activeCourseCodes.toSet() to roots
            return roots.filter { it.code == code }
        }
        fun traverse(matching: List<UisDocumentsParser.Folder>, validateHints: Boolean): com.kpyruy.takt.core.model.CourseDocumentListing {
            val queue = java.util.ArrayDeque<Pair<UisDocumentsParser.Folder, HttpUrl>>()
            var truncated = matching.size > 16
            fun enqueue(folder: UisDocumentsParser.Folder, url: HttpUrl) {
                if (queue.size >= 128) truncated = true else queue.add(folder to url)
            }
            matching.take(16).forEach { enqueue(it, documentBase.resolve("slozka.pl?ds=1;id=${it.id};lang=en")!!) }
            val rootIds = matching.map { it.id }.toSet()
            val validatedRoots = mutableSetOf<String>()
            val visited = mutableSetOf<String>()
            val files = linkedMapOf<String, com.kpyruy.takt.core.model.CourseDocumentFile>()
            var pageCount = 0
            while (queue.isNotEmpty() && pageCount < 40 && files.size < 512) {
                val (folder, url) = queue.removeFirst()
                if (!visited.add(url.toString())) continue
                pageCount++
                val page = exchange(url, destinationAllowed = { next ->
                    if (next.encodedPath in setOf("/system/login.pl", "/auth/system/login.pl")) true
                    else UisDocumentsParser.link(next.toString(), documentBase)?.let { it.id == folder.id && it.documentId == null } == true
                })
                if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
                val parsed = UisDocumentsParser.folder(page.html, folder, documentBase)
                parsed.readLinks.forEach { (id, link) ->
                    documentReadLinks["${folder.id}:$id"] = link
                    while (documentReadLinks.size > 512) documentReadLinks.remove(documentReadLinks.keys.first())
                }
                // Empty recognized tables are real empty folders, while a UIS error page is stale metadata.
                if (!parsed.recognized && parsed.pages.isEmpty()) {
                    if (validateHints && folder.id in rootIds && validatedRoots.add(folder.id)) throw StaleDocumentFolder()
                    throw ProtocolFailure(UisFailureReason.RESPONSE_FORMAT)
                }
                parsed.files.forEach { if (files.size < 512) files["${it.folderId}:${it.documentId}"] = it else truncated = true }
                parsed.subfolders.forEach { child ->
                    if (child.path.count { it == '/' } >= 12) truncated = true
                    else enqueue(child, documentBase.resolve("slozka.pl?ds=1;id=${child.id};lang=en")!!)
                }
                parsed.pages.forEach { enqueue(folder, it) }
            }
            truncated = truncated || queue.isNotEmpty()
            return com.kpyruy.takt.core.model.CourseDocumentListing(files.values.toList(), matching.isNotEmpty(),
                matching.singleOrNull()?.let { "https://is.stuba.sk/auth/dok_server/slozka.pl?ds=1;id=${it.id};lang=en" }, truncated,
                matching.map { com.kpyruy.takt.core.model.CourseDocumentFolder(it.id, it.label, it.path) })
        }
        // Refresh always fetches current folder contents; it does not discard a useful discovered address.
        val hints = if (knownFolders.isNotEmpty()) knownFolders.distinctBy { it.id }.map {
            UisDocumentsParser.Folder(it.id, it.label, it.path, code)
        } else documentFolders?.takeIf { it.first == activeCourseCodes }?.second?.filter { it.code == code }
        if (!hints.isNullOrEmpty()) {
            try { return traverse(hints, validateHints = true) }
            catch (_: StaleDocumentFolder) { /* Rescan only stale folder metadata. */ }
            catch (failure: HttpFailure) { if (failure.status !in setOf(404, 410)) throw failure }
            catch (failure: ProtocolFailure) { if (failure.reason != UisFailureReason.UNSAFE_DESTINATION) throw failure }
            documentFolders = null
        } else if (!refresh && hints != null) {
            return traverse(emptyList(), validateHints = false)
        }
        return traverse(discover(), validateHints = false)
    }

    /** Copies a single deliberately selected attachment without retaining its bytes in memory. */
    fun readCourseDocumentDetails(document: com.kpyruy.takt.core.model.CourseDocumentFile): com.kpyruy.takt.core.model.CourseDocumentFile {
        val base = origin.resolve("auth/dok_server/")!!
        val url = documentReadLinks["${document.folderId}:${document.documentId}"]
            ?: base.resolve("dokumenty_cteni.pl?id=${document.folderId};dok=${document.documentId};on=0;lang=en")!!
        val page = exchange(url, destinationAllowed = { next ->
            next.encodedPath in setOf("/system/login.pl", "/auth/system/login.pl") ||
                UisDocumentsParser.readLink(next.toString(), document.folderId, document.documentId, base) != null
        })
        if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        return UisDocumentsParser.documentDetails(page.html, document)
    }

    fun downloadCourseDocument(document: com.kpyruy.takt.core.model.CourseDocumentFile, output: java.io.OutputStream): com.kpyruy.takt.core.model.DownloadedCourseDocument =
        downloadCourseDocument(document, output, AtomicBoolean(false))

    fun downloadCourseDocument(document: com.kpyruy.takt.core.model.CourseDocumentFile, output: java.io.OutputStream, cancelled: AtomicBoolean): com.kpyruy.takt.core.model.DownloadedCourseDocument {
        fun checkTransferActive() {
            checkRequestActive()
            if (cancelled.get() || closed.get() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("Download cancelled")
        }
        checkTransferActive()
        val base = origin.resolve("auth/dok_server/")!!
        var url = base.resolve("slozka.pl?id=${document.folderId};download=${document.documentId}")!!
        if (cookies.none { it.name == "UISAuth" && it.expiresAt > System.currentTimeMillis() && it.matches(url) })
            throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        repeat(6) {
            checkTransferActive()
            val call = http.newCall(Request.Builder().url(url).header("Cache-Control", "no-store").build())
            activeCall.set(call)
            if (cancelled.get() || closed.get()) call.cancel()
            checkTransferActive()
            call.measureResponse("documentDownload") { response ->
                if (response.code in listOf(301, 302, 303, 307, 308)) {
                    val next = url.resolve(response.header("Location") ?: error("Missing redirect")) ?: error("Invalid redirect")
                    if (sameOrigin(next) && next.encodedPath in setOf("/system/login.pl", "/auth/system/login.pl"))
                        throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
                    val link = UisDocumentsParser.link(next.toString(), base)
                    require(link?.id == document.folderId && link.documentId == document.documentId) { "Unsafe document redirect" }
                    url = next
                } else {
                    if (response.code in listOf(401, 403)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
                    if (!response.isSuccessful) throw HttpFailure(response.code)
                    val body = response.body ?: error("Missing attachment")
                    val type = body.contentType()?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream"
                    val source = body.source()
                    source.request(512)
                    val prefix = source.buffer.clone().readByteArray(minOf(512L, source.buffer.size))
                        .toString(Charsets.ISO_8859_1).trimStart().lowercase(java.util.Locale.ROOT)
                    if (type in setOf("text/html", "application/xhtml+xml") || prefix.startsWith("<!doctype html") ||
                        prefix.startsWith("<html") || prefix.startsWith("<form") || prefix.contains("name=credential_1"))
                        throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
                    require(type.startsWith("application/") || type.startsWith("image/") || type.startsWith("audio/") ||
                        type.startsWith("video/") || type in setOf("text/plain", "text/csv")) { "Unexpected attachment content type" }
                    if (document.mimeType == "application/pdf" || type == "application/pdf")
                        require(prefix.startsWith("%pdf-")) { "Invalid PDF attachment" }
                    val limit = 50L * 1024 * 1024
                    require(body.contentLength() <= limit) { "Document exceeds 50 MiB" }
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        checkTransferActive()
                        val count = source.read(buffer)
                        if (count == -1) break
                        total += count
                        require(total <= limit) { "Document exceeds 50 MiB" }
                        checkTransferActive()
                        output.write(buffer, 0, count)
                    }
                    val mime = if (type == "application/octet-stream") document.mimeType else type
                    val fallback = document.fileName ?: document.title.let { title ->
                        val ext = UisDocumentsParser.extension(mime)
                        if (title.lowercase(java.util.Locale.ROOT).endsWith(ext)) title else title + ext
                    }
                    val filename = attachmentFilename(response.header("Content-Disposition")) ?: safeAttachmentName(fallback)
                    return com.kpyruy.takt.core.model.DownloadedCourseDocument(filename, mime, total)
                }
            }
        }
        error("Too many document redirects")
    }

    private fun attachmentFilename(disposition: String?): String? {
        if (disposition == null) return null
        val utf8 = Regex("""(?:^|;)\s*filename\*\s*=\s*UTF-8''([^;]+)""", RegexOption.IGNORE_CASE)
            .find(disposition)?.groupValues?.get(1)?.trim()?.trim('"')
        val plain = Regex("""(?:^|;)\s*filename\s*=\s*(?:"([^"]*)"|([^;]*))""", RegexOption.IGNORE_CASE)
            .find(disposition)?.let { it.groupValues[1].ifBlank { it.groupValues[2].trim() } }
        val decoded = utf8?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
            ?: plain ?: return null
        return decoded.takeIf { it.isNotBlank() }?.let(::safeAttachmentName)
    }

    private fun safeAttachmentName(name: String): String = name.substringAfterLast('/').substringAfterLast('\\')
        .filter { it >= ' ' && it != '\u007f' }.trim().take(180).takeIf { it.isNotBlank() && it !in setOf(".", "..") } ?: "document"

    private fun rememberTeachingSyllabi(studyId: String, periodId: String, html: String) {
        teachingSyllabi[studyId to periodId] = UisTeachingParser.progressSyllabi(html)
        while (teachingSyllabi.size > 4) teachingSyllabi.remove(teachingSyllabi.keys.first())
    }

    fun readTeacherProfile(personId: String, language: com.kpyruy.takt.core.model.AppLanguage): com.kpyruy.takt.core.model.TeacherProfile {
        require(UisTeachingLinks.validId(personId))
        val lang = if (language == com.kpyruy.takt.core.model.AppLanguage.SLOVAK) "sk" else "en"
        val page = exchange(origin.resolve("auth/lide/clovek.pl?id=$personId;zalozka=1;lang=$lang")!!)
        if (!isAuthenticated(page)) throw com.kpyruy.takt.core.data.TeachingAuthenticationRequired()
        return UisTeachingParser.profile(page.html, personId)
    }

    fun readTeacherPhoto(personId: String): ByteArray? {
        require(UisTeachingLinks.validId(personId))
        if (closed.get()) return null
        checkRequestActive()
        val request = Request.Builder().url(origin.resolve("auth/lide/foto.pl?id=$personId")!!).build()
        val call = http.newCall(request)
        activeCall.set(call)
        if (closed.get() || operationCancellation?.get() == true) call.cancel()
        return call.measureResponse("teacherPhoto") { response ->
            if (!response.isSuccessful || response.header("Content-Type")?.substringBefore(';') !in
                setOf("image/jpeg", "image/png", "image/webp", "image/gif")) return@measureResponse null
            val source = response.body?.source() ?: return@measureResponse null
            source.request(350_001)
            if (source.buffer.size > 350_000) null else source.readByteArray()
        }
    }

    fun readStudyLinks(studyId: String, periodId: String): UisStudyLinks {
        require(studyId.all(Char::isDigit) && periodId.all(Char::isDigit))
        val page = exchange(origin.resolve("auth/student/moje_studium.pl?_m=3110;studium=$studyId;obdobi=$periodId;lang=en")!!)
        check(isAuthenticated(page)) { "UIS session expired while reading study links" }
        val doc = Jsoup.parse(page.html, page.url.toString())
        fun find(path: String, criterion: String): HttpUrl? = doc.select("a[href]")
            .firstNotNullOfOrNull { link ->
                val url = page.url.resolve(link.attr("href"))
                url?.takeIf { sameOrigin(it) && it.encodedPath == path && it.toString().contains(criterion) }
            }
        val calendar = find("/auth/student/harmonogram.pl", "obdobi=$periodId")
        val timetable = find("/auth/katalog/rozvrhy_view.pl", "rozvrh_student=")
        return UisStudyLinks(calendar, timetable)
    }

    fun readAcademicCalendar(url: HttpUrl, today: LocalDate = LocalDate.now()): SemesterPeriod {
        val query = url.encodedQuery.orEmpty().split(';', '&')
            .filterNot { it.startsWith("lang=") }.filter { it.isNotEmpty() }
            .joinToString(";")
        val page = exchange(url.newBuilder().encodedQuery("$query;lang=en".trimStart(';')).build())
        check(isAuthenticated(page)) { "UIS session expired while reading academic calendar" }
        return UisAcademicCalendarParser.parse(page.html, today)
    }

    fun readTimetable(url: HttpUrl): UisPersonalTimetable {
        val page = exchange(url)
        check(isAuthenticated(page)) { "UIS session expired while reading timetable" }
        val doc = Jsoup.parse(page.html, page.url.toString())
        val form = doc.select("form").firstOrNull { it.selectFirst("select[name=format]") != null }
            ?: error("UIS timetable format form missing")
        val target = page.url.resolve(form.attr("action")) ?: error("UIS timetable form destination missing")
        check(sameOrigin(target) && target.encodedPath == "/auth/katalog/rozvrhy_view.pl")
        val fields = linkedMapOf<String, String>()
        form.select("input[type=hidden][name]").forEach { fields[it.attr("name")] = it.attr("value") }
        form.select("input[type=checkbox][name][checked]").forEach {
            fields[it.attr("name")] = it.attr("value").ifBlank { "1" }
        }
        fields["typ_vypisu"] = "souhrn"
        fields["format"] = "list"
        fields["zobraz"] = "1"
        fields["zobraz2"] = "Display"
        val listPage = exchange(target, fields, referer = page.url)
        check(isAuthenticated(listPage)) { "UIS session expired while reading timetable list" }
        val daysOff = UisTimetableParser.daysOff(doc.text()) + UisTimetableParser.daysOff(Jsoup.parse(listPage.html).text())
        return UisPersonalTimetable(UisTimetableParser.parse(listPage.html), daysOff)
    }

    fun readCourseLessons(code: String): List<UisTimetableItem> {
        require(code.isNotBlank() && code.length <= 32)
        val base = origin.resolve("auth/katalog/rozvrhy_view.pl")!!
        val criteria = exchange(base.newBuilder().addQueryParameter("lang", "en").build())
        check(isAuthenticated(criteria)) { "UIS session expired while reading timetable criteria" }
        val criteriaDoc = Jsoup.parse(criteria.html)
        val available = criteriaDoc.select("select[name=rozvrh] option[value]")
            .filter { it.attr("value").isNotBlank() && it.attr("value") != "0" }
        val timetableId = (available.firstOrNull { it.hasAttr("selected") }
            ?: available.singleOrNull())?.attr("value")
            ?: criteriaDoc.selectFirst("input[name=rozvrh][value]")?.attr("value")
            ?: error("UIS timetable period is not selected")
        check(timetableId.all(Char::isDigit))
        val directory = exchange(base, mapOf(
            "z" to "1", "k" to "1", "f" to "0", "studijni_zpet" to "0",
            "rozvrh" to timetableId, "indiv_mistnosti_ne" to "Back to Simple selection",
            "garant" to "0", "ucitel" to "0", "predmet" to "0", "ustav" to "0",
            "den" to "0", "stupen" to "0", "program" to "0", "obor" to "0",
            "rocnik" to "0", "skupina" to "0", "format" to "html", "lang" to "en",
        ), referer = criteria.url)
        check(isAuthenticated(directory)) { "UIS session expired while reading course choices" }
        val subjectId = UisCourseTimetableParser.subjectId(directory.html, code) ?: return emptyList()
        val list = exchange(base, mapOf(
            "z" to "1", "k" to "1", "f" to "0", "studijni_zpet" to "0",
            "rozvrh" to timetableId, "mistnost" to "0", "garant" to "0",
            "ucitel" to "0", "predmet" to subjectId, "ustav" to "0", "den" to "0",
            "stupen" to "0", "program" to "0", "obor" to "0", "rocnik" to "0",
            "skupina" to "0", "format" to "list", "zobraz" to "Display", "lang" to "en",
        ), referer = directory.url)
        check(isAuthenticated(list)) { "UIS session expired while reading course lessons" }
        return UisTimetableParser.parse(list.html).filter { it.subjectId == subjectId }
    }

    /** Cancels the current transfer without discarding the authenticated session. */
    fun cancelActiveRequest() { activeCall.get()?.cancel() }

    /** The session serializes operations and drains this block before releasing its lock. */
    fun <T> withCancellation(cancelled: AtomicBoolean, action: () -> T): T {
        operationCancellation = cancelled
        return try { checkRequestActive(); action() }
        finally { operationCancellation = null }
    }

    private fun checkRequestActive() {
        if (closed.get() || operationCancellation?.get() == true)
            throw InterruptedIOException("UIS request cancelled")
    }

    fun close() {
        closed.set(true)
        activeCall.get()?.cancel()
        http.dispatcher.cancelAll()
        // State is discarded by the owner; do not mutate the jar concurrently with a request.
    }

    private fun classify(page: Page): UisResult {
        if (isAuthenticated(page)) {
            challenge = null
            return UisResult.CONNECTED
        }
        val doc = Jsoup.parse(page.html, page.url.toString())
        val code = doc.selectFirst("input[name=credential_k]:not([disabled])")
        if (code != null) {
            challenge = form(page) ?: throw ProtocolFailure(UisFailureReason.LOGIN_FORM_MISSING)
            return UisResult.SECOND_FACTOR
        }
        challenge = null
        return if (doc.selectFirst("input[name=credential_1]") != null)
            rejectCredentials() else throw ProtocolFailure(UisFailureReason.SESSION_NOT_CONFIRMED)
    }

    private fun isAuthenticated(page: Page): Boolean {
        if (!page.url.encodedPath.startsWith("/auth/")) return false
        if (cookies.none { it.name == "UISAuth" && it.expiresAt > System.currentTimeMillis() && it.matches(page.url) }) return false
        val doc = Jsoup.parse(page.html, page.url.toString())
        if (doc.selectFirst("input[name=credential_1]") != null) return false
        return doc.select("a[href]").any {
            page.url.resolve(it.attr("href"))?.let { url ->
                sameOrigin(url) && url.encodedPath in setOf("/auth/system/logout.pl", "/system/logout.pl")
            } == true
        }
    }

    private fun form(page: Page): LoginForm? {
        val doc = Jsoup.parse(page.html, page.url.toString())
        val input = doc.selectFirst("input[name=credential_1], input[name=credential_k]") ?: return null
        val form: Element = input.closest("form") ?: return null
        if (!form.attr("method").equals("post", true)) return null
        val target = page.url.resolve(form.attr("action")) ?: return null
        if (!sameOrigin(target) || target.encodedPath != "/system/login.pl") throw ProtocolFailure(UisFailureReason.UNSAFE_DESTINATION)
        val fields = linkedMapOf<String, String>()
        form.select("input[type=hidden][name]:not([disabled])").forEach { fields[it.attr("name")] = it.attr("value") }
        fields["lang"] = "sk"
        fields["destination"] = "/auth/?lang=sk"
        return LoginForm(target, fields)
    }

    private fun exchange(
        url: HttpUrl,
        fields: Map<String, String>? = null,
        referer: HttpUrl? = null,
        destinationAllowed: ((HttpUrl) -> Boolean)? = null,
        repeatedFields: List<Pair<String, String>>? = null,
        examWrite: Boolean = false,
    ): Page {
        checkRequestActive()
        if (!sameOrigin(url)) throw ProtocolFailure(UisFailureReason.UNSAFE_DESTINATION)
        var request = Request.Builder().url(url).header("Accept-Language", "sk")
            .header("Cache-Control", "no-store")
            .apply {
                if (examWrite) tag(ExamWrite::class.java, ExamWrite)
                if (fields != null || repeatedFields != null) {
                    header("Origin", origin.toString().trimEnd('/'))
                    header("Referer", (referer ?: origin.resolve("system/login.pl?lang=sk")!!).toString())
                    post(FormBody.Builder().apply {
                        (repeatedFields ?: fields!!.toList()).forEach { (key, value) -> add(key, value) }
                    }.build())
                }
            }.build()
        repeat(6) {
            checkRequestActive()
            val call = http.newCall(request)
            activeCall.set(call)
            if (closed.get() || operationCancellation?.get() == true) call.cancel()
            call.measureResponse(request.url.routeForTiming()) { response ->
                if (response.code in listOf(301, 302, 303)) {
                    val next = response.header("Location")?.let(request.url::resolve)
                        ?: throw ProtocolFailure(UisFailureReason.RESPONSE_FORMAT)
                    if (!sameOrigin(next) || destinationAllowed?.invoke(next) == false) throw ProtocolFailure(UisFailureReason.UNSAFE_DESTINATION)
                    request = Request.Builder().url(next).header("Accept-Language", "sk").build()
                } else {
                    if (!response.isSuccessful) throw HttpFailure(response.code)
                    val body = response.body ?: error("Missing body")
                    // Bound memory even if the server returns an unexpected document.
                    val source = body.source()
                    source.request(2_000_001)
                    if (source.buffer.size > 2_000_000) throw ProtocolFailure(UisFailureReason.RESPONSE_TOO_LARGE)
                    return Page(request.url, source.readUtf8())
                }
            }
        }
        throw ProtocolFailure(UisFailureReason.TOO_MANY_REDIRECTS)
    }

    // Use fixed labels even when UIS chooses a redirect destination.
    private fun HttpUrl.routeForTiming(): String = when (encodedPath) {
        "/system/login.pl", "/auth/system/login.pl", "/system/ajax_handler.pl" -> "signIn"
        "/auth/studijni/studijni_povinnosti.pl" -> "studyPlan"
        "/auth/student/moje_studium.pl" -> "studiesPortal"
        "/auth/student/studium.pl" -> "studyDetails"
        "/auth/student/pruchod_studiem.pl" -> "results"
        "/auth/student/financovani.pl" -> "fees"
        UIS_EXAM_LIST -> "examDates"
        UIS_EXAM_DETAILS -> "examDetails"
        UIS_EXAM_APPLICATION -> "examRegistration"
        "/auth/student/vypl_stip_student.pl" -> "scholarships"
        "/auth/student/harmonogram.pl" -> "academicCalendar"
        "/auth/katalog/rozvrhy_view.pl" -> "timetable"
        "/auth/katalog/syllabus.pl" -> "syllabus"
        "/auth/lide/clovek.pl" -> "teacherProfile"
        "/auth/dok_server/", "/auth/dok_server/index.pl" -> "documentIndex"
        "/auth/dok_server/slozka.pl" -> "documentFolder"
        "/auth/dok_server/dokumenty_cteni.pl" -> "documentDetails"
        else -> "other"
    }

    private inline fun <T> Call.measureResponse(route: String, read: (Response) -> T): T {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !Trace.isEnabled()) return execute().use(read)
        Trace.beginSection("Takt.UIS.response.$route")
        return try { execute().use(read) } finally { Trace.endSection() }
    }

    private fun sameOrigin(url: HttpUrl) = url.scheme == origin.scheme && url.host == origin.host && url.port == origin.port
    private fun rejectCredentials(): UisResult {
        failure = UisFailure(stage, UisFailureReason.CREDENTIALS_REJECTED)
        return UisResult.INVALID_CREDENTIALS
    }
    private fun safely(action: () -> UisResult): UisResult {
        failure = null
        return try { action() }
        catch (error: Exception) {
            challenge = null
            val reason = when (error) {
                is UnknownHostException -> UisFailureReason.DNS
                is SocketTimeoutException, is InterruptedIOException -> UisFailureReason.TIMEOUT
                is SSLException -> UisFailureReason.TLS
                is HttpFailure -> UisFailureReason.HTTP
                is IOException -> UisFailureReason.CONNECTION
                is ProtocolFailure -> error.reason
                is SerializationException, is IllegalArgumentException -> UisFailureReason.RESPONSE_FORMAT
                else -> UisFailureReason.UNKNOWN
            }
            failure = UisFailure(stage, reason, (error as? HttpFailure)?.status)
            if (error is IOException || error is HttpFailure) UisResult.UNAVAILABLE else UisResult.UNEXPECTED_RESPONSE
        }
    }
    private class StaleDocumentFolder : Exception()
    private class HttpFailure(val status: Int) : Exception()
    private class ProtocolFailure(val reason: UisFailureReason) : Exception()
    private class LoginForm(val url: HttpUrl, val fields: MutableMap<String, String>)
    private class Page(val url: HttpUrl, val html: String)
}

internal data class UisStudyLinks(val calendar: HttpUrl?, val timetable: HttpUrl?)

enum class UisResult { DISCONNECTED, CONNECTING, CONNECTED, SECOND_FACTOR, INVALID_CREDENTIALS, EXPIRED, UNAVAILABLE, UNEXPECTED_RESPONSE }
