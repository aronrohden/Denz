package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.PillSpec

@Composable
internal fun EditorPills(uiState: ExerciseEditorUiState) {
    val pills = exercisePills(incomplete = uiState.options.isEmpty(), unsupported = uiState.unsupported)
    if (pills.isNotEmpty()) PillRow(pills)
}

/** What needs saying about an exercise; a tap on a pill explains it. */
@Composable
internal fun exercisePills(
    incomplete: Boolean,
    unsupported: Boolean,
    archived: Boolean = false,
): List<PillSpec> =
    listOfNotNull(
        if (incomplete) {
            pill(
                FitnessMeaning.Missed,
                DenzIcons.Warning,
                R.string.exercise_incomplete,
                R.string.exercise_incomplete_reason,
            )
        } else {
            null
        },
        if (unsupported) {
            pill(
                FitnessMeaning.Missed,
                DenzIcons.UpdateNeeded,
                R.string.exercise_unsupported,
                R.string.exercise_unsupported_reason,
            )
        } else {
            null
        },
        if (archived) {
            pill(
                FitnessMeaning.ProgressOnTrack,
                DenzIcons.Archived,
                R.string.exercise_archived,
                R.string.exercise_archived_reason,
            )
        } else {
            null
        },
    )

@Composable
private fun pill(
    meaning: FitnessMeaning,
    icon: DenzIcons,
    @StringRes name: Int,
    @StringRes reason: Int,
): PillSpec {
    val label = stringResource(name)
    return PillSpec(meaning, icon, label, PillDetail(label, stringResource(reason)), text = label)
}
