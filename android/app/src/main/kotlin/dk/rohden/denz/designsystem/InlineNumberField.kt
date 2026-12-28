package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.withTabularFigures

/**
 * A number edited where it is shown, with buttons to step it. It takes the focus with its text selected. [text] is
 * taken anew when [revision] changes, and what is typed is shown at once.
 */
@Composable
fun InlineNumberField(
    label: String,
    text: String,
    revision: Int,
    error: String?,
    keyboardType: KeyboardType,
    onTextChange: (String) -> Unit,
    onStep: (Int) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var value by
        rememberSaveable(revision, stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
        }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StepButton(DenzIcons.Remove, stringResource(R.string.stepper_decrease, label), enabled = true) { onStep(-1) }
        OutlinedTextField(
            value = value,
            onValueChange = {
                val typed = it.text != value.text
                value = it
                if (typed) onTextChange(it.text)
            },
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 240.dp).focusRequester(focus),
            textStyle = LocalTextStyle.current.withTabularFigures(),
            label = { Text(label) },
            supportingText = error?.let { { Text(it) } },
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            singleLine = true,
        )
        StepButton(DenzIcons.Add, stringResource(R.string.stepper_increase, label), enabled = true) { onStep(1) }
    }
}
