package dk.rohden.denz.logdetail.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import assertk.assertThat
import assertk.assertions.containsExactly
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class LogDetailScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val called = mutableListOf<String>()

    private val performed =
        LogDetailUiState(
            loaded = true,
            name = "Push",
            planNames = listOf("Strength", "Base", "Day 1"),
            // 4 January 23:30 in Copenhagen.
            startedAtMillis = 1_799_101_800_000,
            zoneId = "Europe/Copenhagen",
            durationSeconds = 3_900.0,
            outcome = WorkoutState.Known.COMPLETED,
            gymName = "Home",
            volume = Volume(kilograms = 1_440.0, bodyweightReps = 45),
            editable = true,
            exercises =
                listOf(
                    LogExerciseModel(
                        id = "press",
                        name = null,
                        assisted = false,
                        planNote = "Slow",
                        editable = true,
                        canAddSet = true,
                        sets =
                            listOf(
                                LogSetModel(
                                    id = "done",
                                    number = 1,
                                    status = SetProgress.COMPLETED,
                                    values = SetValues(reps = 8, weightKg = 60.0),
                                    target = SetValues(reps = 8, weightKg = 57.5),
                                    note = "knee",
                                    editable = true,
                                    fields = listOf(SetField.REPS, SetField.WEIGHT),
                                ),
                                LogSetModel(
                                    id = "missed",
                                    number = 2,
                                    status = SetProgress.SKIPPED,
                                    values = SetValues(),
                                    editable = true,
                                    fields = listOf(SetField.REPS, SetField.WEIGHT),
                                    missing = listOf(SetField.REPS, SetField.WEIGHT),
                                ),
                            ),
                    ),
                ),
        )

    private fun show(state: LogDetailUiState = performed) {
        val regional = RegionalSettings.resolve(Locale.forLanguageTag("da-DK"), true, ZoneId.of("America/New_York"))
        rule.setContent {
            DenzTheme {
                CompositionLocalProvider(LocalRegionalSettings provides regional.copy(datePattern = "d/M/yyyy")) {
                    LogDetailScreen(
                        state = state,
                        onNavigateUp = {},
                        exerciseTitle = {},
                        callbacks =
                            LogCallbacks(
                                onToggleCompleted = { called += "toggle $it" },
                                onAddSet = { called += "add $it" },
                                onRemoveSet = { id, _ -> called += "remove $id" },
                                onDiscard = { called += "discard" },
                                onSaveAsSession = { called += "save" },
                                onOpenProgram = { called += "open $it" },
                                onOpenSummary = { called += "summary" },
                            ),
                    )
                }
            }
        }
    }

    private fun text(value: String) = rule.onNodeWithText(value, useUnmergedTree = true)

    @Test
    @Config(qualifiers = "da-rDK-w411dp-h2000dp")
    fun theWorkoutShowsInItsOwnZoneAndTheRegionsFormat() {
        show()

        text("Strength · Base · Day 1").assertIsDisplayed()
        text("4/1/2027 · 23.30").assertIsDisplayed()
        text("Duration 1:05:00").assertIsDisplayed()
        text(string(R.string.workout_status_completed)).assertIsDisplayed()
        text("Training at: Home").assertIsDisplayed()
        text("Volume 1.440 kg + 45 bodyweight reps").assertIsDisplayed()
        text("Slow").assertIsDisplayed()
        text("8 reps · 60 kg").assertIsDisplayed()
        text("Target 8 reps · 57,5 kg").assertIsDisplayed()
        text("knee").assertIsDisplayed()
        rule
            .onNodeWithContentDescription(string(R.string.workout_status_skipped), useUnmergedTree = true)
            .assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_save_as_session)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h2000dp")
    fun aSetOpensToBeEditedRemovedOrMarked() {
        show()

        rule.onNodeWithText("Set 2").performClick()
        rule.onNodeWithText("Enter reps and weight").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_mark_completed)).assertIsNotEnabled()

        rule.onNodeWithText("Set 1").performClick()
        rule.onNodeWithText(string(R.string.workout_mark_skipped)).assertIsEnabled().performClick()
        rule.onNodeWithText(string(R.string.workout_remove_set)).performClick()
        rule.onNodeWithText(string(R.string.workout_add_set)).performScrollTo().performClick()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.workout_discard)).performClick()

        assertThat(called).containsExactly("toggle done", "remove done", "add press", "discard")
    }

    @Test
    fun saveAsSessionTurnsIntoOpenProgramOnceSaved() {
        show(performed.copy(canSaveAsSession = true))

        rule.onNodeWithText(string(R.string.workout_save_as_session)).performClick()

        assertThat(called).containsExactly("save")
    }

    private fun summaryAction() = rule.onNodeWithContentDescription(string(R.string.log_summary))

    @Test
    fun aCompletedWorkoutOffersItsSummary() {
        show()

        summaryAction().performClick()

        assertThat(called).containsExactly("summary")
    }

    @Test
    fun anAutoFinishedWorkoutOffersItsSummary() {
        show(performed.copy(outcome = WorkoutState.Known.AUTO_FINISHED))

        summaryAction().assertIsDisplayed()
    }

    @Test
    fun aSavedProgramCanBeOpened() {
        show(performed.copy(canSaveAsSession = true, savedProgramId = "program"))

        rule.onNodeWithText(string(R.string.workout_open_program)).performClick()

        assertThat(called).containsExactly("open program")
    }
}
