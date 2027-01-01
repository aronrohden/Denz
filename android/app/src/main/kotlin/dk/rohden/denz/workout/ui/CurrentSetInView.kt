package dk.rohden.denz.workout.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.domain.workout.SetProgress
import kotlinx.coroutines.delay

/**
 * Scrolls the value fields of the current set into view above [coveredBottom] when another set becomes current or the
 * window changes its size, and again when something appears above them, so that large text or earlier sets never leave
 * them below the screen. A screen that is restored as it was keeps its scroll position. While the rest
 * [restId] runs, the list shows its panel at the top instead, and the set is brought into view once it is over. To be
 * put on those fields.
 */
@Composable
internal fun Modifier.keepCurrentSetInView(
    listState: LazyListState,
    exercise: WorkoutExerciseModel?,
    coveredBottom: Dp,
    restId: String?,
): Modifier {
    val fields = remember { BringIntoViewRequester() }
    var height by remember { mutableIntStateOf(0) }
    val covered = with(LocalDensity.current) { coveredBottom.toPx() }
    val window = LocalWindowInfo.current.containerSize
    var shownExercise by rememberSaveable { mutableStateOf<String?>(null) }
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    // Not saved: what was brought into view since the screen was composed.
    var broughtHere by remember { mutableStateOf<String?>(null) }
    var rested by remember { mutableStateOf(false) }
    val setId = exercise?.sets?.firstOrNull { it.status == SetProgress.CURRENT }?.id
    // What comes after the first layout, such as the pills of the history, would push the fields down again.
    val above = exercise?.let { listOf(it.name != null, it.hasPills, it.hasNotes, it.plates != null) }
    // Once for each rest, so that a screen restored during it stays where it was.
    var shownRest by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(restId) {
        if (restId == null || restId == shownRest) return@LaunchedEffect
        listState.scrollToItem(0)
        shownRest = restId
    }
    LaunchedEffect(setId, window, above, restId) {
        if (restId != null) {
            rested = true
            return@LaunchedEffect
        }
        val inView = "$setId ${window.width}x${window.height}"
        val restored = inView == shown && inView != broughtHere
        if (exercise == null || setId == null || restored) return@LaunchedEffect
        // Once the panel of the rest has left.
        if (rested) delay(DenzMotion.COMPONENT_MILLIS.toLong())
        rested = false
        // Once the new content has been laid out.
        withFrameNanos {}
        // Another exercise is read from its name down.
        if (shownExercise != null && shownExercise != exercise.id) listState.scrollToItem(0)
        if (listState.layoutInfo.visibleItemsInfo.none { it.key == setId }) {
            listState.scrollToItem(exercise.itemIndexOf(setId))
        }
        withFrameNanos {}
        fields.bringIntoView(Rect(0f, 0f, 1f, height + covered))
        shownExercise = exercise.id
        shown = inView
        broughtHere = inView
    }
    return this then remember(fields) { Modifier.bringIntoViewRequester(fields).onSizeChanged { height = it.height } }
}

/** The rest panel, the header, the pills, the notes, the plate calculator and the read-only notice. */
private const val ROWS_ABOVE_SETS = 6

/** Where the list puts the set [setId]: below the rest panel, the header and what comes before the sets. */
private fun WorkoutExerciseModel.itemIndexOf(setId: String): Int =
    ROWS_ABOVE_SETS + sets.indexOfFirst { it.id == setId }
