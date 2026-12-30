package dk.rohden.denz.schedule.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.domain.schedule.StartAheadChoice
import java.time.format.DateTimeFormatter

@Composable
fun StartAheadSheet(
    model: StartAheadSheetModel,
    onStart: (StartAheadChoice) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var choice by remember(model) { mutableStateOf(StartAheadChoice.MOVE_SKIPPED_OVER) }
    val regional = LocalRegionalSettings.current
    val datePattern =
        remember(regional.locale, regional.datePattern) {
            DateTimeFormatter.ofPattern(regional.datePattern, regional.locale)
        }
    DenzBottomSheet(onDismiss = onDismiss, modifier = modifier.testTag("schedule_start_ahead_sheet")) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(
                    R.string.schedule_start_ahead_title,
                    model.targetName ?: stringResource(R.string.program_session, model.targetNumber),
                ),
                style = MaterialTheme.typography.titleLarge,
            )
            model.skippedOver.forEach { session ->
                Text(
                    stringResource(
                        R.string.schedule_start_ahead_session,
                        session.name ?: stringResource(R.string.program_session, session.number),
                        session.date.format(datePattern),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StartAheadOption(
                label = stringResource(R.string.schedule_start_ahead_move),
                tag = "schedule_start_ahead_move_option",
                selected = choice == StartAheadChoice.MOVE_SKIPPED_OVER,
                onClick = { choice = StartAheadChoice.MOVE_SKIPPED_OVER },
            )
            StartAheadOption(
                label = stringResource(R.string.schedule_start_ahead_skip),
                tag = "schedule_start_ahead_skip_option",
                selected = choice == StartAheadChoice.SKIP_SKIPPED_OVER,
                onClick = { choice = StartAheadChoice.SKIP_SKIPPED_OVER },
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(onClick = { onStart(choice) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.schedule_start_early))
                }
            }
        }
    }
}

@Composable
private fun StartAheadOption(
    label: String,
    tag: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
    }
}
