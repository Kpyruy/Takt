package com.kpyruy.takt.core.data.uis

import com.kpyruy.takt.core.model.AcademicDayOff
import com.kpyruy.takt.core.model.AcademicDayOffKind
import com.kpyruy.takt.core.model.SemesterPeriod
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import org.jsoup.Jsoup

/** The examination interval spans every exam row, including holidays between them. */
internal object UisAcademicCalendarParser {
    private val date = Regex("""\b\d{1,2}/\d{1,2}/\d{4}\b""")
    private val slovakDate = Regex("""\b\d{1,2}\.\s*\d{1,2}\.\s*\d{4}\b""")
    private val format = DateTimeFormatter.ofPattern("M/d/uuuu", Locale.US).withResolverStyle(ResolverStyle.STRICT)
    private val slovakFormat = DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT)
    private val time = Regex("""\b(\d{1,2}):(\d{2})\b""")
    private val accents = Regex("\\p{M}+")
    private val spaces = Regex("\\s+")
    private data class Row(val start: LocalDate, val end: LocalDate, val name: String)

    fun parse(html: String, today: LocalDate): SemesterPeriod {
        val rows = Jsoup.parse(html).select("tr").mapNotNull { tr ->
            val cells = tr.select("td")
            if (cells.size < 2) return@mapNotNull null
            val dateCell = cells[cells.size - 2].text()
            val dates = date.findAll(dateCell).map { LocalDate.parse(it.value, format) }.toList().ifEmpty {
                slovakDate.findAll(dateCell).map { LocalDate.parse(it.value.replace(spaces, ""), slovakFormat) }.toList()
            }
            val name = Normalizer.normalize(cells[cells.size - 1].text().lowercase(Locale.ROOT), Normalizer.Form.NFD)
                .replace(accents, "").replace('’', '\'')
            val first = dates.firstOrNull() ?: return@mapNotNull null
            val last = dates.last()
            val dayOff = dayOffKind(name) != null
            if (last < first || dates.size > 2 || dates.size == 1 && !dayOff) return@mapNotNull null
            val limits = if (dayOff) time.findAll(dateCell).map { it.value.padStart(5, '0') }.toList() else emptyList()
            // A partial closure does not cancel the whole day's timetable.
            if (limits.isNotEmpty() && limits != listOf("00:00", "23:59")) return@mapNotNull null
            Row(first, last, name)
        }
        val teaching = rows.filter { it.name.startsWith("teaching part") || it.name.startsWith("vyucba") }
            .sortedBy { it.start }
        val periods = teaching.mapIndexed { index, term ->
            val nextStart = teaching.getOrNull(index + 1)?.start
            val exams = rows.filter {
                (it.name.startsWith("exam period") || it.name.startsWith("skuskove obdobie")) &&
                    it.start > term.end && (nextStart == null || it.start < nextStart)
            }
            val examEnd = exams.maxOfOrNull { it.end }
            val end = nextStart?.minusDays(1) ?: maxOf(term.end, examEnd ?: term.end)
            val daysOff = rows.mapNotNull { row ->
                val kind = dayOffKind(row.name) ?: return@mapNotNull null
                val start = maxOf(row.start, term.start)
                val last = minOf(row.end, end)
                if (start <= last) AcademicDayOff(start, last, kind) else null
            }.distinct().sortedWith(compareBy({ it.start }, { it.end }, { it.kind }))
            SemesterPeriod(term.start, term.end, exams.minOfOrNull { it.start }, examEnd, daysOff = daysOff)
        }
        return periods.firstOrNull { today >= it.studyStart!! && today <= (it.examEnd ?: it.studyEnd!!) }
            ?: periods.firstOrNull { it.studyStart!! > today }
            ?: periods.lastOrNull()
            ?: error("UIS teaching period missing")
    }

    private fun dayOffKind(name: String): AcademicDayOffKind? = when {
        name.startsWith("rektorske volno") || name.startsWith("rector's day off") ||
            name.startsWith("rector's leave") || name.startsWith("rector's holiday") ||
            name.startsWith("rector's free day") -> AcademicDayOffKind.RECTOR
        name.startsWith("dekanske volno") || name.startsWith("dean's day off") ||
            name.startsWith("dean's leave") || name.startsWith("dean's holiday") -> AcademicDayOffKind.DEAN
        name.startsWith("den pracovneho pokoja") || name.startsWith("statny sviatok") ||
            name.startsWith("public holiday") || name.startsWith("bank holiday") ||
            name.startsWith("day of rest") || name.startsWith("non-working day") ||
            name.startsWith("day of work rest") -> AcademicDayOffKind.PUBLIC_HOLIDAY
        name.startsWith("vianocne prazdniny") || name.startsWith("christmas holiday") ||
            name.startsWith("christmas break") -> AcademicDayOffKind.CHRISTMAS_BREAK
        name == "volny den" || name == "free day" || name.startsWith("teaching-free day") ||
            name.startsWith("den bez vyucby") -> AcademicDayOffKind.TEACHING_FREE
        else -> null
    }
}
