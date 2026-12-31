package dk.rohden.denz.workout.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Steps
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** How the notes show on the card and its sets. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutNotesScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val written = mutableListOf<Pair<EditedNote, String>>()

    private fun set(
        number: Int,
        note: String?,
    ) = WorkoutSetModel(
        id = "set-$number",
        number = number,
        status = if (number == 1) SetProgress.CURRENT else SetProgress.PENDING,
        values = SetValues(8, 60.0),
        fields = listOf(SetField.REPS, SetField.WEIGHT),
        steps =
            mapOf(
                SetField.REPS to Steps(down = 7.0, up = 9.0),
                SetField.WEIGHT to Steps(down = 57.5, up = 62.5),
            ),
        canSkip = true,
        canNote = true,
        note = note,
    )

    private fun show(
        planNote: String? = "pause at bottom",
        machineNote: String? = "seat 4",
        note: String? = "elbows in",
        setNote: String? = "knee felt off",
        currentSetNote: String? = null,
        others: List<WorkoutExerciseModel> = emptyList(),
    ) {
        val exercise =
            WorkoutExerciseModel(
                id = "squat",
                name = ExerciseName("Barbell", "Squat", "Barbell Squat"),
                sets = listOf(set(1, currentSetNote), set(2, setNote)),
                planNote = planNote,
                machineNote = machineNote,
                note = note,
                canNote = true,
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Legs",
                exercises = listOf(exercise) + others,
                currentExerciseId = "squat",
                primary = PrimaryAction.SetDone("set-1"),
            )
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    WorkoutScreen(
                        state,
                        WorkoutCallbacks(onNote = { note, text -> written += note to text }),
                        exerciseTitle = { ExerciseTitle(it) },
                    )
                }
            }
        }
    }

    @Test
    fun theNotesShowOnTheCardAndTheirSets() {
        show()

        listOf("pause at bottom", "seat 4", "elbows in").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        rule.onNodeWithText("knee felt off", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_add_machine_note)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_add_note)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun aFinishedExerciseOpenedInTheListShowsItsNotes() {
        val done =
            WorkoutExerciseModel(
                id = "curl",
                name = ExerciseName("Barbell", "Curl", "Barbell Curl"),
                sets = emptyList(),
                note = "strict form",
                canNote = true,
                machineNote = "",
            )
        show(others = listOf(done))

        rule.onNodeWithContentDescription("Barbell Curl").performClick()

        rule.onNodeWithText("strict form").performClick()
        type("Exercise note", "looser")
        assertThat(written).containsExactly(EditedNote(NoteKind.EXERCISE, "curl") to "looser")
    }

    @Test
    fun aScreenReaderCanNoteSomethingOnASet() {
        show(planNote = null, machineNote = null, note = null, setNote = null)

        val actions = rule.onNodeWithText("Set 1").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertThat(actions.map { it.label })
            .containsExactly(string(R.string.workout_skip_set), string(R.string.workout_add_note))

        rule.runOnIdle { actions.last().action() }
        type("Set note", "from the action")
        rule.onNodeWithText("Set 2", useUnmergedTree = true).performScrollTo().performTouchInput { longClick() }
        rule.onNode(hasText(string(R.string.workout_add_note)) and hasAnyAncestor(isPopup())).performClick()
        type("Set note", "from the menu")

        assertThat(written)
            .containsExactly(
                EditedNote(NoteKind.SET, "set-1") to "from the action",
                EditedNote(NoteKind.SET, "set-2") to "from the menu",
            )
    }

    private fun type(
        title: String,
        text: String,
    ) {
        rule.onNode(hasText(title) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        rule.onNode(hasSetTextAction() and hasText(string(R.string.program_notes))).performTextReplacement(text)
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
    }

    @Test
    fun atLargeTextTheValuesAndStepsOfTheCurrentSetShowBelowLongNotes() {
        RuntimeEnvironment.setFontScale(2f)
        val long = "keep the back straight ".repeat(40)
        show(planNote = long, machineNote = long.take(200), note = long, currentSetNote = long)

        val viewport = rule.onNodeWithTag(WORKOUT_CONTENT_TAG).getBoundsInRoot()
        listOf("Reps", "Weight (kg)").forEach { label ->
            val increase = rule.onAllNodesWithContentDescription(string(R.string.stepper_increase, label))[0]
            increase.assertIsDisplayed()
            assertThat(increase.getBoundsInRoot()).isEqualTo(increase.getUnclippedBoundsInRoot())
            assertThat(increase.getBoundsInRoot().bottom <= viewport.bottom).isEqualTo(true)
        }
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
    }
}
