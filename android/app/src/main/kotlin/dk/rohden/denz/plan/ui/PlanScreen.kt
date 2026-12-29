package dk.rohden.denz.plan.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.DenzTabRow
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.PlaceholderList
import dk.rohden.denz.designsystem.UndoPrompt

private enum class PlanTab(
    @StringRes val label: Int,
    /** Null for the tabs with content. */
    @StringRes val placeholder: Int? = null,
) {
    CALENDAR(R.string.plan_tab_calendar),
    PROGRAMS(R.string.plan_tab_programs),
    EXERCISES(R.string.plan_tab_exercises),
    GYMS(R.string.plan_tab_gyms),
}

/** The snackbars that the selected tab asks the Plan screen to show. */
@Immutable
data class PlanPrompts(
    val undo: UndoPrompt? = null,
    val onUndo: (Long) -> Unit = {},
    val onUndoPromptDismiss: (Long) -> Unit = {},
    val message: MessagePrompt? = null,
    val onMessageAction: (Long) -> Unit = {},
    val onMessageDismiss: (Long) -> Unit = {},
)

private fun PlanTab.shown(
    calendar: PlanPrompts,
    exercises: PlanPrompts,
    gyms: PlanPrompts,
    programs: PlanPrompts,
) = when (this) {
    PlanTab.CALENDAR -> calendar
    PlanTab.GYMS -> gyms
    PlanTab.PROGRAMS -> programs
    PlanTab.EXERCISES -> exercises
}

/** The Plan tabs. The top bar's menu and the pinned action belong to the selected tab. */
@Composable
fun PlanScreen(
    onManageMuscleGroups: () -> Unit,
    onManageEquipment: () -> Unit,
    onManageVariations: () -> Unit,
    onNewExercise: () -> Unit,
    exercisesContent: @Composable (PaddingValues) -> Unit,
    onNewGym: () -> Unit,
    gymsContent: @Composable (PaddingValues) -> Unit,
    onNewProgram: () -> Unit,
    programsContent: @Composable (PaddingValues) -> Unit,
    modifier: Modifier = Modifier,
    calendarContent: @Composable (PaddingValues, () -> Unit) -> Unit = { _, _ -> },
    calendarPrompts: PlanPrompts = PlanPrompts(),
    prompts: PlanPrompts = PlanPrompts(),
    gymPrompts: PlanPrompts = PlanPrompts(),
    programPrompts: PlanPrompts = PlanPrompts(),
) {
    var selected by rememberSaveable { mutableStateOf(PlanTab.CALENDAR) }
    val shownPrompts = selected.shown(calendarPrompts, prompts, gymPrompts, programPrompts)
    // Keeps what a tab saved, such as its scroll position, while another tab is shown.
    val tabStates = rememberSaveableStateHolder()
    val exerciseActions =
        listOf(
            OverflowAction(stringResource(R.string.plan_manage_muscle_groups), onManageMuscleGroups),
            OverflowAction(stringResource(R.string.plan_manage_equipment), onManageEquipment),
            OverflowAction(stringResource(R.string.plan_manage_variations), onManageVariations),
        )
    DenzScaffold(
        title = stringResource(R.string.plan_title),
        modifier = modifier,
        overflowActions = if (selected == PlanTab.EXERCISES) exerciseActions else emptyList(),
        undoPrompt = shownPrompts.undo,
        onUndo = shownPrompts.onUndo,
        onUndoPromptDismiss = shownPrompts.onUndoPromptDismiss,
        messagePrompt = shownPrompts.message,
        onMessageAction = shownPrompts.onMessageAction,
        onMessageDismiss = shownPrompts.onMessageDismiss,
        pinnedActions = { PinnedAction(selected, onNewExercise, onNewGym, onNewProgram) },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Column(
            Modifier.fillMaxSize().padding(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
            ),
        ) {
            DenzTabRow(
                labels = PlanTab.entries.map { stringResource(it.label) },
                selectedIndex = selected.ordinal,
                onSelect = { selected = PlanTab.entries[it] },
            )
            Box(Modifier.weight(1f)) {
                val tabPadding = PaddingValues(bottom = padding.calculateBottomPadding())
                tabStates.SaveableStateProvider(selected) {
                    PlanTabContent(
                        tab = selected,
                        contentPadding = tabPadding,
                        onGoToPrograms = { selected = PlanTab.PROGRAMS },
                        calendarContent = calendarContent,
                        programsContent = programsContent,
                        exercisesContent = exercisesContent,
                        gymsContent = gymsContent,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanTabContent(
    tab: PlanTab,
    contentPadding: PaddingValues,
    onGoToPrograms: () -> Unit,
    calendarContent: @Composable (PaddingValues, () -> Unit) -> Unit,
    programsContent: @Composable (PaddingValues) -> Unit,
    exercisesContent: @Composable (PaddingValues) -> Unit,
    gymsContent: @Composable (PaddingValues) -> Unit,
) {
    val placeholder = tab.placeholder
    when {
        tab == PlanTab.CALENDAR -> {
            calendarContent(contentPadding, onGoToPrograms)
        }

        placeholder != null -> {
            PlaceholderList(notice = stringResource(placeholder), contentPadding = contentPadding)
        }

        tab == PlanTab.PROGRAMS -> {
            programsContent(contentPadding)
        }

        tab == PlanTab.GYMS -> {
            gymsContent(contentPadding)
        }

        else -> {
            exercisesContent(contentPadding)
        }
    }
}

@Composable
private fun PinnedAction(
    tab: PlanTab,
    onNewExercise: () -> Unit,
    onNewGym: () -> Unit,
    onNewProgram: () -> Unit,
) {
    when (tab) {
        PlanTab.EXERCISES -> NewItemBar(R.string.exercise_new, onNewExercise)
        PlanTab.GYMS -> NewItemBar(R.string.gym_new, onNewGym)
        PlanTab.PROGRAMS -> NewItemBar(R.string.program_new, onNewProgram)
        PlanTab.CALENDAR -> Unit
    }
}

@Composable
private fun NewItemBar(
    @StringRes label: Int,
    onClick: () -> Unit,
) {
    PinnedActionBar {
        Button(onClick = onClick) { Text(stringResource(label)) }
    }
}
