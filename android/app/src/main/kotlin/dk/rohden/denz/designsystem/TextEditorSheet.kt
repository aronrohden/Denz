package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

/** A text in a sheet, handed on while it is typed. It is one line unless [multiline]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorSheet(
    title: String,
    label: String,
    initialText: String,
    /** More than any valid text needs, so that a huge paste is not kept. */
    maxTypedLength: Int,
    error: @Composable (String) -> String?,
    onTextChange: (String) -> Unit,
    onDismiss: () -> Unit,
    multiline: Boolean = false,
) {
    var typed by rememberSaveable { mutableStateOf(initialText) }
    val message = error(typed)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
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
                value = typed,
                onValueChange = {
                    if (it.length <= maxTypedLength) {
                        typed = it
                        onTextChange(it)
                    }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                label = { Text(label) },
                isError = message != null,
                supportingText = message?.let { { Text(it) } },
                singleLine = !multiline,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = if (multiline) ImeAction.Default else ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { onDismiss() }),
            )
        }
    }
}
