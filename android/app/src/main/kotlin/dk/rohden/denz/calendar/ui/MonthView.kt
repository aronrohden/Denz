package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.NameHint
import dk.rohden.denz.schedule.ui.ScheduleStatusIcon
import dk.rohden.denz.schedule.ui.asScheduleStatus
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

private const val CENTER_PAGE = 1_200
private const val MONTH_PAGE_COUNT = CENTER_PAGE * 2 + 1
private const val DAYS_IN_WEEK = 7
private const val DAYS_IN_MONTH_GRID = 42

@Composable
internal fun CalendarViewPicker(
    selected: CalendarViewMode,
    onSelect: (CalendarViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options =
        listOf(
            CalendarViewMode.MONTH to stringResource(R.string.calendar_view_month),
            CalendarViewMode.LIST to stringResource(R.string.calendar_view_list),
        )
    SingleChoiceSegmentedButtonRow(modifier) {
        options.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = selected == mode,
                onClick = { onSelect(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp).testTag("calendar_view_${mode.name.lowercase()}"),
            ) {
                Text(label)
            }
        }
    }
}

@Composable
internal fun MonthView(
    state: CalendarUiState,
    onMonthSelect: (YearMonth) -> Unit,
    onToday: () -> Unit,
    onSessionSelect: (CalendarSessionRow) -> Unit,
    onRestSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val todayMonth = state.today?.let(YearMonth::from) ?: state.visibleMonth ?: return
    val visibleMonth = state.visibleMonth ?: todayMonth
    val pagerState = rememberPagerState(initialPage = CENTER_PAGE, pageCount = { MONTH_PAGE_COUNT })
    var selectedDay by remember { mutableStateOf<CalendarMonthDay?>(null) }
    val regional = LocalRegionalSettings.current
    val currentOnMonthSelect by rememberUpdatedState(onMonthSelect)

    LaunchedEffect(pagerState, todayMonth) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page -> currentOnMonthSelect(todayMonth.plusMonths((page - CENTER_PAGE).toLong())) }
    }
    LaunchedEffect(pagerState, todayMonth, visibleMonth) {
        val page = (visibleMonth.monthsFrom(todayMonth) + CENTER_PAGE).toInt().coerceIn(0, MONTH_PAGE_COUNT - 1)
        if (pagerState.currentPage != page) pagerState.animateScrollToPage(page)
    }

    Column(modifier.fillMaxSize()) {
        MonthControls(
            month = visibleMonth,
            onPrevious = { onMonthSelect(visibleMonth.minusMonths(1)) },
            onNext = { onMonthSelect(visibleMonth.plusMonths(1)) },
            onToday = onToday,
        )
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("calendar_month_pager"),
            beyondViewportPageCount = 1,
            key = { it },
        ) { page ->
            val month = todayMonth.plusMonths((page - CENTER_PAGE).toLong())
            val model = state.monthModels.firstOrNull { it.month == month }
            if (model != null) {
                MonthGrid(model, regional.locale, onDaySelect = { selectedDay = it })
            }
        }
    }

    selectedDay?.let { day ->
        DaySheet(
            day = day,
            onDismiss = { selectedDay = null },
            onSessionSelect = { session ->
                selectedDay = null
                onSessionSelect(session)
            },
            onRestSelect = {
                selectedDay = null
                onRestSelect(day.date)
            },
        )
    }
}

@Composable
private fun MonthControls(
    month: YearMonth,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    val locale = LocalRegionalSettings.current.locale
    val monthPattern = remember(locale) { DateTimeFormatter.ofPattern("LLLL yyyy", locale) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DenzIconButton(
            DenzIcons.CalendarPreviousMonth.drawable,
            stringResource(R.string.calendar_previous_month),
            onPrevious,
        )
        Text(
            text = month.format(monthPattern),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            // At large font sizes the year moves to a second line instead of being cut off.
            maxLines = 2,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp).testTag("calendar_month_title"),
        )
        DenzIconButton(
            DenzIcons.CalendarNextMonth.drawable,
            stringResource(R.string.calendar_next_month),
            onNext,
        )
        TextButton(onClick = onToday, modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)) {
            Text(stringResource(R.string.calendar_today_action), maxLines = 1)
        }
    }
}

