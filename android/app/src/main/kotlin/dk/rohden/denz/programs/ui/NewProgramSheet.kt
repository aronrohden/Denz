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
    onStartBlank: () -> Unit,
    onNameChange: (String) -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    DenzBottomSheet(onDismiss) {
        NewProgramContent(state, onStartBlank, onNameChange, onCreate)
    }
}

@Composable
internal fun NewProgramContent(
    state: NewProgramSheetState,
    onStartBlank: () -> Unit,
    onNameChange: (String) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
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
                Text(
                    text = stringResource(R.string.program_start_blank),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClick = onStartBlank)
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }

            NewProgramStep.NAME -> {
                SheetTitle(stringResource(R.string.program_start_blank))
                NameEntry(state, onNameChange, onCreate)
            }
        }
    }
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
