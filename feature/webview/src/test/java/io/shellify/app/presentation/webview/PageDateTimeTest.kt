package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.PagePrompt
import io.shellify.app.core.engine.PagePrompt.DateTime.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

class PageDateTimeTest {

    private val today = LocalDate.of(2026, 12, 31)

    @Test
    fun `reads the value of every type`() {
        assertEquals(LocalDate.of(2026, 3, 9), field(Type.DATE, "2026-03-09").date)
        assertEquals(LocalDate.of(2026, 3, 1), field(Type.MONTH, "2026-03").date)
        assertEquals(LocalDate.of(2026, 3, 16), field(Type.WEEK, "2026-W12").date)
        assertEquals(LocalDate.of(2026, 3, 9), field(Type.DATE_TIME, "2026-03-09T14:05").date)
        assertEquals(LocalTime.of(14, 5), field(Type.DATE_TIME, "2026-03-09T14:05").time)
        assertEquals(LocalTime.of(14, 5), field(Type.TIME, "14:05").time)
    }

    @Test
    fun `answers the way HTML writes it`() {
        val date = LocalDate.of(2026, 3, 9)
        assertEquals("2026-03-09", field(Type.DATE).answer(date))
        assertEquals("2026-03", field(Type.MONTH).answer(date))
        assertEquals("2026-W11", field(Type.WEEK).answer(date))
        assertEquals("09:00", field(Type.TIME).answer(date, LocalTime.of(9, 0)))
        assertEquals("2026-03-09T09:00", field(Type.DATE_TIME).answer(date, LocalTime.of(9, 0)))
    }

    @Test
    fun `a week around new year belongs to the year HTML says`() {
        assertEquals("2026-W53", field(Type.WEEK).answer(LocalDate.of(2027, 1, 2)))
        assertEquals("2025-W01", field(Type.WEEK).answer(LocalDate.of(2024, 12, 30)))
    }

    @Test
    fun `limits include their last month and week`() {
        val month = field(Type.MONTH, min = "2026-02", max = "2026-04")
        assertFalse(month.isAllowed(YearMonth.of(2026, 1)))
        assertTrue(month.isAllowed(YearMonth.of(2026, 4)))
        assertFalse(month.isAllowed(YearMonth.of(2026, 5)))

        val week = field(Type.WEEK, min = "2026-W10", max = "2026-W12")
        assertTrue(week.isAllowed(LocalDate.of(2026, 3, 22)))
        assertFalse(week.isAllowed(LocalDate.of(2026, 3, 23)))
    }

    @Test
    fun `opens at the value, otherwise at today or the nearest allowed day`() {
        assertEquals(LocalDate.of(2020, 1, 5), field(Type.DATE, "2020-01-05").startDate(today))
        assertEquals(today, field(Type.DATE).startDate(today))
        assertEquals(LocalDate.of(2027, 2, 1), field(Type.DATE, min = "2027-02-01").startDate(today))
        assertEquals(LocalDate.of(2008, 6, 1), field(Type.DATE, max = "2008-06-01").startDate(today))
    }

    @Test
    fun `years follow the limits, and reach a value beyond the usual ones`() {
        assertEquals(1900..2100, field(Type.DATE).years)
        assertEquals(2026..2027, field(Type.DATE, min = "2026-05-01", max = "2027-05-01").years)
        assertEquals(1850..2100, field(Type.DATE, "1850-01-01").years)
    }

    @Test
    fun `a value outside the years of the limits is not shown, because the calendar could not`() {
        val field = field(Type.DATE, "2020-01-01", min = "2026-01-01")
        assertNull(field.date)
        assertEquals(today, field.startDate(today))
    }

    @Test
    fun `limits that exclude each other do not break the calendar`() {
        val field = field(Type.DATE, min = "2200-01-01", max = "2000-01-01")
        assertEquals(1900..2100, field.years)
        assertTrue(field.startDate(today).year in field.years)
        assertFalse(field.isAllowed(today))
    }

    @Test
    fun `text that is no date counts as none`() {
        val field = field(Type.DATE, "soon", min = "never", max = "2026-13-40")
        assertNull(field.date)
        assertTrue(field.isAllowed(today))
    }

    private fun field(type: Type, value: String = "", min: String = "", max: String = "") =
        PageDateTime(PagePrompt.DateTime(null, type, value, min, max) {})
}
