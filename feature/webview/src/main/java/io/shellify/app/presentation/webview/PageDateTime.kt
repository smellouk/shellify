package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.PagePrompt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.util.Locale

private const val FIRST_YEAR = 1900
private const val LAST_YEAR = 2100
private const val LAST_DAY_OF_WEEK = 6L

/**
 * What a date or time field of a page holds and allows, read from the texts HTML writes. A text that cannot be read
 * counts as none: the page checks the answer anyway.
 */
internal class PageDateTime(private val prompt: PagePrompt.DateTime) {

    private val first: LocalDate? = dateOf(prompt.min)
    private val last: LocalDate? = dateOf(prompt.max)?.let {
        when (prompt.type) {
            PagePrompt.DateTime.Type.MONTH -> YearMonth.from(it).atEndOfMonth()
            PagePrompt.DateTime.Type.WEEK -> it.plusDays(LAST_DAY_OF_WEEK)
            else -> it
        }
    }

    val hasValue = prompt.value.isNotEmpty()

    val time: LocalTime? = when (prompt.type) {
        PagePrompt.DateTime.Type.TIME -> read { LocalTime.parse(prompt.value) }
        PagePrompt.DateTime.Type.DATE_TIME -> read { LocalDateTime.parse(prompt.value).toLocalTime() }
        else -> null
    }

    /** The years to offer. Pages rarely limit them, so without a limit the usual ones and that of the value. */
    val years: IntRange = run {
        val year = dateOf(prompt.value)?.year
        val from = first?.year ?: minOf(FIRST_YEAR, year ?: FIRST_YEAR)
        val to = last?.year ?: maxOf(LAST_YEAR, year ?: LAST_YEAR)
        if (from <= to) from..to else FIRST_YEAR..LAST_YEAR
    }

    /** The date in the field, if it can be shown. */
    val date: LocalDate? = dateOf(prompt.value)?.takeIf { it.year in years }

    /** Where the calendar opens. */
    fun startDate(today: LocalDate): LocalDate {
        val start = date ?: today
        return when {
            first != null && start < first -> first
            last != null && start > last -> last
            else -> start
        }.let { if (it.year in years) it else it.withYear(it.year.coerceIn(years)) }
    }

    fun isAllowed(date: LocalDate): Boolean = (first == null || date >= first) && (last == null || date <= last)

    fun isAllowed(month: YearMonth): Boolean =
        (first == null || month >= YearMonth.from(first)) && (last == null || month <= YearMonth.from(last))

    /** The answer for a day the user picked, or for any day of the month or week. */
    fun answer(date: LocalDate, time: LocalTime = LocalTime.MIDNIGHT): String = when (prompt.type) {
        PagePrompt.DateTime.Type.DATE -> date.toString()
        PagePrompt.DateTime.Type.MONTH -> YearMonth.from(date).toString()
        PagePrompt.DateTime.Type.WEEK -> String.format(Locale.ROOT, "%04d-W%02d", date.weekYear, date.week)
        PagePrompt.DateTime.Type.TIME -> time.toString()
        PagePrompt.DateTime.Type.DATE_TIME -> LocalDateTime.of(date, time).toString()
    }

    private fun dateOf(text: String): LocalDate? = when (prompt.type) {
        PagePrompt.DateTime.Type.DATE -> read { LocalDate.parse(text) }
        PagePrompt.DateTime.Type.MONTH -> read { YearMonth.parse(text).atDay(1) }
        PagePrompt.DateTime.Type.WEEK -> read { LocalDate.parse("$text-1", DateTimeFormatter.ISO_WEEK_DATE) }
        PagePrompt.DateTime.Type.TIME -> null
        PagePrompt.DateTime.Type.DATE_TIME -> read { LocalDateTime.parse(text).toLocalDate() }
    }

    private fun <T> read(parse: () -> T): T? = runCatching(parse).getOrNull()
}

/** The week and its year as HTML counts them, which is not always the year of the day. */
internal val LocalDate.week: Int get() = get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
internal val LocalDate.weekYear: Int get() = get(IsoFields.WEEK_BASED_YEAR)

/** The Material date picker counts days as UTC midnights. */
internal fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
internal fun dateOfPickerMillis(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
