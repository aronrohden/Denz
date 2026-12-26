package dk.rohden.denz.plan.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PlaceholderList

private enum class PlanTab(
    @StringRes val label: Int,
    /** Null for the tab with content. */
    @StringRes val placeholder: Int? = null,
) {
    CALENDAR(R.string.plan_tab_calendar, R.string.plan_calendar_placeholder),
    PROGRAMS(R.string.plan_tab_programs, R.string.plan_programs_placeholder),
    EXERCISES(R.string.plan_tab_exercises),
    GYMS(R.string.plan_tab_gyms, R.string.plan_gyms_placeholder),
}

/** The Plan tabs. The top bar's menu belongs to the selected tab. */
@Composable
fun PlanScreen(
    onManageMuscleGroups: () -> Unit,
    onManageEquipment: () -> Unit,
    onManageVariations: () -> Unit,
    exercisesContent: @Composable (PaddingValues) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selected by rememberSaveable { mutableStateOf(PlanTab.EXERCISES) }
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
                    val placeholder = selected.placeholder
                    if (placeholder == null) {
                        exercisesContent(tabPadding)
                    } else {
                        PlaceholderList(notice = stringResource(placeholder), contentPadding = tabPadding)
                    }
                }
            }
        }
    }
}
