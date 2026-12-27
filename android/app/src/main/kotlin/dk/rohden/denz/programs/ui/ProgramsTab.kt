package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.ItemMenu
import dk.rohden.denz.designsystem.ItemMenuState
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.StatusPill
import dk.rohden.denz.designsystem.cappedContentWidth

const val PROGRAMS_LIST_TAG = "programs_list"

@Composable
fun ProgramsRoute(
    viewModel: ProgramsViewModel,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    onShare: (file: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnOpen by rememberUpdatedState(onOpen)
    LaunchedEffect(uiState.openProgramId) {
        uiState.openProgramId?.let {
            viewModel.programOpened()
            currentOnOpen(it)
        }
    }
    val currentOnShare by rememberUpdatedState(onShare)
    LaunchedEffect(uiState.sharedFile) {
        uiState.sharedFile?.let {
            currentOnShare(it)
            viewModel.actions.onShared()
        }
    }
    val actions = viewModel.actions
    ProgramsTab(uiState, contentPadding, onOpen, modifier, actions::copy, actions::delete, actions::share)
    uiState.newProgram?.let {
        NewProgramSheet(
            state = it,
            onStartBlank = viewModel::chooseBlank,
            onNameChange = viewModel::changeName,
            onCreate = viewModel::createProgram,
            onDismiss = viewModel::dismissNewProgram,
        )
    }
}

/** The user's programs by lifecycle. */
@Composable
fun ProgramsTab(
    uiState: ProgramsUiState,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    onCopy: (String) -> Unit = {},
    onDelete: (String) -> Unit = {},
    onShare: (String) -> Unit = {},
) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Neither is composed before the programs are there, so that a restored scroll position is not lost.
        if (!uiState.loaded) return@Column
        if (uiState.sections.isEmpty()) {
            Text(
                text = stringResource(R.string.program_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .weight(1f)
                        .cappedContentWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(contentPadding)
                        .padding(24.dp),
            )
        } else {
            ProgramList(
                sections = uiState.sections,
                contentPadding = contentPadding,
                onOpen = onOpen,
                onCopy = onCopy,
                onDelete = onDelete,
                onShare = onShare,
                modifier = Modifier.weight(1f).cappedContentWidth(),
            )
        }
    }
}

@Composable
private fun ProgramList(
    sections: List<ProgramSection>,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDelete: (String) -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState()
    ShowBarsAtContentTop(state)
    LazyColumn(modifier = modifier.testTag(PROGRAMS_LIST_TAG), state = state, contentPadding = contentPadding) {
        sections.forEach { section ->
            item(key = section.group.name, contentType = "group") { GroupHeading(section.group) }
            items(section.rows, key = ProgramListRow::id, contentType = { "program" }) { row ->
                ProgramRowView(
                    row = row,
                    onClick = { onOpen(row.id) },
                    onCopy = { onCopy(row.id) },
                    onDelete = { onDelete(row.id) },
                    onShare = { onShare(row.id) },
                )
            }
        }
    }
}

@Composable
private fun GroupHeading(group: ProgramGroup) {
    val label =
        when (group) {
            ProgramGroup.ACTIVE -> R.string.program_group_active
            ProgramGroup.DRAFTS -> R.string.program_group_drafts
            ProgramGroup.COMPLETED -> R.string.program_group_completed
        }
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun ProgramRowView(
    row: ProgramListRow,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val menu = remember { ItemMenuState() }
    val actionsLabel = stringResource(R.string.item_actions, row.name)
    val actions =
        listOf(
            OverflowAction(stringResource(R.string.action_share), onShare),
            OverflowAction(stringResource(R.string.action_copy), onCopy),
            OverflowAction(stringResource(R.string.action_delete), onDelete),
        )
    Row(modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = actionsLabel,
                    onLongClick = { menu.open = true },
                    onClick = onClick,
                ).padding(start = 24.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            LifecyclePill(row.group)
            Text(
                text =
                    if (row.phases > 1) {
                        pluralStringResource(R.plurals.program_phases, row.phases, row.phases)
                    } else {
                        pluralStringResource(R.plurals.program_days, row.days, row.days)
                    },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ItemMenu(actionsLabel, actions, state = menu)
    }
}

@Composable
private fun LifecyclePill(group: ProgramGroup) {
    when (group) {
        ProgramGroup.ACTIVE -> {
            LifecyclePill(R.string.program_active, R.string.program_active_reason, DenzIcons.StatusProgress)
        }

        ProgramGroup.DRAFTS -> {
            LifecyclePill(R.string.program_draft, R.string.program_draft_reason, DenzIcons.Edit)
        }

        ProgramGroup.COMPLETED -> {
            LifecyclePill(
                R.string.program_completed,
                R.string.program_completed_reason,
                DenzIcons.StatusGoalAchieved,
                FitnessMeaning.GoalAchieved,
            )
        }
    }
}

@Composable
private fun LifecyclePill(
    @StringRes name: Int,
    @StringRes reason: Int,
    icon: DenzIcons,
    meaning: FitnessMeaning = FitnessMeaning.ProgressOnTrack,
) {
    val text = stringResource(name)
    StatusPill(
        meaning = meaning,
        icon = icon,
        name = text,
        detail = PillDetail(text, stringResource(reason)),
        text = text,
    )
}
