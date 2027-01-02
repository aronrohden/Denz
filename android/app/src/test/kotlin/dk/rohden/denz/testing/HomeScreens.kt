package dk.rohden.denz.testing

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.performSemanticsAction
import dk.rohden.denz.data.workout.PendingReview

/** Review notes as the workout content of the Current view, taller than a phone's screen. */
internal fun tallWorkoutContent() = List(TALL_CONTENT_ROWS) { PendingReview("review-$it", workoutRow(it), 1) }

internal const val TALL_CONTENT_ROWS = 20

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
