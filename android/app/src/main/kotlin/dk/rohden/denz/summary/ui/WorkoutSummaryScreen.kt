package dk.rohden.denz.summary.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.AutoFinishNote
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.records.ui.Celebration
import dk.rohden.denz.records.ui.UpdatingRecordsPill

const val SUMMARY_LIST_TAG = "workout_summary_list"

data class SummaryCallbacks(
    val onDone: () -> Unit = {},
    val onEditLog: () -> Unit = {},
    val onReview: () -> Unit = {},
    val onDismissReview: () -> Unit = {},
    val onCelebrated: () -> Unit = {},
)

@Composable
fun WorkoutSummaryRoute(
    viewModel: WorkoutSummaryViewModel,
    onEditLog: () -> Unit,
    onDone: () -> Unit,
    onActive: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val openWorkout by rememberUpdatedState(onActive)
    LaunchedEffect(state.activeId) { state.activeId?.let(openWorkout) }
    WorkoutSummaryScreen(
        state = state,
        callbacks =
            SummaryCallbacks(
                onDone = onDone,
                onEditLog = {
                    viewModel.setCelebrated()
                    onEditLog()
                },
                onReview = {
                    viewModel.markReviewed()
                    viewModel.setCelebrated()
                    onEditLog()
                },
                onDismissReview = viewModel::markReviewed,
                onCelebrated = viewModel::setCelebrated,
            ),
        modifier = modifier,
        bodyCard = {},
    )
}

@Composable
fun WorkoutSummaryScreen(
    state: SummaryUiState,
    callbacks: SummaryCallbacks,
    modifier: Modifier = Modifier,
    bodyCard: @Composable () -> Unit = {},
) {
    // Above the list, so that an entry that is scrolled out and back does not celebrate again.
    val celebration = rememberSummaryCelebration(state, callbacks.onCelebrated)
    val list = rememberLazyListState()
    // Records and what other features provide can arrive above the first entry. A list that has not been scrolled
    // would keep that entry where it is, with the victories out of view above it.
    SideEffect {
        Snapshot.withoutReadObservation {
            if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
        }
    }
    DenzScaffold(
        title = state.name,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = callbacks.onDone,
            )
        },
        pinnedActions = { SummaryActionBar(state.discarded, callbacks) },
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = list,
                modifier = Modifier.cappedContentWidth().fillMaxHeight().testTag(SUMMARY_LIST_TAG),
                contentPadding = padding,
            ) {
                when {
                    state.discarded -> {
                        item(key = "discarded") { Headline(R.string.summary_discarded) }
                    }

                    state.loaded -> {
                        SummarySections.order(state).forEach {
                            section(it, state, callbacks, celebration, bodyCard)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.section(
    section: SummarySection,
    state: SummaryUiState,
    callbacks: SummaryCallbacks,
    celebration: Celebration,
    bodyCard: @Composable () -> Unit,
) {
    when (section) {
        SummarySection.REVIEW_NOTE -> {
            item(key = section) {
                AutoFinishNote(
                    skippedExercises = checkNotNull(state.skippedByAutoFinish),
                    onDismiss = callbacks.onDismissReview,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    onReview = callbacks.onReview,
                    reviewButton = true,
                )
            }
        }

        SummarySection.UPDATING -> {
            item(key = section) {
                state.updatingRecords?.let {
                    UpdatingRecordsPill(it, Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                }
            }
        }

        SummarySection.VICTORIES -> {
            if (state.victories.isNotEmpty()) {
                item(key = section) { VictoryHeader(state.victories.size, state.updatingRecords, celebration) }
                items(state.victories, key = { it.id }) { VictoryEntry(it, state.units, celebration) }
            }
            items(state.achievements, key = { "achievement/${it.id}" }) { AchievementEntry(it, celebration) }
            items(state.goals, key = { "goal/${it.goalId}" }) { GoalProgressEntry(it) }
        }

        SummarySection.NOTHING_LOGGED -> {
            item(key = section) { Headline(R.string.summary_no_sets) }
        }

        SummarySection.WORKOUT_DONE -> {
            item(key = section) { Headline(R.string.summary_workout_done) }
        }

        SummarySection.STATS -> {
            item(key = section) { StatsBlock(state.stats) }
        }

        SummarySection.VOLUME -> {
            item(key = section) { VolumeBlock(state) }
        }

        SummarySection.BODY_CARD -> {
            item(key = section) { bodyCard() }
        }
    }
}

@Composable
private fun Headline(text: Int) =
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.headlineMedium,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .semantics { heading() },
    )

/** A discarded workout has no log to edit. */
@Composable
private fun SummaryActionBar(
    discarded: Boolean,
    callbacks: SummaryCallbacks,
) {
    PinnedActionBar {
        if (!discarded) {
            FilledTonalButton(onClick = callbacks.onEditLog, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.summary_edit_log))
            }
        }
        Button(onClick = callbacks.onDone, modifier = Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.action_done))
        }
    }
}
