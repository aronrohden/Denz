package dk.rohden.denz.settings.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.R
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.DistanceUnitChoice
import dk.rohden.denz.designsystem.IntStepper
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.PreferenceChoice
import dk.rohden.denz.designsystem.PreferenceChoiceOption
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.WeightUnitChoice
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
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
        onPbMinRepsSelect = viewModel::selectPbMinRepsDefault,
        onOpenLicences = onOpenLicences,
        modifier = modifier,
        defaultContent =
            DefaultContentActions(
                onShowExercisesChange = viewModel.defaultContent::showExercises,
                onShowProgramsChange = viewModel.defaultContent::showPrograms,
                onRestore = viewModel.defaultContent::restore,
                onUndo = viewModel.defaultContent::undoRestore,
                onUndoPromptDismiss = viewModel.defaultContent::restorePromptHandled,
                onMessageDismiss = viewModel.defaultContent::failureHandled,
            ),
    )
}

/** What the Default content section can do. */
data class DefaultContentActions(
    val onShowExercisesChange: (Boolean) -> Unit = {},
    val onShowProgramsChange: (Boolean) -> Unit = {},
    val onRestore: () -> Unit = {},
    val onUndo: (Long) -> Unit = {},
    val onUndoPromptDismiss: (Long) -> Unit = {},
    val onMessageDismiss: (Long) -> Unit = {},
)

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onNavigateUp: () -> Unit,
    onWeightUnitSelect: (WeightUnit) -> Unit,
    onDistanceUnitSelect: (DistanceUnit) -> Unit,
    onThemeSelect: (ThemePreference) -> Unit,
    onOpenLicences: () -> Unit,
    onPbMinRepsSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    defaultContent: DefaultContentActions = DefaultContentActions(),
) {
    val context = LocalContext.current
    var noBrowser by rememberSaveable { mutableStateOf(false) }
    val openPrivacyPolicy = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, BuildConfig.PRIVACY_POLICY_URL.toUri()))
        } catch (_: ActivityNotFoundException) {
            noBrowser = true
        }
    }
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
        messagePrompt = uiState.messagePrompt ?: MessagePrompt(0, R.string.settings_no_browser).takeIf { noBrowser },
        onMessageDismiss = {
            if (it == 0L) noBrowser = false else defaultContent.onMessageDismiss(it)
        },
        undoPrompt = uiState.undoPrompt,
        onUndo = defaultContent.onUndo,
        onUndoPromptDismiss = defaultContent.onUndoPromptDismiss,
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
                settingsRows(uiState, onWeightUnitSelect, onDistanceUnitSelect, onThemeSelect)
                planningSection(uiState.pbMinRepsDefault, onPbMinRepsSelect)
                defaultContentSection(uiState, defaultContent)
                aboutSection(uiState.versionName, uiState.versionCode, onOpenLicences, openPrivacyPolicy)
            }
        }
    }
}

private fun LazyListScope.settingsRows(
    uiState: SettingsUiState,
    onWeightUnitSelect: (WeightUnit) -> Unit,
    onDistanceUnitSelect: (DistanceUnit) -> Unit,
    onThemeSelect: (ThemePreference) -> Unit,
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
}

private fun LazyListScope.weightUnitRow(
    selected: WeightUnit,
    onSelect: (WeightUnit) -> Unit,
) {
    item {
        WeightUnitChoice(
            title = stringResource(R.string.settings_weight_unit),
            selectedUnit = selected,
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
        DistanceUnitChoice(
            title = stringResource(R.string.settings_distance_unit),
            selectedUnit = selected,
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

private fun LazyListScope.planningSection(
    pbMinReps: Int,
    onPbMinRepsSelect: (Int) -> Unit,
) {
    item {
        SettingsSectionTitle(
            text = stringResource(R.string.settings_section_planning),
            modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp),
        )
    }
    item {
        IntStepper(
            label = stringResource(R.string.settings_pb_min_reps),
            value = pbMinReps,
            min = PB_MIN_REPS.first,
            max = PB_MIN_REPS.last,
            valueText = pbMinReps.toString(),
            onValueChange = onPbMinRepsSelect,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(SETTINGS_PB_MIN_REPS_ROW_TAG)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            supportingText = stringResource(R.string.settings_pb_min_reps_supporting),
        )
    }
}

private fun LazyListScope.aboutSection(
    versionName: String,
    versionCode: Int,
    onOpenLicences: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
) {
    item {
        SettingsSectionTitle(
            text = stringResource(R.string.settings_section_about),
            modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp),
        )
    }
    item {
        SettingsRow(
            title = stringResource(R.string.settings_version),
            supportingText = stringResource(R.string.settings_version_value, versionName, versionCode),
            modifier = Modifier.semantics(mergeDescendants = true) {},
        )
    }
    item {
        SettingsRow(
            title = stringResource(R.string.settings_licences),
            modifier = Modifier.clickable(role = Role.Button, onClick = onOpenLicences),
        )
    }
    item {
        // Compose has no link role, so the icon's description and the click label say that this is a link.
        SettingsRow(
            title = stringResource(R.string.settings_privacy_policy),
            modifier =
                Modifier.clickable(
                    onClickLabel = stringResource(R.string.settings_link_action),
                    onClick = onOpenPrivacyPolicy,
                ),
            trailingContent = {
                Icon(
                    painter = painterResource(DenzIcons.OpenInBrowser.drawable),
                    contentDescription = stringResource(R.string.settings_link_description),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
    }
}

@Composable
internal fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    trailingContent: @Composable () -> Unit = {},
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (supportingText != null) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailingContent()
    }
}

@Composable
internal fun SettingsSectionTitle(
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
const val SETTINGS_PB_MIN_REPS_ROW_TAG = "settings_pb_min_reps_row"
