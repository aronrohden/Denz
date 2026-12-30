package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.schedule.ui.MissedPrompt
import dk.rohden.denz.schedule.ui.MissedPromptModel
import dk.rohden.denz.schedule.ui.MissedSessionSheet
import dk.rohden.denz.schedule.ui.PushScopeSheet
import dk.rohden.denz.schedule.ui.ScheduleStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun CalendarContent(
    state: CalendarUiState,
    contentPadding: PaddingValues,
    onGoToPrograms: () -> Unit,
    onViewModeSelect: (CalendarViewMode) -> Unit,
    onSessionSelect: (CalendarSessionRow) -> Unit,
    onMissedPush: (String, OccurrenceKey) -> Unit,
    onSkipPendingMisses: (String) -> Unit,
    onPickUpTheSlack: (String) -> Unit,
    onRestSelect: (LocalDate, LocalDate) -> Unit,
    onMonthSelect: (java.time.YearMonth) -> Unit,
    onShowToday: () -> Unit,
    onExtendHorizon: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.loaded || state.hasActivePrograms || state.hasPerformedSessions) {
        CalendarActiveContent(
            state = state,
            contentPadding = contentPadding,
            onViewModeSelect = onViewModeSelect,
            onSessionSelect = onSessionSelect,
            onMissedPush = onMissedPush,
            onSkipPendingMisses = onSkipPendingMisses,
            onPickUpTheSlack = onPickUpTheSlack,
            onRestSelect = onRestSelect,
            onMonthSelect = onMonthSelect,
            onShowToday = onShowToday,
            onExtendHorizon = onExtendHorizon,
            modifier = modifier,
        )
    } else {
        CalendarEmptyState(contentPadding, onGoToPrograms, modifier)
    }
}

@Composable
private fun CalendarActiveContent(
    state: CalendarUiState,
    contentPadding: PaddingValues,
    onViewModeSelect: (CalendarViewMode) -> Unit,
    onSessionSelect: (CalendarSessionRow) -> Unit,
    onMissedPush: (String, OccurrenceKey) -> Unit,
    onSkipPendingMisses: (String) -> Unit,
    onPickUpTheSlack: (String) -> Unit,
    onRestSelect: (LocalDate, LocalDate) -> Unit,
    onMonthSelect: (java.time.YearMonth) -> Unit,
    onShowToday: () -> Unit,
    onExtendHorizon: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        CalendarViewPicker(
            selected = state.viewMode,
            onSelect = onViewModeSelect,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (state.missedPrompts.isNotEmpty()) {
            MissedPrompts(state.missedPrompts, onMissedPush, onSkipPendingMisses, onPickUpTheSlack)
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(bottom = contentPadding.calculateBottomPadding()),
        ) {
            CalendarScheduleContent(
                state = state,
                onSessionSelect = onSessionSelect,
                onRestSelect = onRestSelect,
                onMonthSelect = onMonthSelect,
                onShowToday = onShowToday,
                onExtendHorizon = onExtendHorizon,
            )
        }
    }
}

