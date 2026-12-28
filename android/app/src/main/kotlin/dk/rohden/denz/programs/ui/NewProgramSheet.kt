package dk.rohden.denz.programs.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet

@Composable
internal fun NewProgramSheet(
    state: NewProgramSheetState,
    callbacks: NewProgramCallbacks,
    onDismiss: () -> Unit,
    catalogue: List<CatalogueRow> = emptyList(),
    own: List<ProgramListRow> = emptyList(),
) {
    DenzBottomSheet(onDismiss) {
        NewProgramContent(state, callbacks, catalogue = catalogue, own = own)
    }
}

/** [catalogue] are the default programs that are offered and [own] the user's programs. */
@Composable
internal fun NewProgramContent(
    state: NewProgramSheetState,
    callbacks: NewProgramCallbacks,
    modifier: Modifier = Modifier,
    catalogue: List<CatalogueRow> = emptyList(),
    own: List<ProgramListRow> = emptyList(),
) {
    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        when (state.step) {
            NewProgramStep.CHOOSE -> {
                SheetTitle(stringResource(R.string.program_new))
                if (catalogue.isNotEmpty()) {
                    SheetChoice(stringResource(R.string.program_from_catalogue), callbacks.onFromCatalogue)
                }
                if (own.isNotEmpty()) {
                    SheetChoice(stringResource(R.string.program_copy_mine), callbacks.onCopyMine)
                }
                SheetChoice(stringResource(R.string.program_import_file), callbacks.onImportFile)
                SheetChoice(stringResource(R.string.program_start_blank), callbacks.onStartBlank)
            }

            NewProgramStep.CATALOGUE -> {
                SheetTitle(stringResource(R.string.program_from_catalogue))
                catalogue.forEach { CatalogueRowView(it, callbacks.onOpenDefault, callbacks.onStartDefault) }
            }

            NewProgramStep.COPY -> {
                SheetTitle(stringResource(R.string.program_copy_mine))
                own.forEach { row -> SheetChoice(row.name) { callbacks.onCopy(row.id) } }
            }

            NewProgramStep.NAME -> {
                SheetTitle(stringResource(R.string.program_start_blank))
                NameEntry(state, callbacks.onNameChange, callbacks.onCreate)
            }
        }
    }
}

@Composable
private fun SheetChoice(
    label: String,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyLarge,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
    )
}

@Composable
private fun SheetTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp).semantics { heading() },
    )
}

@Composable
private fun NameEntry(
    state: NewProgramSheetState,
    onNameChange: (String) -> Unit,
    onCreate: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    var field by remember { mutableStateOf(TextFieldValue(state.name, TextRange(state.name.length))) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = field,
            onValueChange = {
                field = it
                onNameChange(it.text)
            },
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            label = { Text(stringResource(R.string.program_name)) },
            isError = state.nameError != null || state.failed,
            supportingText =
                when {
                    state.nameError != null -> {
                        { Text(programNameError(state.nameError)) }
                    }

                    state.failed -> {
                        { Text(stringResource(R.string.program_save_failed)) }
                    }

                    else -> {
                        null
                    }
                },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onCreate() }),
        )
        Button(onClick = onCreate, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.program_create))
        }
    }
}
