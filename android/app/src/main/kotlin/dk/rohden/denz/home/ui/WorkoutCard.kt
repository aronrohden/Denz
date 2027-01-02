package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import dk.rohden.denz.schedule.ui.MissedPrompt
import dk.rohden.denz.schedule.ui.ScheduleStatus
import dk.rohden.denz.schedule.ui.ScheduleStatusIcon

const val WORKOUT_CARD_TAG = "home_workout_card"

private const val NAME_LINES = 3

@Composable
internal fun WorkoutCard(
    card: WorkoutCardModel,
    starting: Boolean,
    actions: HomeWorkoutActions,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = { actions.onOpenCard(card) },
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .testTag(WORKOUT_CARD_TAG),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            card.missedPrompts.forEach {
                MissedPrompt(
                    model = it,
                    onPush = actions.schedule.onMissedPush,
                    onSkip = actions.schedule.onMissedSkip,
                    onPickUpTheSlack = actions.schedule.onPickUpTheSlack,
                )
            }
            Text(
                text = card.sessionName ?: stringResource(R.string.program_session, card.sessionNumber),
                style = MaterialTheme.typography.titleLarge,
                maxLines = NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(dateText(card.date), style = MaterialTheme.typography.bodyLarge)
                card.time?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
            // Always a line, so that nothing moves when the session has been read.
            Text(lengthText(card.length), style = MaterialTheme.typography.bodyMedium)
            CardPositionText(card.position)
            CardTargetsRow(card.targets, actions.onOpenMuscleGroup)
            card.status?.let { CardStatusLine(it) }
            card.action?.let { CardActionRow(card, it, starting, actions) }
        }
    }
}

@Composable
private fun dateText(date: CardDate): String =
    when (date) {
        CardDate.Today -> stringResource(R.string.home_card_today)
        CardDate.Tomorrow -> stringResource(R.string.home_card_tomorrow)
        is CardDate.On -> date.text
    }

@Composable
private fun lengthText(length: CardLength): String =
    when (length) {
        CardLength.Unknown -> ""
        CardLength.NoExercises -> stringResource(R.string.home_card_no_exercises)
        is CardLength.Minutes -> stringResource(R.string.program_estimate, length.minutes)
    }

@Composable
private fun CardPositionText(position: CardPosition) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodyMedium
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            position.programName,
            style = style,
            color = color,
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        val place =
            if (position.phaseCount > 1) {
                Text(
                    text = position.phaseName ?: stringResource(R.string.program_phase, position.phaseNumber),
                    style = style,
                    color = color,
                    maxLines = NAME_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                stringResource(
                    R.string.home_card_phase_day,
                    position.phaseNumber,
                    position.phaseCount,
                    position.dayNumber,
                    position.dayCount,
                )
            } else {
                stringResource(R.string.home_card_day, position.dayNumber, position.dayCount)
            }
        Text(place, style = style, color = color)
    }
}

@Composable
private fun CardStatusLine(status: CardStatus) {
    val (scheduleStatus, label) =
        when (status) {
            CardStatus.DONE -> ScheduleStatus.DONE to ScheduleStatus.DONE.label
            CardStatus.SKIPPED -> ScheduleStatus.SKIPPED to ScheduleStatus.SKIPPED.label
            CardStatus.IN_PROGRESS -> null to R.string.workout_in_progress
        }
    Row(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = Modifier.size(24.dp)
        if (scheduleStatus == null) {
            Icon(painterResource(DenzIcons.StatusProgress.drawable), contentDescription = null, modifier = icon)
        } else {
            ScheduleStatusIcon(scheduleStatus, icon, contentDescription = null)
        }
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun CardActionRow(
    card: WorkoutCardModel,
    action: CardAction,
    starting: Boolean,
    actions: HomeWorkoutActions,
) {
    // Start goes below a warning that leaves it no room, as with large text.
    FlowRow(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        card.recoveryWarning?.let { RecoveryWarningPill(it, readOnly = true) }
        Button(
            onClick = { actions.onStart(card.occurrence) },
            modifier = Modifier.width(IntrinsicSize.Max),
            enabled = !starting,
        ) {
            Text(
                stringResource(
                    when (action) {
                        CardAction.START -> R.string.program_start
                        CardAction.START_EARLY -> R.string.schedule_start_early
                    },
                ),
            )
        }
    }
}
