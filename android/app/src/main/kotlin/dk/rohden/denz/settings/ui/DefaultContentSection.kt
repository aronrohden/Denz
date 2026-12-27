package dk.rohden.denz.settings.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R

internal fun LazyListScope.defaultContentSection(
    uiState: SettingsUiState,
    actions: DefaultContentActions,
) {
    item {
        SettingsSectionTitle(
            text = stringResource(R.string.settings_section_default_content),
            modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp),
        )
    }
    item {
        SwitchRow(
            title = stringResource(R.string.settings_show_default_exercises),
            supportingText = stringResource(R.string.settings_show_default_exercises_supporting),
            checked = uiState.showDefaultExercises,
            onCheckedChange = actions.onShowExercisesChange,
        )
    }
    if (uiState.offersDefaultPrograms) {
        item {
            SwitchRow(
                title = stringResource(R.string.settings_show_default_programs),
                supportingText = stringResource(R.string.settings_show_default_programs_supporting),
                checked = uiState.showDefaultPrograms,
                onCheckedChange = actions.onShowProgramsChange,
            )
        }
    }
    item {
        SettingsRow(
            title = stringResource(R.string.settings_restore_defaults),
            supportingText = stringResource(R.string.settings_restore_defaults_supporting),
            modifier = Modifier.clickable(role = Role.Button, onClick = actions.onRestore),
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    supportingText: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsRow(
        title = title,
        supportingText = supportingText,
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    )
}