@Composable
private fun MonthGrid(
    month: CalendarMonthModel,
    locale: java.util.Locale,
    onDaySelect: (CalendarMonthDay) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().padding(horizontal = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            month.weekdays.forEachIndexed { index, weekday ->
                Box(
                    Modifier.weight(1f).heightIn(min = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = weekday.getDisplayName(TextStyle.SHORT, locale),
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.testTag("calendar_weekday_${month.month.testKey}_$index"),
                    )
                }
            }
        }
        for (week in 0 until DAYS_IN_MONTH_GRID / DAYS_IN_WEEK) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                month.days.subList(week * DAYS_IN_WEEK, (week + 1) * DAYS_IN_WEEK).forEach { day ->
                    MonthDayCell(
                        day = day,
                        month = month.month,
                        locale = locale,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { onDaySelect(day) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthDayCell(
    day: CalendarMonthDay,
    month: YearMonth,
    locale: java.util.Locale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val datePattern = remember(locale) { DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale) }
    val dayNumberPattern = remember(locale) { DateTimeFormatter.ofPattern("d", locale) }
    val cellDescription = monthDayDescription(day, datePattern)
    val fontScale = LocalDensity.current.fontScale
    val windowWidth =
        with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.width
                .toDp()
        }
    val tablet = windowWidth >= TABLET_WIDTH_DP.dp
    val cellContent =
        Modifier
            .semantics(mergeDescendants = true) { contentDescription = cellDescription }
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.calendar_open_day),
                onClick = onClick,
            ).testTag("calendar_day_${day.date.toEpochDay()}_${month.testKey}")

    BoxWithConstraints(
        modifier
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            .then(cellContent),
    ) {
        val dateHeight = (12.5f * fontScale).dp + 4.dp
        val rowHeight = maxOf(17.dp, (11f * fontScale).dp + 4.dp)
        val measuredRowSlots = ((maxHeight - dateHeight) / rowHeight).toInt().coerceAtLeast(1)
        val rowSlots = if (tablet) measuredRowSlots else minOf(measuredRowSlots, MAX_PHONE_PROGRAM_ROWS)
        val visiblePrograms = day.programs.take(rowSlots)
        val overflowCount = (day.programs.size - visiblePrograms.size).coerceAtLeast(0)
        Column(Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 1.dp)) {
            MonthCellDate(day, dayNumberPattern, dateHeight)
            visiblePrograms.forEachIndexed { index, program ->
                MonthCellProgramRow(
                    day = day,
                    month = month,
                    program = program,
                    rowHeight = rowHeight,
                    showSessionName = tablet,
                    overflowCount = overflowCount,
                    showOverflow = index == visiblePrograms.lastIndex,
                    onClick = onClick,
                )
            }
        }
    }
}

@Composable
private fun monthDayDescription(
    day: CalendarMonthDay,
    datePattern: DateTimeFormatter,
): String {
    val descriptions = mutableListOf(day.date.format(datePattern))
    if (day.isToday) descriptions += stringResource(R.string.calendar_day_today_marker)
    day.programs.forEach { program ->
        if (program.sessions.isEmpty()) {
            descriptions +=
                listOf(
                    program.programName,
                    stringResource(R.string.calendar_status_rest),
                    stringResource(R.string.calendar_status_rest_spoken),
                ).joinToString(", ")
        } else {
            program.sessions.forEach { session ->
                descriptions +=
                    listOf(
                        program.programName,
                        session.sessionName,
                        stringResource(session.status.asScheduleStatus().spokenLabel),
                    ).joinToString(", ")
            }
        }
    }
    if (day.programs.isEmpty()) descriptions += stringResource(R.string.calendar_day_no_sessions)
    return descriptions.joinToString(", ")
}

@Composable
private fun MonthCellDate(
    day: CalendarMonthDay,
    dateNumberPattern: DateTimeFormatter,
    dateHeight: androidx.compose.ui.unit.Dp,
) {
    val textColor =
        when {
            day.isToday -> MaterialTheme.colorScheme.onPrimary
            day.belongsToMonth -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Box(Modifier.fillMaxWidth().heightIn(min = dateHeight), contentAlignment = Alignment.Center) {
        Text(
            text = day.date.format(dateNumberPattern),
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            modifier =
                if (day.isToday) {
                    Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                } else {
                    Modifier
                },
        )
    }
}

@Composable
private fun MonthCellProgramRow(
    day: CalendarMonthDay,
    month: YearMonth,
    program: CalendarProgramDay,
    rowHeight: androidx.compose.ui.unit.Dp,
    showSessionName: Boolean,
    overflowCount: Int,
    showOverflow: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(rowHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        // The day cell announces every status; the icon only names it for the eye.
        NameHint(stringResource(program.status.label), onTap = onClick) {
            ScheduleStatusIcon(
                status = program.status,
                modifier = Modifier.size(15.dp).testTag(calendarStatusTag(day, program, month)),
                contentDescription = null,
            )
        }
        if (showSessionName) {
            Text(
                text = program.firstSession?.sessionName ?: stringResource(R.string.calendar_status_rest),
                style = MaterialTheme.typography.labelSmall,
                color =
                    if (day.belongsToMonth) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Box(Modifier.weight(1f))
        }
        if (overflowCount > 0 && showOverflow) {
            Text(
                text = stringResource(R.string.calendar_more_programs, overflowCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.testTag(calendarMoreTag(day, month)),
            )
        }
    }
}

private fun calendarStatusTag(
    day: CalendarMonthDay,
    program: CalendarProgramDay,
    month: YearMonth,
) = "calendar_status_${program.status.name.lowercase()}_${day.date.toEpochDay()}_${program.programId}_${month.testKey}"

private fun calendarMoreTag(
    day: CalendarMonthDay,
    month: YearMonth,
) = "calendar_more_${day.date.toEpochDay()}_${month.testKey}"

private fun YearMonth.monthsFrom(other: YearMonth): Long =
    (year - other.year) * MONTHS_PER_YEAR + monthValue - other.monthValue

private val YearMonth.testKey: String
    get() = "$year-$monthValue"

private const val TABLET_WIDTH_DP = 600
private const val MAX_PHONE_PROGRAM_ROWS = 3
private const val MONTHS_PER_YEAR = 12L
