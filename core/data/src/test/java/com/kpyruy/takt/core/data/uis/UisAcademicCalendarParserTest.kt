package com.kpyruy.takt.core.data.uis

import java.time.LocalDate
import com.kpyruy.takt.core.model.AcademicDayOff
import com.kpyruy.takt.core.model.AcademicDayOffKind.*
import org.junit.Assert.assertEquals
import org.junit.Test

class UisAcademicCalendarParserTest {
    @Test fun mergesExamRowsAcrossChristmasHoliday() {
        val html = """
            <table>
              <tr><td></td><td><b>09/21/2026</b> 00:00 - <b>12/12/2026</b> 23:59</td><td>Teaching part</td></tr>
              <tr><td></td><td><b>12/14/2026</b> 00:00 - <b>12/19/2026</b> 23:59</td><td>Exam period</td></tr>
              <tr><td></td><td><b>12/21/2026</b> 00:00 - <b>01/02/2027</b> 23:59</td><td>Christmas holiday</td></tr>
              <tr><td></td><td><b>01/04/2027</b> 00:00 - <b>02/13/2027</b> 23:59</td><td>Exam period</td></tr>
              <tr><td></td><td><b>02/15/2027</b> 00:00 - <b>05/15/2027</b> 23:59</td><td>Teaching part (summer)</td></tr>
            </table>
        """.trimIndent()
        val result = UisAcademicCalendarParser.parse(html, LocalDate.of(2026, 9, 27))
        assertEquals(LocalDate.of(2026, 9, 21), result.studyStart)
        assertEquals(LocalDate.of(2026, 12, 12), result.studyEnd)
        assertEquals(LocalDate.of(2026, 12, 14), result.examStart)
        assertEquals(LocalDate.of(2027, 2, 13), result.examEnd)
        assertEquals(listOf(AcademicDayOff(LocalDate.of(2026, 12, 21), LocalDate.of(2027, 1, 2),
            CHRISTMAS_BREAK)), result.daysOff)
        val duringExams = UisAcademicCalendarParser.parse(html, LocalDate.of(2027, 1, 10))
        assertEquals(result, duringExams)
    }

    @Test fun recognizesExplicitDaysOffWithoutInferringThemFromEmptyOrWeekendDates() {
        val html = """
            <table>
              <tr><td>21. 9. 2026 – 12. 12. 2026</td><td>Výučba</td></tr>
              <tr><td>1. 11. 2026</td><td>Deň pracovného pokoja</td></tr>
              <tr><td>11/17/2026</td><td>Rector’s day off</td></tr>
              <tr><td>11/18/2026</td><td>Dean’s day off</td></tr>
              <tr><td>11/19/2026 – 11/20/2026</td><td>Break between lectures</td></tr>
              <tr><td>2. 11. 2026</td><td>Imatrikulácia</td></tr>
              <tr><td>11/23/2026 12:00 – 11/23/2026 23:59</td><td>Rector's day off</td></tr>
              <tr><td>2. 11. 2027</td><td>Rektorské voľno</td></tr>
            </table>
        """
        val result = UisAcademicCalendarParser.parse(html, LocalDate.of(2026, 11, 1))
        assertEquals(listOf(
            AcademicDayOff(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1), PUBLIC_HOLIDAY),
            AcademicDayOff(LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 17), RECTOR),
            AcademicDayOff(LocalDate.of(2026, 11, 18), LocalDate.of(2026, 11, 18), DEAN),
        ), result.daysOff)
    }
}
