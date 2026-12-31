package dk.rohden.denz.workout.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.containsExactly
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Change action, the add actions and the recovery warning of the current exercise. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutChangeScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val applied = mutableListOf<String>()

    private val callbacks =
        WorkoutCallbacks(
            onSwitchOption = { exercise, option -> applied += "switch $exercise $option" },
            onReplaceExercise = { applied += "replace $it" },
            onSkipExercise = { applied += "skip $it" },
            onAddExercise = { applied += "add exercise" },
            onAddSet = { applied += "add set $it" },
            onSkipSet = { applied += "skip set $it" },
            onRemoveSet = { applied += "remove set $it" },
            onReopenSet = { applied += "reopen $it" },
        )

    private fun show(
        change: ChangeModel? = ChangeModel(),
        canAdd: Boolean = true,
        recovery: RecoveryPillModel? = null,
        set: WorkoutSetModel = WorkoutSetModel("one", 1, SetProgress.CURRENT, SetValues(8, 60.0)),
    ) {
        val press =
            WorkoutExerciseModel(
                id = "press",
                name = ExerciseName("Barbell", "Chest Press", "Barbell Chest Press"),
                sets = listOf(set),
                status = ExerciseStatus.CURRENT,
                hasPending = true,
                canAddSet = canAdd,
                change = change,
                recovery = recovery,
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises = listOf(press),
                currentExerciseId = "press",
                canAddExercise = canAdd,
                gym = WorkoutGymModel("Home"),
            )
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings { WorkoutScreen(state, callbacks, exerciseTitle = { ExerciseTitle(it) }) }
            }
        }
    }

    private fun openChange() = rule.onNodeWithText(string(R.string.workout_change)).performClick()

    @Test
    fun equipmentShowsInTheNameAndOtherEquipmentOnlyAfterChange() {
        show(ChangeModel(listOf(EquipmentChoice("dumbbells", "Dumbbell", available = false))))

        rule.onNodeWithContentDescription("Barbell Chest Press").assertIsDisplayed()
        rule.onNodeWithText("Dumbbell").assertDoesNotExist()

        openChange()

        rule.onNodeWithText("Not at Home").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_replace)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_skip_exercise)).assertIsDisplayed()
        rule.onNodeWithText("Dumbbell").performClick()

        assertThat(applied).containsExactly("switch press dumbbells")
        rule.onNodeWithText(string(R.string.workout_replace)).assertDoesNotExist()
    }

    @Test
    fun withoutOtherEquipmentChangeOffersReplaceAndSkip() {
        show()

        openChange()

        rule.onNodeWithText(string(R.string.workout_other_equipment)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_replace)).performClick()
        assertThat(applied).containsExactly("replace press")
    }

    @Test
    fun afterACompletedSetChangeOffersOnlySkipAndSaysHowToAddItAgain() {
        show(ChangeModel(canChange = false))

        openChange()

        rule.onNodeWithText(string(R.string.workout_change_after_completed)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_replace)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_other_equipment)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_skip_exercise)).performClick()
        assertThat(applied).containsExactly("skip press")
    }

    @Test
    fun aSetAndAnExerciseCanBeAdded() {
        show()

        rule.onNodeWithText(string(R.string.workout_add_set)).performScrollTo().performClick()
        rule.onNodeWithText(string(R.string.workout_add_exercise)).performScrollTo().performClick()

        assertThat(applied).containsExactly("add set press", "add exercise")
    }

    @Test
    fun atTheLimitsTheAddActionsAreHidden() {
        show(canAdd = false)

        rule.onNodeWithText(string(R.string.workout_add_set)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_add_exercise)).assertDoesNotExist()
    }

    @Test
    fun aRecoveryWarningShowsAsAPillThatExplainsIt() {
        show(recovery = RecoveryPillModel("Chest", 20, 48, 0))

        rule.onNodeWithText("Chest 20h/48h").assertIsDisplayed().performClick()

        rule.onNodeWithText(string(R.string.recovery_detail_unavailable)).assertIsDisplayed()
    }

    @Test
    fun aScreenReaderSkipsAPendingSetFromItsActions() {
        show(set = WorkoutSetModel("one", 1, SetProgress.CURRENT, SetValues(8, 60.0), canSkip = true))

        val actions = rule.onNodeWithText("Set 1").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertThat(actions.map { it.label }).containsExactly(string(R.string.workout_skip_set))
        rule.runOnIdle { actions.single().action() }

        assertThat(applied).containsExactly("skip set one")
    }

    @Test
    fun aLongPressRemovesAPendingSet() {
        show(set = WorkoutSetModel("one", 1, SetProgress.CURRENT, SetValues(8, 60.0), canRemove = true))

        rule.onNodeWithText("Set 1").performTouchInput { longClick() }
        rule.onNodeWithText(string(R.string.workout_remove_set)).performClick()

        assertThat(applied).containsExactly("remove set one")
    }

    @Test
    fun aSkippedSetOffersReopen() {
        show(set = WorkoutSetModel("one", 1, SetProgress.SKIPPED, SetValues(8, 60.0), canReopen = true))

        rule.onNodeWithText(string(R.string.workout_reopen)).performClick()

        assertThat(applied).containsExactly("reopen one")
    }
}
