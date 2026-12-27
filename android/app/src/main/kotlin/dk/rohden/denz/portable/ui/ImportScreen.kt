package dk.rohden.denz.portable.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.StatusIcon
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.designsystem.denzIcon
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.portable.data.GymLine
import dk.rohden.denz.portable.data.ItemCount
import dk.rohden.denz.portable.data.PreviewLine

/** Everything from the file is shown as plain text. */
@Composable
fun ImportScreen(
    uiState: ImportUiState,
    actions: ImportActions,
    modifier: Modifier = Modifier,
) {
    val stage = uiState.stage
    DenzScaffold(
        title = stringResource(R.string.import_title),
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(DenzIcons.Close.drawable, stringResource(R.string.import_close), actions.onClose)
        },
        pinnedActions = { PinnedActionBar { Buttons(stage, actions) } },
        undoPrompt = uiState.undoPrompt,
        onUndo = actions.onUndo,
        onUndoPromptDismiss = actions.onUndoPromptDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.cappedContentWidth().align(Alignment.TopCenter),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (stage) {
                    is ImportStage.Reading -> {
                        if (stage.showsProgress) item { Progress(R.string.import_reading) }
                    }

                    is ImportStage.Preview -> {
                        if (stage.contentChanged) item { Notice(PortableError.ContentChanged.message()) }
                        preview(stage.preview)
                    }

                    is ImportStage.Saving -> {
                        if (stage.showsProgress) item { Progress(R.string.import_saving) }
                        preview(stage.preview)
                    }

                    is ImportStage.Done -> {
                        item { Done(stage) }
                    }

                    is ImportStage.Refused -> {
                        item {
                            StatusIcon(
                                FitnessMeaning.Missed,
                                DenzIcons.Warning.drawable,
                                stringResource(R.string.import_refused),
                            )
                        }
                        item { Notice(stage.error.message()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Buttons(
    stage: ImportStage,
    actions: ImportActions,
) {
    when (stage) {
        is ImportStage.Reading -> {
            Button(actions.onClose) { Text(stringResource(R.string.action_cancel)) }
        }

        is ImportStage.Preview -> {
            OutlinedButton(actions.onClose) { Text(stringResource(R.string.action_cancel)) }
            Button(actions.onImport) { Text(stringResource(R.string.import_action)) }
        }

        // Saving cannot be cancelled, so nothing offers it.
        is ImportStage.Saving -> {
            Button(onClick = {}, enabled = false) { Text(stringResource(R.string.import_action)) }
        }

        is ImportStage.Done -> {
            if (!stage.undone) {
                val open =
                    when {
                        stage.isGym -> actions.onOpenGym
                        stage.isProgram -> actions.onOpenProgram
                        else -> actions.onOpen
                    }
                OutlinedButton({ open(stage.rootId) }) { Text(stringResource(R.string.action_open)) }
            }
            Button(actions.onClose) { Text(stringResource(R.string.action_done)) }
        }

        is ImportStage.Refused -> {
            Button(actions.onClose) { Text(stringResource(R.string.action_close)) }
        }
    }
}

private fun LazyListScope.preview(preview: ImportPreview) {
    item { Header(preview) }
    lines(R.string.import_adds, preview.adds)
    lines(R.string.import_uses, preview.uses)
}

private fun LazyListScope.lines(
    title: Int,
    lines: List<PreviewLine>,
) {
    if (lines.isEmpty()) return
    item {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth().semantics { heading() },
        )
    }
    items(lines) {
        Text(
            text = it.text(),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PreviewLine.text(): String =
    when (this) {
        is ItemCount -> {
            pluralStringResource(label, count, formatted(count))
        }

        is GymLine -> {
            equipmentTypes?.let { pluralStringResource(R.plurals.import_adds_gym, it, name, formatted(it)) }
                ?: stringResource(R.string.import_adds_gym_everything, name)
        }
    }

@Composable
private fun formatted(count: Int): String = formatNumber(count.toBigDecimal(), LocalRegionalSettings.current.locale)

@Composable
private fun Header(preview: ImportPreview) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        preview.icon?.let {
            Icon(painterResource(it.denzIcon.drawable), contentDescription = null, Modifier.size(40.dp))
        }
        Column {
            Text(preview.name, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(preview.typeLabel), style = MaterialTheme.typography.bodyMedium)
            preview.credit?.let {
                Text(stringResource(R.string.import_credit, it), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Progress(label: Int) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Done(stage: ImportStage.Done) =
    Notice(
        when {
            stage.undone -> stringResource(R.string.import_undone)
            stage.undoFailed -> stringResource(R.string.import_undo_failed)
            else -> stringResource(R.string.import_done, stage.name)
        },
    )

@Composable
private fun Notice(message: Int) = Notice(stringResource(message))

@Composable
private fun Notice(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
