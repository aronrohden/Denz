package dk.rohden.denz.programs.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DragHandle
import dk.rohden.denz.designsystem.ItemMenu
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.moveActions
import dk.rohden.denz.designsystem.screenReaderActions
import dk.rohden.denz.domain.format.formatTime
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.data.TargetKind
import java.time.Instant
import java.time.ZoneOffset

private const val SECONDS_PER_MINUTE = 60L

/** A day with its sessions. [handleModifier] makes the handle start a drag of the day. */
@Composable
internal fun DayRow(
    day: ProgramItem.Day,
    callbacks: ProgramCallbacks,
    onOpenSession: (String) -> Unit,
    modifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
    readOnly: Boolean = false,
) {
    val label = stringResource(R.string.program_day, day.number)
    Column(modifier.fillMaxWidth().padding(top = 8.dp)) {
        val addFromFile = { callbacks.onAddFromFile(ImportTarget(TargetKind.DAY, day.key)) }
        DayHeading(day, label, callbacks.days, addFromFile, readOnly) {
            DragHandle(stringResource(R.string.program_reorder, label), handleModifier)
        }
        day.sessions.forEach { SessionRow(it, day, label, callbacks, onOpenSession, readOnly) }
        if (day.canAddSession && !readOnly) {
            val description = stringResource(R.string.program_add_session_to, label)
            TextButton(
                onClick = { callbacks.sessions.onAdd(day.key) },
                modifier = Modifier.padding(start = 48.dp).semantics { contentDescription = description },
            ) {
                Text(stringResource(R.string.program_add_session))
            }
        }
    }
}

@Composable
private fun DayHeading(
    day: ProgramItem.Day,
    label: String,
    callbacks: DayCallbacks,
    onAddFromFile: () -> Unit,
    readOnly: Boolean,
    handle: @Composable () -> Unit,
) {
    val moves =
        moveActions(!readOnly && day.canMoveUp, !readOnly && day.canMoveDown, { callbacks.onMoveUp(day.key) }) {
            callbacks.onMoveDown(day.key)
        }
    val rest = OverflowAction(stringResource(R.string.program_make_rest_day)) { callbacks.onRest(day.key) }
    val training =
        OverflowAction(stringResource(R.string.program_make_training_day)) { callbacks.onTraining(day.key) }
    val duplicate = OverflowAction(stringResource(R.string.action_duplicate)) { callbacks.onDuplicate(day.key) }
    val delete = OverflowAction(stringResource(R.string.action_delete)) { callbacks.onDelete(day.key) }
    val addFromFile = OverflowAction(stringResource(R.string.program_add_from_file), onAddFromFile)
    val menu =
        moves + (if (day.rest) training else rest) +
            listOfNotNull(
                addFromFile.takeIf { day.canAddSession },
                duplicate.takeIf { day.canDuplicate },
                delete.takeIf { day.canDelete },
            )
    // Without the handle the label keeps its place.
    val start = if (readOnly) 60.dp else 12.dp
    Row(Modifier.fillMaxWidth().padding(start = start, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!readOnly) handle()
        Column(
            Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) { heading() }
                .screenReaderActions(moves)
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            if (day.rest) {
                Text(
                    text = stringResource(R.string.program_rest_day),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!readOnly) ItemMenu(stringResource(R.string.item_actions, label), menu)
    }
}

@Composable
private fun SessionRow(
    session: SessionItem,
    day: ProgramItem.Day,
    dayLabel: String,
    callbacks: ProgramCallbacks,
    onOpenSession: (String) -> Unit,
    readOnly: Boolean,
) {
    val name = sessionName(session.name, session.number)
    val moves =
        moveActions(!readOnly && session.canMoveUp, !readOnly && session.canMoveDown, {
            callbacks.sessions.onMoveUp(session.id)
        }) {
            callbacks.sessions.onMoveDown(session.id)
        }
    val label = stringResource(R.string.program_session_of_day, name, dayLabel)
    val title = timedName(name, session.timeOfDayMinutes)
    val exercises =
        if (session.exercises == 0) {
            stringResource(R.string.program_no_exercises)
        } else {
            pluralStringResource(R.plurals.program_exercises, session.exercises, session.exercises)
        }
    val estimate = session.estimateMinutes?.let { stringResource(R.string.program_estimate, it) }
    val details = estimate?.let { stringResource(R.string.program_joined, exercises, it) } ?: exercises
    // Sessions of different days often look alike, so a screen reader is told the day too.
    val description = listOf(timedName(label, session.timeOfDayMinutes), details).joinToString()
    Row(
        Modifier.fillMaxWidth().padding(start = 60.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onOpenSession(session.id) }
                .semantics(mergeDescendants = true) { contentDescription = description }
                .screenReaderActions(moves)
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = details,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!readOnly) {
            ItemMenu(stringResource(R.string.item_actions, label), sessionActions(session, day, moves, callbacks))
        }
    }
}

@Composable
private fun sessionActions(
    session: SessionItem,
    day: ProgramItem.Day,
    moves: List<OverflowAction>,
    callbacks: ProgramCallbacks,
): List<OverflowAction> {
    val sessions = callbacks.sessions
    val rename = OverflowAction(stringResource(R.string.program_session_rename)) { sessions.onRenameOpen(session.id) }
    val time = OverflowAction(stringResource(R.string.program_session_set_time)) { sessions.onTimeOpen(session.id) }
    val clear = OverflowAction(stringResource(R.string.time_clear)) { sessions.onTimeChange(session.id, null) }
    val share = OverflowAction(stringResource(R.string.action_share)) { callbacks.onShare(session.id) }
    val duplicate = OverflowAction(stringResource(R.string.action_duplicate)) { sessions.onDuplicate(session.id) }
    val delete = OverflowAction(stringResource(R.string.action_delete)) { sessions.onDelete(session.id) }
    // The only session cannot be deleted, so what takes its place is offered.
    val rest = OverflowAction(stringResource(R.string.program_make_rest_day)) { callbacks.days.onRest(day.key) }
    return listOfNotNull(rename, time, clear.takeIf { session.timeOfDayMinutes != null }, share) + moves +
        listOfNotNull(duplicate.takeIf { session.canDuplicate }, if (session.canDelete) delete else rest)
}

@Composable
internal fun sessionName(
    name: String?,
    number: Int,
): String = name ?: stringResource(R.string.program_session, number)

@Composable
private fun timedName(
    name: String,
    minutes: Int?,
): String = minutes?.let { stringResource(R.string.program_session_timed, name, clockTime(it)) } ?: name

/** [minutes] after midnight as the region shows a time of day. */
@Composable
internal fun clockTime(minutes: Int): String {
    val settings = LocalRegionalSettings.current
    // A time of day is the clock reading of the first day of the epoch in no zone.
    return formatTime(
        Instant.ofEpochSecond(minutes * SECONDS_PER_MINUTE),
        ZoneOffset.UTC,
        settings.timePattern,
        settings.locale,
    )
}
