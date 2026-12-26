package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError

/** The fields of one item, scrolling under the top bar and above the keyboard. */
@Composable
internal fun EditorScreen(
    title: String,
    ready: Boolean,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    overflowActions: List<OverflowAction> = emptyList(),
    undoPrompt: UndoPrompt? = null,
    onUndo: (Long) -> Unit = {},
    onUndoPromptDismiss: (Long) -> Unit = {},
    messagePrompt: MessagePrompt? = null,
    onMessageAction: (Long) -> Unit = {},
    onMessageDismiss: (Long) -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    DenzScaffold(
        title = title,
        modifier = modifier,
        navigationIcon = { NavigateUpButton(onNavigateUp) },
        overflowActions = overflowActions,
        undoPrompt = undoPrompt,
        onUndo = onUndo,
        onUndoPromptDismiss = onUndoPromptDismiss,
        messagePrompt = messagePrompt,
        onMessageAction = onMessageAction,
        onMessageDismiss = onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (ready) {
                Column(
                    modifier =
                        Modifier
                            .cappedContentWidth()
                            .align(Alignment.TopCenter)
                            .consumeWindowInsets(padding)
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(padding)
                            .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    content = content,
                )
            }
        }
    }
}

/** A new item starts with the keyboard in this field. */
@Composable
internal fun NameField(
    storedName: String,
    isNew: Boolean,
    error: NameError?,
    @StringRes duplicateArchivedError: Int,
    onNameChange: (String) -> Unit,
) {
    DraftField(
        storedText = storedName,
        label = stringResource(R.string.item_name),
        message = error?.message(duplicateArchivedError),
        maxLength = MAX_RETAINED_NAME_LENGTH,
        onTextChange = onNameChange,
        focusWhenEmpty = isNew,
    )
}

/** A one-line text that is stored as it is typed. [message] says why it is not stored. */
@Composable
internal fun DraftField(
    storedText: String,
    label: String,
    message: String?,
    maxLength: Int,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    focusWhenEmpty: Boolean = false,
    hint: String? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
) {
    // Typed text is shown at once, without the round trip through the view model.
    var text by rememberSaveable { mutableStateOf(storedText) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (focusWhenEmpty && text.isEmpty()) focus.requestFocus() }
    val supporting = message ?: hint
    OutlinedTextField(
        value = text,
        onValueChange = {
            val input = it.take(maxLength)
            if (input != text) {
                text = input
                onTextChange(input)
            }
        },
        modifier =
            modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .semantics { if (message != null) error(message) },
        label = { Text(label) },
        isError = message != null,
        supportingText = supporting?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = capitalization, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}

@Composable
private fun NameError.message(
    @StringRes duplicateArchivedError: Int,
): String =
    when (this) {
        NameError.EMPTY -> {
            stringResource(R.string.item_error_empty)
        }

        NameError.TOO_LONG -> {
            pluralStringResource(R.plurals.item_error_too_long, NAME_MAX_CODE_POINTS, NAME_MAX_CODE_POINTS)
        }

        NameError.INVALID_CHARACTERS -> {
            stringResource(R.string.item_error_invalid_characters)
        }

        NameError.DUPLICATE -> {
            stringResource(R.string.item_error_duplicate)
        }

        NameError.DUPLICATE_ARCHIVED -> {
            stringResource(duplicateArchivedError)
        }
    }
