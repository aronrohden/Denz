package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.data.user.DISPLAY_NAME_MAX_CODE_POINTS
import dk.rohden.denz.data.user.DisplayNameRejection
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.user.displayNameLength

// Keep room for normal editing whitespace, including around a full name of astral characters.
private const val MAX_RETAINED_NAME_LENGTH = 4 * DISPLAY_NAME_MAX_CODE_POINTS

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun NameEditorSheet(
    title: String,
    initialName: String,
    onNameChange: (String) -> DisplayNameResult,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    extraContent: @Composable ColumnScope.() -> Unit = {},
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var rejection by rememberSaveable { mutableStateOf<DisplayNameRejection?>(null) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 16.dp).semantics { heading() },
            )
            OutlinedTextField(
                value = name,
                onValueChange = { input ->
                    when (val result = onNameChange(input)) {
                        is DisplayNameResult.Accepted -> {
                            name = if (input.length <= MAX_RETAINED_NAME_LENGTH) input else result.displayName.orEmpty()
                            rejection = null
                        }

                        is DisplayNameResult.Rejected -> {
                            rejection = result.rejection
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                label = { Text(stringResource(R.string.name_editor_label)) },
                isError = rejection != null,
                supportingText = { EditorSupportingText(rejection, displayNameLength(name)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDismiss() }),
            )
            extraContent()
        }
    }
}

@Composable
private fun EditorSupportingText(
    rejection: DisplayNameRejection?,
    length: Int,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        if (rejection != null) {
            Text(rejection.message(), Modifier.weight(1f))
        }
        Text(stringResource(R.string.name_editor_counter, length, DISPLAY_NAME_MAX_CODE_POINTS))
    }
}

@Composable
private fun DisplayNameRejection.message(): String =
    when (this) {
        DisplayNameRejection.TOO_LONG -> {
            pluralStringResource(
                R.plurals.name_editor_error_too_long,
                DISPLAY_NAME_MAX_CODE_POINTS,
                DISPLAY_NAME_MAX_CODE_POINTS,
            )
        }

        DisplayNameRejection.LINE_BREAK -> {
            stringResource(R.string.name_editor_error_line_break)
        }

        DisplayNameRejection.CONTROL_CHARACTER -> {
            stringResource(R.string.name_editor_error_control_character)
        }
    }
