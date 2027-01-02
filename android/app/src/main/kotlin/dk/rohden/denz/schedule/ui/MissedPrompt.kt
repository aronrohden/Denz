package dk.rohden.denz.schedule.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleScope
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val PROMPT_LINES = 5

@Composable
fun MissedPrompt(
    model: MissedPromptModel,
    onPush: (String, OccurrenceKey) -> Unit,
    onSkip: (String) -> Unit,
    onPickUpTheSlack: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().testTag("missed_prompt_${model.programId}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                pluralStringResource(
                    R.plurals.schedule_missed_prompt,
                    model.missedCount,
                    model.missedCount,
                    model.programName,
                ),
                style = MaterialTheme.typography.titleSmall,
                // Cuts an over-long program name. A screen reader still reads all of it.
                maxLines = PROMPT_LINES,
                overflow = TextOverflow.Ellipsis,
                // Read on its own, so that a card which holds the prompt is read from its session's name.
                modifier = Modifier.semantics(mergeDescendants = true) {},
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val pushOccurrence = model.pushOccurrence
                if (pushOccurrence != null && model.pushScopes.isNotEmpty()) {
                    PromptAction(
                        label = R.string.schedule_missed_push,
                        onClick = { onPush(model.programId, pushOccurrence) },
                        tag = "missed_prompt_push_${model.programId}",
                    )
                }
                PromptAction(
                    label = R.string.schedule_missed_skip_all,
                    onClick = { onSkip(model.programId) },
                )
                PromptAction(
                    label = R.string.schedule_missed_pick_up,
                    onClick = { onPickUpTheSlack(model.programId) },
                )
            }
        }
    }
}

@Composable
internal fun PushScopeSheet(
    scopes: List<ScheduleScope>,
    onSelect: (ScheduleScope) -> Unit,
    onDismiss: () -> Unit,
) {
    DenzBottomSheet(onDismiss = onDismiss, modifier = Modifier.testTag("schedule_push_scope_sheet")) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.schedule_scope_title), style = MaterialTheme.typography.titleLarge)
            scopes.forEach { scope ->
                val label =
                    when (scope) {
                        ScheduleScope.SESSION -> R.string.schedule_scope_session
                        ScheduleScope.DAY -> R.string.schedule_scope_day
                    }
                TextButton(
                    onClick = { onSelect(scope) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(
                                min = 48.dp,
                            ).testTag("schedule_scope_${scope.name.lowercase()}"),
                ) {
                    Text(stringResource(label), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
internal fun MissedSessionSheet(
    programName: String,
    sessionName: String,
    date: LocalDate,
    canPush: Boolean,
    onPush: () -> Unit,
    onSkip: () -> Unit,
    onPickUpTheSlack: () -> Unit,
    onDismiss: () -> Unit,
) {
    val regional = LocalRegionalSettings.current
    val datePattern =
        remember(regional.locale, regional.datePattern) {
            DateTimeFormatter.ofPattern(regional.datePattern, regional.locale)
        }
    DenzBottomSheet(onDismiss = onDismiss, modifier = Modifier.testTag("calendar_missed_session_sheet")) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.schedule_missed_session_title, programName, sessionName),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                date.format(datePattern),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canPush) {
                PromptAction(
                    label = R.string.schedule_missed_push,
                    onClick = onPush,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "calendar_missed_session_push",
                )
            }
            PromptAction(
                label = R.string.schedule_missed_skip_session,
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth(),
                tag = "calendar_missed_session_skip",
            )
            PromptAction(
                label = R.string.schedule_missed_pick_up,
                onClick = onPickUpTheSlack,
                modifier = Modifier.fillMaxWidth(),
                tag = "calendar_missed_session_pick_up",
            )
        }
    }
}

@Composable
private fun PromptAction(
    label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String? = null,
) {
    val buttonModifier = modifier.heightIn(min = 48.dp).let { base -> if (tag == null) base else base.testTag(tag) }
    TextButton(onClick = onClick, modifier = buttonModifier) {
        Text(stringResource(label))
    }
}
