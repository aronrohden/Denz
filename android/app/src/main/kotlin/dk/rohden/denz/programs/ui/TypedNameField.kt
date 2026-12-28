package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization

/**
 * A name or note that is stored while it is typed. Typed text is shown at once, without the round trip through the view
 * model, until [id] or [resets] change, after which the field shows [value] again.
 */
@Composable
internal fun TypedNameField(
    @StringRes label: Int,
    value: String,
    resets: Int,
    error: String?,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    id: String = "",
    multiline: Boolean = false,
) {
    val focusManager = LocalFocusManager.current
    // Null until something is typed, so that the field follows a stored name that arrives after its reset.
    var typed by rememberSaveable(id, resets) { mutableStateOf<String?>(null) }
    val text = typed ?: value
    OutlinedTextField(
        value = text,
        onValueChange = {
            if (it != text) {
                typed = it
                onValueChange(it)
            }
        },
        modifier = modifier,
        label = { Text(stringResource(label)) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = !multiline,
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (multiline) ImeAction.Default else ImeAction.Done,
            ),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}
