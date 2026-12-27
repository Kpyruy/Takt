package com.kpyruy.takt.core.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDateTime

/** Device-local presentation state. Keep weekly totals when UIS replaces the entire timetable. */
class SemesterReportStore(context: Context) {
    private val prefs = context.getSharedPreferences("semester_reports", Context.MODE_PRIVATE)

    fun shouldInvite(term: ReportTerm) =
        term.offer && prefs.getInt("seen:${term.key}", 0) < term.stage.ordinal

    fun acknowledge(term: ReportTerm) {
        if (shouldInvite(term)) prefs.edit().putInt("seen:${term.key}", term.stage.ordinal).apply()
    }

    fun design(term: ReportTerm) = prefs.getInt("design:${term.key}", 0).coerceIn(0, 7)

    fun saveDesign(term: ReportTerm, index: Int) {
        prefs.edit().putInt("design:${term.key}", index).apply()
    }

    suspend fun weeks(plan: PlanningSnapshot, term: ReportTerm, now: LocalDateTime) = withContext(Dispatchers.Default) {
        val key = "weeks:${term.key}"
        val stored = prefs.getString(key, null)
        if (!term.current && stored != null) {
            try {
                return@withContext Json.decodeFromString<List<LessonTotals>>(stored)
            } catch (_: SerializationException) {
                prefs.edit().remove(key).apply()
            }
        }
        val weeks = plan.reportWeeks(term, now)
        if (term.current && term.stage != ReportStage.LIVE && weeks.isNotEmpty()) {
            val value = Json.encodeToString(weeks)
            if (stored != value) prefs.edit().putString(key, value).apply()
        }
        weeks
    }

    suspend fun report(plan: PlanningSnapshot, term: ReportTerm, history: List<UisExamAttempt>,
        grades: GradeRepository, now: LocalDateTime): SemesterReport = withContext(Dispatchers.Default) {
        val manual = term.courses.filter { it.officialGrade == null }
            .associate { it.id to grades.observeManualGrade(it.id).first() }
        val results = plan.reportResults(term, history, manual, now.toLocalDate())
        val exams = results.filter { it.exam }
        val finished = term.stage == ReportStage.TEACHING && exams.ifEmpty { results }.all { it.passed }
        val resolved = if (finished) term.copy(stage = ReportStage.FINAL) else term
        SemesterReport(resolved, weeks(plan, resolved, now), results)
    }
}
