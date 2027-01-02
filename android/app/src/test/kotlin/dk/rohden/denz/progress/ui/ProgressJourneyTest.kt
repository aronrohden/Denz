package dk.rohden.denz.progress.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavDestination.Companion.hasRoute
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.navigation.AllExercisesRoute
import dk.rohden.denz.navigation.HomeRoute
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.MuscleGroupEditorRoute
import dk.rohden.denz.navigation.TrendDestination
import dk.rohden.denz.navigation.WorkoutSummaryRoute
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import org.junit.Test

/** Home's Progress view over the app's own storage, signed out and with no network. */
internal class ProgressJourneyTest : WorkoutFlowBase() {
    @Test
    fun aFinishedSetShowsInThisWeekAndItsMuscleOpensTheEditorAndBack() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        startQuickWithSets(1)
        rule.runOnIdle { workouts.store.apply(CompleteSet("added-0", SetValues(10, 100.0))) }
        awaitStored { statuses() == listOf(SetStatus.Known.COMPLETED) }
        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<WorkoutSummaryRoute>() == true }
        awaitText(string(R.string.summary_sets))
        rule.onNodeWithText(string(R.string.action_done)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<HomeRoute>() == true }

        rule.onNodeWithText(string(R.string.home_view_progress)).performClick()
        awaitStored { rule.onAllNodes(hasText("Chest")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Chest").performClick()

        awaitStored { navController.currentDestination?.hasRoute<MuscleGroupEditorRoute>() == true }
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<HomeRoute>() == true }
        awaitStored { rule.onAllNodes(hasText("Chest")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Chest").assertTextContains("1 set", substring = true)

        openTrendAndItsWorkoutAndBack()
    }

    private fun openTrendAndItsWorkoutAndBack() {
        progressList().performScrollToNode(hasText("Barbell Bench press"))
        rule.onNodeWithText("Barbell Bench press").performClick()
        awaitStored { navController.currentDestination?.hasRoute<TrendDestination>() == true }
        // A US region reads the stored kilograms in pounds.
        awaitText("Latest: 293.9 lb")

        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("293.9 lb") and hasClickAction())
        rule.onNode(hasText("293.9 lb") and hasClickAction()).performClick()
        awaitStored { navController.currentDestination?.hasRoute<LogDetailRoute>() == true }
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<TrendDestination>() == true }

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<HomeRoute>() == true }
        progressList().performScrollToNode(hasText(string(R.string.progress_all_exercises)))
        rule.onNodeWithText(string(R.string.progress_all_exercises)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<AllExercisesRoute>() == true }

        pickInAllExercisesAndBack()
    }

    private fun pickInAllExercisesAndBack() {
        awaitText("Barbell Bench press")
        rule.onNode(hasSetTextAction()).performTextInput("press bench")
        awaitText("Barbell Bench press")
        rule.onNodeWithText("Barbell Bench press").performClick()
        awaitText("Latest: 293.9 lb")

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitStored { rule.onAllNodes(hasText("Latest: 293.9 lb")).fetchSemanticsNodes().isEmpty() }
        rule.onNode(hasSetTextAction()).assertTextContains("press bench")

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<HomeRoute>() == true }
    }

    // Home's pager scrolls to items too.
    private fun progressList() =
        rule.onNode(
            hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        )
}
