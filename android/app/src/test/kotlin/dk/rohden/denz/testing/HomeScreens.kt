package dk.rohden.denz.testing

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.performSemanticsAction

/** Stands for the workout content of the Current view, taller than a phone's screen. */
@Composable
internal fun TallWorkoutContent() {
    Column {
        repeat(TALL_CONTENT_ROWS) { Text(workoutRow(it)) }
    }
}

internal const val TALL_CONTENT_ROWS = 60

internal fun workoutRow(number: Int) = "Workout row $number"

/**
 * Scrolls the Current view, which is first in the tree, past its last content and bottom padding, which scrolling to a
 * node does not reach.
 */
internal fun SemanticsNodeInteractionsProvider.scrollCurrentViewToEnd() {
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))[0]
        .performSemanticsAction(SemanticsActions.ScrollBy) { check(it(0f, FAR)) }
}

private const val FAR = 100_000f
