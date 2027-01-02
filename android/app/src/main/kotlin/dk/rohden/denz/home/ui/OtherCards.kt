package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.designsystem.DistanceUnitChoice
import dk.rohden.denz.designsystem.NameEditorSheet
import dk.rohden.denz.designsystem.WeightUnitChoice
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit

@Composable
internal fun WelcomeCard(
    onSet: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val setDescription = stringResource(R.string.home_welcome_set_description)
    val laterDescription = stringResource(R.string.home_welcome_later_description)
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.home_welcome_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onLater, modifier = Modifier.semantics { contentDescription = laterDescription }) {
                    Text(stringResource(R.string.home_welcome_later))
                }
                Button(onClick = onSet, modifier = Modifier.semantics { contentDescription = setDescription }) {
                    Text(stringResource(R.string.home_welcome_set))
                }
            }
        }
    }
}

@Composable
internal fun WelcomeSheet(
    welcome: WelcomeUiState,
    actions: WelcomeActions,
    onClose: () -> Unit,
) {
    NameEditorSheet(
        title = stringResource(R.string.home_welcome_sheet_title),
        initialName = welcome.displayName.orEmpty(),
        onNameChange = actions.onNameChange,
        onDismiss = onClose,
    ) {
        WeightUnitChoice(
            title = stringResource(R.string.settings_weight_unit),
            selectedUnit = welcome.weightUnit,
            onSelect = actions.onWeightUnitSelect,
            stackWhenNarrow = true,
        )
        DistanceUnitChoice(
            title = stringResource(R.string.settings_distance_unit),
            selectedUnit = welcome.distanceUnit,
            onSelect = actions.onDistanceUnitSelect,
            stackWhenNarrow = true,
        )
    }
}
