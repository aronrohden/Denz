package dk.rohden.denz.portable.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.StatusIcon
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.portable.InvalidCategory
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.UnitType

/** Everything from the file is shown as plain text. */
@Composable
fun ImportScreen(
    uiState: ImportUiState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stage = uiState.stage
    DenzScaffold(
        title = stringResource(R.string.import_title),
        modifier = modifier,
        navigationIcon = { DenzIconButton(DenzIcons.Close.drawable, stringResource(R.string.import_close), onClose) },
        pinnedActions = {
            PinnedActionBar {
                Button(onClick = onClose) {
                    Text(
                        stringResource(
                            if (stage is ImportStage.Reading) R.string.action_cancel else R.string.action_close,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier =
                    Modifier
                        .cappedContentWidth()
                        .align(Alignment.TopCenter)
                        .verticalScroll(rememberScrollState())
                        .padding(padding)
                        .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (stage) {
                    is ImportStage.Reading -> if (stage.showsProgress) ReadingProgress()
                    is ImportStage.Accepted -> Text(stage.name, style = MaterialTheme.typography.titleLarge)
                    is ImportStage.Refused -> Refusal(stage.error)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ReadingProgress() {
    CircularProgressIndicator()
    Text(stringResource(R.string.import_reading), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun ColumnScope.Refusal(error: PortableError) {
    StatusIcon(FitnessMeaning.Missed, DenzIcons.Warning.drawable, stringResource(R.string.import_refused))
    Text(
        text = stringResource(error.message()),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

private fun PortableError.message(): Int =
    when (this) {
        PortableError.CannotOpen -> R.string.import_cannot_open
        PortableError.TooLarge -> R.string.import_too_large
        PortableError.NotDenz -> R.string.import_not_denz
        PortableError.Damaged -> R.string.import_damaged
        PortableError.NewerVersion -> R.string.import_newer_version
        is PortableError.Invalid -> category.message()
        is PortableError.UnsupportedUnit -> type.unsupportedMessage()
    }

private fun InvalidCategory.message(): Int =
    when (this) {
        InvalidCategory.STRUCTURE -> R.string.import_invalid_structure
        InvalidCategory.LIMIT -> R.string.import_too_large
        InvalidCategory.REFERENCE -> R.string.import_invalid_reference
        InvalidCategory.CODE -> R.string.import_invalid_code
        InvalidCategory.RANGE -> R.string.import_invalid_range
        InvalidCategory.TEXT -> R.string.import_invalid_text
    }

private fun UnitType.unsupportedMessage(): Int =
    when (this) {
        UnitType.EXERCISE -> R.string.import_unsupported_exercise
        UnitType.EXERCISE_BLOCK -> R.string.import_unsupported_exercise_block
        UnitType.SESSION -> R.string.import_unsupported_session
        UnitType.ROUTINE -> R.string.import_unsupported_routine
        UnitType.PROGRAM -> R.string.import_unsupported_program
        UnitType.GYM -> R.string.import_unsupported_gym
    }
