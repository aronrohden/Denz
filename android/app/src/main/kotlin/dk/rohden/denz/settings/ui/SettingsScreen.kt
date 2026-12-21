package dk.rohden.denz.settings.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PreferenceChoice
import dk.rohden.denz.designsystem.PreferenceChoiceOption
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit

@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel,
    onNavigateUp: () -> Unit,
    onOpenLicences: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsScreen(
        uiState = uiState,
        onNavigateUp = onNavigateUp,
        onWeightUnitSelect = viewModel::selectWeightUnit,
        onDistanceUnitSelect = viewModel::selectDistanceUnit,
        onThemeSelect = viewModel::selectTheme,
        onOpenLicences = onOpenLicences,
        modifier = modifier,
    )
}

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onNavigateUp: () -> Unit,
    onWeightUnitSelect: (WeightUnit) -> Unit,
    onDistanceUnitSelect: (DistanceUnit) -> Unit,
    onThemeSelect: (ThemePreference) -> Unit,
    onOpenLicences: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = stringResource(R.string.settings_title),
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            val listState = rememberLazyListState()
            ShowBarsAtContentTop(listState)
            LazyColumn(
                modifier =
                    Modifier
                        .cappedContentWidth()
                        .align(Alignment.TopCenter)
                        .testTag(SETTINGS_CONTENT_TAG),
                state = listState,
                contentPadding = padding,
            ) {
                settingsRows(uiState, onWeightUnitSelect, onDistanceUnitSelect, onThemeSelect, onOpenLicences)
            }
        }
    }
}

private fun LazyListScope.settingsRows(
    uiState: SettingsUiState,
    onWeightUnitSelect: (WeightUnit) -> Unit,
    onDistanceUnitSelect: (DistanceUnit) -> Unit,
    onThemeSelect: (ThemePreference) -> Unit,
    onOpenLicences: () -> Unit,
) {
    item {
        SettingsSectionTitle(
            text = stringResource(R.string.settings_section_general),
            modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp),
        )
    }
    weightUnitRow(uiState.weightUnit, onWeightUnitSelect)
    distanceUnitRow(uiState.distanceUnit, onDistanceUnitSelect)
    themeRow(uiState.theme, onThemeSelect)
    aboutSection(uiState.versionName, uiState.versionCode, onOpenLicences)
}

private fun LazyListScope.weightUnitRow(
    selected: WeightUnit,
    onSelect: (WeightUnit) -> Unit,
) {
    item {
        PreferenceChoice(
            title = stringResource(R.string.settings_weight_unit),
            selected = selected,
            choices =
                listOf(
                    PreferenceChoiceOption(WeightUnit.KG, stringResource(R.string.unit_kg)),
                    PreferenceChoiceOption(WeightUnit.LB, stringResource(R.string.unit_lb)),
                ),
            onSelect = onSelect,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(SETTINGS_WEIGHT_ROW_TAG)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

private fun LazyListScope.distanceUnitRow(
    selected: DistanceUnit,
    onSelect: (DistanceUnit) -> Unit,
) {
    item {
        PreferenceChoice(
            title = stringResource(R.string.settings_distance_unit),
            selected = selected,
            choices =
                listOf(
                    PreferenceChoiceOption(DistanceUnit.KM, stringResource(R.string.unit_km)),
                    PreferenceChoiceOption(DistanceUnit.MI, stringResource(R.string.unit_mi)),
                ),
            onSelect = onSelect,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(SETTINGS_DISTANCE_ROW_TAG)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

private fun LazyListScope.themeRow(
    selected: ThemePreference,
    onSelect: (ThemePreference) -> Unit,
) {
    item {
        PreferenceChoice(
            title = stringResource(R.string.settings_theme),
            selected = selected,
            choices =
                listOf(
                    PreferenceChoiceOption(ThemePreference.SYSTEM, stringResource(R.string.theme_system)),
                    PreferenceChoiceOption(ThemePreference.LIGHT, stringResource(R.string.theme_light)),
                    PreferenceChoiceOption(ThemePreference.DARK, stringResource(R.string.theme_dark)),
                ),
            onSelect = onSelect,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(SETTINGS_THEME_ROW_TAG)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

private fun LazyListScope.aboutSection(
    versionName: String,
    versionCode: Int,
    onOpenLicences: () -> Unit,
) {
    item {
        SettingsSectionTitle(
            text = stringResource(R.string.settings_section_about),
            modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp),
        )
    }
    item {
        AboutRow(
            title = stringResource(R.string.settings_version),
            supportingText = stringResource(R.string.settings_version_value, versionName, versionCode),
            modifier = Modifier.semantics(mergeDescendants = true) {},
        )
    }
    item {
        AboutRow(
            title = stringResource(R.string.settings_licences),
            modifier = Modifier.clickable(role = Role.Button, onClick = onOpenLicences),
        )
    }
    item {
        AboutRow(
            title = stringResource(R.string.settings_privacy_policy),
            supportingText = stringResource(R.string.settings_privacy_policy_unavailable),
            enabled = false,
            modifier = Modifier.clickable(enabled = false, role = Role.Button, onClick = {}),
        )
    }
}

@Composable
private fun AboutRow(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    enabled: Boolean = true,
) {
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        modifier = modifier.semantics { heading() },
    )
}

const val SETTINGS_CONTENT_TAG = "settings_content"
const val SETTINGS_WEIGHT_ROW_TAG = "settings_weight_row"
const val SETTINGS_DISTANCE_ROW_TAG = "settings_distance_row"
const val SETTINGS_THEME_ROW_TAG = "settings_theme_row"
