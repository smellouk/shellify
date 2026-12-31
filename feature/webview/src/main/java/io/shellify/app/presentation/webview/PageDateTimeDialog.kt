package io.shellify.app.presentation.webview

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import io.shellify.app.core.engine.PagePrompt
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle

private const val MONTHS_PER_ROW = 3

/** Asks for what the date or time field of a page takes. A date with a time is asked in two steps. */
@Composable
internal fun PageDateTimeDialog(prompt: PagePrompt.DateTime, onAnswer: (String) -> Unit, onDismiss: () -> Unit) {
    val field = remember { PageDateTime(prompt) }
    val clear = if (field.hasValue) ({ onAnswer("") }) else null
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }
    when (prompt.type) {
        PagePrompt.DateTime.Type.DATE, PagePrompt.DateTime.Type.WEEK ->
            DateDialog(field, prompt.type, onPick = { onAnswer(field.answer(it)) }, onClear = clear, onDismiss = onDismiss)
        PagePrompt.DateTime.Type.MONTH ->
            MonthDialog(field, onPick = { onAnswer(field.answer(it.atDay(1))) }, onClear = clear, onDismiss = onDismiss)
        PagePrompt.DateTime.Type.TIME ->
            TimeDialog(field, onPick = { onAnswer(field.answer(LocalDate.now(), it)) }, onClear = clear, onDismiss = onDismiss)
        PagePrompt.DateTime.Type.DATE_TIME -> when (val date = pickedDate) {
            null -> DateDialog(field, prompt.type, onPick = { pickedDate = it }, onClear = clear, onDismiss = onDismiss)
            else -> TimeDialog(field, onPick = { onAnswer(field.answer(date, it)) }, onClear = null, onDismiss = onDismiss)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(
    field: PageDateTime,
    type: PagePrompt.DateTime.Type,
    onPick: (LocalDate) -> Unit,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = field.date?.toPickerMillis(),
        initialDisplayedMonthMillis = field.startDate(LocalDate.now()).toPickerMillis(),
        yearRange = field.years,
        selectableDates = remember {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = field.isAllowed(dateOfPickerMillis(utcTimeMillis))
                override fun isSelectableYear(year: Int) = year in field.years
            }
        },
    )
    val picked = state.selectedDateMillis?.let(::dateOfPickerMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val next = if (type == PagePrompt.DateTime.Type.DATE_TIME) R.string.common_continue else R.string.common_ok
            TextButton(onClick = { picked?.let(onPick) }, enabled = picked != null && field.isAllowed(picked)) {
                Text(stringResource(next))
            }
        },
        dismissButton = { ClearAndCancel(onClear, onDismiss) },
    ) {
        DatePicker(
            state = state,
            modifier = Modifier.verticalScroll(rememberScrollState()),
            title = {
                if (type == PagePrompt.DateTime.Type.WEEK && picked != null) {
                    Text(
                        stringResource(R.string.page_prompt_week_title, picked.week, picked.weekYear),
                        modifier = Modifier.padding(start = Dimens.spaceXl, top = Dimens.spaceLg, end = Dimens.spaceMd),
                    )
                } else {
                    DatePickerDefaults.DatePickerTitle(
                        displayMode = state.displayMode,
                        modifier = Modifier.padding(start = Dimens.spaceXl, top = Dimens.spaceLg, end = Dimens.spaceMd),
                    )
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(field: PageDateTime, onPick: (LocalTime) -> Unit, onClear: (() -> Unit)?, onDismiss: () -> Unit) {
    val start = remember { field.time ?: LocalTime.now() }
    val state = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.page_prompt_time_title), style = MaterialTheme.typography.titleMedium) },
        text = { TimePicker(state, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.common_ok)) }
        },
        dismissButton = { ClearAndCancel(onClear, onDismiss) },
    )
}

@Composable
private fun MonthDialog(field: PageDateTime, onPick: (YearMonth) -> Unit, onClear: (() -> Unit)?, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(field.date?.let(YearMonth::from)) }
    var year by remember { mutableIntStateOf(field.startDate(LocalDate.now()).year) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.page_prompt_month_title), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                YearRow(year, field.years) { year = it }
                Month.entries.chunked(MONTHS_PER_ROW).forEach { months ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm)) {
                        months.forEach { month ->
                            val choice = YearMonth.of(year, month)
                            MonthChip(month, choice == picked, field.isAllowed(choice), Modifier.weight(1f)) { picked = choice }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { picked?.let(onPick) }, enabled = picked?.let(field::isAllowed) == true) {
                Text(stringResource(R.string.common_ok))
            }
        },
        dismissButton = { ClearAndCancel(onClear, onDismiss) },
    )
}

@Composable
private fun YearRow(year: Int, years: IntRange, onYear: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onYear(year - 1) }, enabled = year > years.first) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.page_prompt_previous_year))
        }
        Text(
            year.toString(),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onYear(year + 1) }, enabled = year < years.last) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.page_prompt_next_year))
        }
    }
}

@Composable
private fun MonthChip(month: Month, isPicked: Boolean, isAllowed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val name = month.getDisplayName(TextStyle.SHORT_STANDALONE, LocalConfiguration.current.locales[0])
    FilterChip(
        selected = isPicked,
        onClick = onClick,
        label = { Text(name, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.fillMaxWidth()) },
        modifier = modifier,
        enabled = isAllowed,
    )
}

@Composable
private fun ClearAndCancel(onClear: (() -> Unit)?, onDismiss: () -> Unit) {
    Row {
        if (onClear != null) TextButton(onClick = onClear) { Text(stringResource(R.string.page_prompt_clear)) }
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
    }
}
