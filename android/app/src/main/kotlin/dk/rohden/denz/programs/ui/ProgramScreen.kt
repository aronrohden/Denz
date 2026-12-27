package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth

const val PROGRAM_ITEMS_TAG = "program_items"

private const val NAME_KEY = "name"

@Composable
fun ProgramRoute(
    viewModel: ProgramEditorViewModel,
    onNavigateUp: () -> Unit,
    onMissing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnMissing by rememberUpdatedState(onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) currentOnMissing() }
    DisposableEffect(viewModel) { onDispose { viewModel.flush() } }
    ProgramScreen(uiState, onNavigateUp, viewModel::changeName, viewModel::dismissMessage, modifier)
}

/** A program with its days listed directly. */
@Composable
fun ProgramScreen(
    uiState: ProgramUiState,
    onNavigateUp: () -> Unit,
    onNameChange: (String) -> Unit,
    onMessageDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = uiState.title,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        messagePrompt = uiState.message,
        onMessageDismiss = onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (!uiState.loaded || uiState.missing) return@Box
            val listState = rememberLazyListState()
            ShowBarsAtContentTop(listState)
            LazyColumn(
                modifier = Modifier.cappedContentWidth().align(Alignment.TopCenter).testTag(PROGRAM_ITEMS_TAG),
                state = listState,
                contentPadding = padding,
            ) {
                item(key = NAME_KEY, contentType = NAME_KEY) { NameField(uiState, onNameChange) }
                items(uiState.items, key = ProgramItem::key, contentType = { it::class }) {
                    when (it) {
                        is ProgramItem.Day -> DayHeading(it)
                        is ProgramItem.Session -> SessionRow(it)
                    }
                }
            }
        }
    }
}

@Composable
private fun NameField(
    uiState: ProgramUiState,
    onNameChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    // Typed text is shown at once, without the round trip through the view model.
    var text by rememberSaveable(uiState.nameResets) { mutableStateOf(uiState.name) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            if (it != text) {
                text = it
                onNameChange(it)
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        label = { Text(stringResource(R.string.program_name)) },
        isError = uiState.nameError != null,
        supportingText = uiState.nameError?.let { { Text(programNameError(it)) } },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}

@Composable
private fun DayHeading(day: ProgramItem.Day) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)) {
        Text(
            text = stringResource(R.string.program_day, day.number),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        if (day.rest) {
            Text(
                text = stringResource(R.string.program_rest_day),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SessionRow(session: ProgramItem.Session) {
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Text(
            text = session.name ?: stringResource(R.string.program_session, session.number),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text =
                if (session.exercises == 0) {
                    stringResource(R.string.program_no_exercises)
                } else {
                    pluralStringResource(R.plurals.program_exercises, session.exercises, session.exercises)
                },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