/** Takes at most half of the height, and scrolls beyond that, so the schedule below stays reachable. */
@Composable
private fun MissedPrompts(
    prompts: List<MissedPromptModel>,
    onPush: (String, OccurrenceKey) -> Unit,
    onSkip: (String) -> Unit,
    onPickUpTheSlack: (String) -> Unit,
) {
    Column(Modifier.atMostHalfHeight().verticalScroll(rememberScrollState())) {
        prompts.forEach { prompt ->
            MissedPrompt(
                model = prompt,
                onPush = onPush,
                onSkip = onSkip,
                onPickUpTheSlack = onPickUpTheSlack,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

private fun Modifier.atMostHalfHeight(): Modifier =
    layout { measurable, constraints ->
        val bounded =
            if (constraints.hasBoundedHeight) constraints.copy(maxHeight = constraints.maxHeight / 2) else constraints
        val placeable = measurable.measure(bounded)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

@Composable
private fun CalendarScheduleContent(
    state: CalendarUiState,
    onSessionSelect: (CalendarSessionRow) -> Unit,
    onRestSelect: (LocalDate, LocalDate) -> Unit,
    onMonthSelect: (java.time.YearMonth) -> Unit,
    onShowToday: () -> Unit,
    onExtendHorizon: () -> Unit,
) {
    when (state.viewMode.takeUnless { it == CalendarViewMode.LIST && !state.loaded }) {
        null -> {
            CalendarPlaceholder()
        }

        CalendarViewMode.MONTH -> {
            MonthView(
                state = state,
                onMonthSelect = onMonthSelect,
                onToday = onShowToday,
                onSessionSelect = onSessionSelect,
                onRestSelect = { day -> onRestSelect(day, day) },
            )
        }

        CalendarViewMode.LIST -> {
            AgendaList(
                state = state,
                contentPadding = PaddingValues(bottom = 0.dp),
                onExtendHorizon = onExtendHorizon,
                onSessionSelect = onSessionSelect,
                onRestSelect = onRestSelect,
            )
        }
    }
}

/** Still blocks where the schedule will be, shown while there is nothing to fill them with yet. */
@Composable
private fun CalendarPlaceholder() {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp).testTag("calendar_placeholder"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(PLACEHOLDER_ROWS) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.medium),
            )
        }
    }
}

private const val PLACEHOLDER_ROWS = 4

@Composable
internal fun CalendarOverlays(interactions: CalendarInteractionState) {
    interactions.detail?.let { selected ->
        CalendarDetailPopup(selected) { interactions.detail = null }
    }
    interactions.missedSession?.let { selected ->
        val occurrence = selected.occurrence
        val canPush =
            occurrence?.let { interactions.scheduleScopes(selected.programId, it, push = true).isNotEmpty() } == true
        MissedSessionSheet(
            programName = calendarProgramName(selected.programName),
            sessionName = selected.displayName(),
            date = selected.date,
            canPush = canPush,
            onPush = {
                occurrence?.let { interactions.requestScope(selected.programId, it, push = true) }
            },
            onSkip = {
                if (occurrence == null) {
                    interactions.missedSession = null
                } else {
                    interactions.requestScope(selected.programId, occurrence, push = false)
                }
            },
            onPickUpTheSlack = { interactions.pickUpTheSlack(selected.programId) },
            onDismiss = { interactions.missedSession = null },
        )
    }
    interactions.scopeRequest?.let { request ->
        PushScopeSheet(
            scopes = request.scopes,
            onSelect = { interactions.applyScope(request, it) },
            onDismiss = { interactions.scopeRequest = null },
        )
    }
}

@Composable
private fun CalendarDetailPopup(
    detail: CalendarDetail,
    onDismiss: () -> Unit,
) {
    val regional = LocalRegionalSettings.current
    val datePattern = remember(regional.locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", regional.locale) }
    val date =
        if (detail.from == detail.through) {
            detail.from.format(datePattern)
        } else {
            "${detail.from.format(datePattern)} – ${detail.through.format(datePattern)}"
        }
    DetailPopup(
        detail = PillDetail(title = stringResource(detail.status.label), reason = date),
        visible = true,
        onDismiss = onDismiss,
        forceSheet = true,
    ) {}
}

/** A list, so that it stays centred when it fits and scrolls when it does not, as at large font sizes. */
@Composable
private fun CalendarEmptyState(
    contentPadding: PaddingValues,
    onGoToPrograms: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    LazyColumn(
        modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 24.dp),
        state = listState,
        contentPadding = PaddingValues(vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Text(
                stringResource(R.string.calendar_empty_message),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
        item {
            Button(onClick = onGoToPrograms, modifier = Modifier.padding(top = 16.dp)) {
                Text(stringResource(R.string.calendar_go_to_programs))
            }
        }
    }
}
