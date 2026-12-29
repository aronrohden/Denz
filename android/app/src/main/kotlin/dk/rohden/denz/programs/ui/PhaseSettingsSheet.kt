package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.ExplainedOption
import dk.rohden.denz.designsystem.ExplainedOptions
import dk.rohden.denz.designsystem.IntStepper
import dk.rohden.denz.domain.program.GAP_DAYS
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.REPEAT_COUNT

@Composable
internal fun PhaseSettingsSheet(
    settings: PhaseSettings,
    callbacks: PhaseCallbacks,
) {
    DenzBottomSheet(onDismiss = callbacks.onSettingsClose) { PhaseSettingsContent(settings, callbacks) }
}

/** The name, length and gap of a phase, stored as they are changed. */
@Composable
internal fun PhaseSettingsContent(
    settings: PhaseSettings,
    callbacks: PhaseCallbacks,
    modifier: Modifier = Modifier,
) {
    val padded = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
    ) {
        Text(
            text =
                if (settings.single) {
                    stringResource(R.string.program_length_and_gap)
                } else {
                    stringResource(R.string.program_phase, settings.number)
                },
            style = MaterialTheme.typography.titleLarge,
            modifier = padded.semantics { heading() },
        )
        if (!settings.single) {
            TypedNameField(
                label = R.string.program_phase_name,
                value = settings.name,
                resets = settings.nameResets,
                error = settings.nameError?.let { programNameError(it, PLAN_NAME_MAX_CODE_POINTS) },
                onValueChange = callbacks.onNameChange,
                modifier = padded,
                id = settings.phaseId,
            )
        }
        if (settings.length is PhaseLength.Unknown) {
            Text(stringResource(R.string.program_length_read_only), padded)
        } else {
            LengthChoice(settings, callbacks)
            if (settings.length != PhaseLength.Forever) GapStepper(settings, callbacks, padded)
        }
    }
}

@Composable
private fun GapStepper(
    settings: PhaseSettings,
    callbacks: PhaseCallbacks,
    modifier: Modifier = Modifier,
) {
    val days = settings.gapDays.coerceIn(GAP_DAYS)
    IntStepper(
        label = stringResource(R.string.program_gap),
        value = days,
        min = GAP_DAYS.first,
        max = GAP_DAYS.last,
        valueText =
            if (days == 0) {
                stringResource(R.string.program_gap_none)
            } else {
                pluralStringResource(R.plurals.program_days, days, days)
            },
        onValueChange = { callbacks.onGapChange(settings.phaseId, it) },
        onStep = { callbacks.onGapStep(settings.phaseId, it) },
        modifier = modifier,
    )
}

@Composable
private fun LengthChoice(
    settings: PhaseSettings,
    callbacks: PhaseCallbacks,
) {
    val count = (settings.length as? PhaseLength.Repeat)?.count?.coerceIn(REPEAT_COUNT) ?: REPEAT_COUNT.first
    val lengths =
        listOfNotNull(
            PhaseLength.Once,
            PhaseLength.Repeat(count),
            PhaseLength.Forever.takeIf { settings.foreverAllowed },
        )
    Column {
        Text(
            text = stringResource(R.string.program_length),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
        )
        ExplainedOptions(
            options = lengths.map { lengthOption(it) },
            selectedIndex = lengths.indexOfFirst { it.code == settings.length.code },
            onSelect = {
                if (lengths[it].code != settings.length.code) callbacks.onLengthChange(settings.phaseId, lengths[it])
            },
        )
        if (settings.length is PhaseLength.Repeat) {
            IntStepper(
                label = stringResource(R.string.program_repeat_count),
                value = count,
                min = REPEAT_COUNT.first,
                max = REPEAT_COUNT.last,
                valueText = pluralStringResource(R.plurals.program_times, count, count),
                onValueChange = { callbacks.onLengthChange(settings.phaseId, PhaseLength.Repeat(it)) },
                onStep = { callbacks.onRepeatStep(settings.phaseId, it) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun lengthOption(length: PhaseLength): ExplainedOption =
    when (length) {
        is PhaseLength.Repeat -> {
            ExplainedOption(
                stringResource(R.string.program_length_repeat),
                stringResource(R.string.program_length_repeat_explanation),
            )
        }

        PhaseLength.Forever -> {
            ExplainedOption(
                stringResource(R.string.program_length_forever),
                stringResource(R.string.program_length_forever_explanation),
            )
        }

        else -> {
            ExplainedOption(
                stringResource(R.string.program_length_once),
                stringResource(R.string.program_length_once_explanation),
            )
        }
    }
