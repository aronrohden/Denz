package dk.rohden.denz.settings.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DurationEntry
import dk.rohden.denz.designsystem.DurationStepper
import dk.rohden.denz.domain.workout.AUTO_FINISH_TIMEOUTS
import dk.rohden.denz.domain.workout.AUTO_FINISH_TIMEOUT_STEP
import dk.rohden.denz.domain.workout.AutoFinishSettings
import java.time.Duration
import kotlin.math.roundToInt

private const val MINUTES_PER_HOUR = 60

/** What the Workout section can do. */
data class WorkoutSettingsActions(
    val onAfterInactivityChange: (Boolean) -> Unit = {},
    val onTimeoutChange: (Duration) -> Unit = {},
    val onAtMidnightChange: (Boolean) -> Unit = {},
    val onNewStartChange: (Boolean) -> Unit = {},
    val onKeepScreenOnChange: (Boolean) -> Unit = {},
    val onSetDoneHapticsChange: (Boolean) -> Unit = {},
    val onRestEndVibrateChange: (Boolean) -> Unit = {},
    val onRestEndSoundChange: (Boolean) -> Unit = {},
)

internal fun LazyListScope.workoutSection(
    uiState: SettingsUiState,
    actions: WorkoutSettingsActions,
) {
    val autoFinish: AutoFinishSettings = uiState.autoFinish
    item {
        SettingsSectionTitle(
            text = stringResource(R.string.settings_section_workout),
            modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp),
        )
    }
    switchRow(
        title = R.string.settings_auto_finish_inactivity,
        supportingText = R.string.settings_auto_finish_inactivity_supporting,
        checked = autoFinish.afterInactivity,
        tag = SETTINGS_AFTER_INACTIVITY_ROW_TAG,
        onChange = actions.onAfterInactivityChange,
    )
    item { TimeoutStepper(autoFinish.timeout, autoFinish.afterInactivity, actions.onTimeoutChange) }
    switchRow(
        title = R.string.settings_auto_finish_midnight,
        supportingText = R.string.settings_auto_finish_midnight_supporting,
        checked = autoFinish.atMidnight,
        tag = SETTINGS_AT_MIDNIGHT_ROW_TAG,
        onChange = actions.onAtMidnightChange,
    )
    switchRow(
        title = R.string.settings_auto_finish_new_start,
        supportingText = R.string.settings_auto_finish_new_start_supporting,
        checked = autoFinish.onNewStart,
        tag = SETTINGS_NEW_START_ROW_TAG,
        onChange = actions.onNewStartChange,
    )
    switchRow(
        title = R.string.settings_keep_screen_on,
        supportingText = R.string.settings_this_device_only,
        checked = uiState.keepScreenOnDuringWorkouts,
        tag = SETTINGS_KEEP_SCREEN_ON_ROW_TAG,
        onChange = actions.onKeepScreenOnChange,
    )
    switchRow(
        title = R.string.settings_set_done_haptics,
        supportingText = R.string.settings_this_device_only,
        checked = uiState.setDoneHaptics,
        tag = SETTINGS_HAPTICS_ROW_TAG,
        onChange = actions.onSetDoneHapticsChange,
    )
    switchRow(
        title = R.string.settings_rest_end_vibrate,
        supportingText = R.string.settings_this_device_only,
        checked = uiState.restEndVibrate,
        tag = SETTINGS_REST_VIBRATE_ROW_TAG,
        onChange = actions.onRestEndVibrateChange,
    )
    switchRow(
        title = R.string.settings_rest_end_sound,
        supportingText = R.string.settings_this_device_only,
        checked = uiState.restEndSound,
        tag = SETTINGS_REST_SOUND_ROW_TAG,
        onChange = actions.onRestEndSoundChange,
    )
}

private fun LazyListScope.switchRow(
    title: Int,
    supportingText: Int,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    item {
        SettingsRow(
            title = stringResource(title),
            supportingText = stringResource(supportingText),
            modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange).testTag(tag),
            trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        )
    }
}

@Composable
private fun TimeoutStepper(
    timeout: Duration,
    enabled: Boolean,
    onChange: (Duration) -> Unit,
) {
    val step = AUTO_FINISH_TIMEOUT_STEP.toMinutes().toInt()
    val minutes = timeout.toMinutes().toInt()
    val hours = minutes / MINUTES_PER_HOUR
    val rest = minutes % MINUTES_PER_HOUR
    val spokenHours = pluralStringResource(R.plurals.duration_hours_spoken, hours, hours)
    val spokenRest = pluralStringResource(R.plurals.exercise_cooldown_minutes, rest, rest)
    DurationStepper(
        label = stringResource(R.string.settings_auto_finish_timeout),
        value = minutes,
        min =
            AUTO_FINISH_TIMEOUTS.start
                .toMinutes()
                .toInt(),
        max =
            AUTO_FINISH_TIMEOUTS.endInclusive
                .toMinutes()
                .toInt(),
        valueText =
            when {
                hours == 0 -> stringResource(R.string.duration_minutes, rest)
                rest == 0 -> stringResource(R.string.duration_hours, hours)
                else -> stringResource(R.string.duration_hours_minutes, hours, rest)
            },
        spokenValue =
            when {
                hours == 0 -> spokenRest
                rest == 0 -> spokenHours
                else -> stringResource(R.string.exercise_cooldown_spoken, spokenHours, spokenRest)
            },
        onValueChange = { onChange(Duration.ofMinutes((it.toDouble() / step).roundToInt() * step.toLong())) },
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(SETTINGS_TIMEOUT_ROW_TAG)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        step = step,
        entry =
            DurationEntry(
                label = stringResource(R.string.stepper_enter_minutes),
                format = { it.toString() },
                parse = { it.trim().toIntOrNull() },
            ),
        enabled = enabled,
    )
}

const val SETTINGS_AFTER_INACTIVITY_ROW_TAG = "settings_after_inactivity_row"
const val SETTINGS_TIMEOUT_ROW_TAG = "settings_timeout_row"
const val SETTINGS_AT_MIDNIGHT_ROW_TAG = "settings_at_midnight_row"
const val SETTINGS_NEW_START_ROW_TAG = "settings_new_start_row"
const val SETTINGS_KEEP_SCREEN_ON_ROW_TAG = "settings_keep_screen_on_row"
const val SETTINGS_HAPTICS_ROW_TAG = "settings_haptics_row"
const val SETTINGS_REST_VIBRATE_ROW_TAG = "settings_rest_vibrate_row"
const val SETTINGS_REST_SOUND_ROW_TAG = "settings_rest_sound_row"
