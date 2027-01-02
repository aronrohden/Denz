package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.testing.DEFAULT_COUNTS
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Storage that rejects a write, as a full disk does. Each test runs in [runTest], which fails on an exception that
 * nothing handled.
 */
@RunWith(RobolectricTestRunner::class)
class FailedWriteTest {
    private val data = MasterDataFixture().apply { seed() }
    private val harness = ViewModelHarness(data)
    private val collectors = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun close() {
        collectors.cancel()
        harness.close()
        data.close()
    }

    private fun handled(test: () -> Unit) = runTest(StandardTestDispatcher()) { test() }

    private fun refuse(
        operation: String,
        table: String,
    ) = data.database.openHelper.writableDatabase.execSQL(
        "CREATE TRIGGER refuse BEFORE $operation ON $table BEGIN SELECT RAISE(ABORT, 'refused'); END",
    )

    private fun allow() =
        data.database.openHelper.writableDatabase
            .execSQL("DROP TRIGGER refuse")

    private fun editor(slug: String): ExerciseEditorViewModel {
        val viewModel =
            harness.register(
                "editor",
                ExerciseEditorViewModel(
                    data.exerciseRepository,
                    data.variationRepository,
                    data.repository,
                    data.equipmentRepository,
                    data.optionRepository,
                    SavedStateHandle(mapOf("exerciseId" to exerciseId(slug))),
                    data.ids,
                    Dispatchers.Default,
                    data.sharing,
                ),
            )
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun exercise(slug: String) = checkNotNull(data.exerciseRow(exerciseId(slug)))

    @Test
    fun aRejectedEditKeepsWhatWasStoredAndLaterEditsWork() =
        handled {
            val viewModel = editor("deadlift")
            refuse("UPDATE", "exercise")

            viewModel.changeMovement("Rack Pull")
            harness.settle()
            assertThat(exercise("deadlift").movement).isEqualTo("Deadlift")

            allow()
            viewModel.changeMovement("Block Pull")
            harness.settle()
            assertThat(exercise("deadlift").movement).isEqualTo("Block Pull")
        }

    @Test
    fun aRejectedRemovalPutsTheOptionBack() =
        handled {
            val viewModel = editor("chest_press")
            val before = viewModel.uiState.value.options
            refuse("UPDATE", "exercise_equipment_option")

            viewModel.removeOption(before.first().id)

            harness.awaitTrue { viewModel.uiState.value.options == before }
            assertThat(viewModel.uiState.value.undoPrompt).isNull()
            assertThat(viewModel.uiState.value.refusedPrompt).isNull()
        }

    @Test
    fun aRejectedDeleteOfAnItemSaysNothingAndKeepsIt() =
        handled {
            // One that no exercise uses, as a used one is refused with a message.
            data.repository.saveName("grip", "Grip", 48)
            data.awaitWrites()
            val viewModel =
                harness.register("groups", MuscleGroupsViewModel(data.repository, SavedStateHandle()))
            collectors.launch { viewModel.uiState.collect() }
            harness.awaitTrue {
                viewModel.uiState.value.groups
                    .isNotEmpty()
            }
            refuse("UPDATE", "muscle_group")

            viewModel.actions.callbacks.onDelete("grip", "Grip")
            data.awaitWrites()
            harness.settle()

            assertThat(checkNotNull(data.row("grip")).deletedAt).isNull()
            assertThat(viewModel.uiState.value.list.prompts).isEqualTo(Prompts())
        }

    @Test
    fun aRejectedDeleteOfAnExerciseSaysNothingAndKeepsIt() =
        handled {
            val viewModel =
                harness.register(
                    "exercises",
                    ExercisesViewModel(
                        data.exerciseRepository,
                        data.exerciseRepository,
                        SavedStateHandle(),
                        data.sharing,
                        data.defaultContent,
                    ),
                )
            collectors.launch { viewModel.uiState.collect() }
            harness.awaitTrue { viewModel.uiState.value.loaded }
            refuse("UPDATE", "exercise")

            viewModel.callbacks.onDelete(exerciseId("crunch"), "Crunch")
            data.awaitWrites()
            harness.settle()

            assertThat(exercise("crunch").deletedAt).isNull()
            assertThat(viewModel.uiState.value.prompts).isEqualTo(Prompts())
        }

    @Test
    fun aRejectedDefaultContentImportIsTriedAgainAtTheNextStart() =
        handled {
            val empty = MasterDataFixture()
            empty.database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER refuse BEFORE INSERT ON exercise BEGIN SELECT RAISE(ABORT, 'refused'); END",
            )

            empty.importer().start()
            empty.awaitWrites()
            assertThat(empty.stored()).containsExactly()

            empty.database.openHelper.writableDatabase
                .execSQL("DROP TRIGGER refuse")
            empty.importer().start()
            empty.awaitWrites()
            assertThat(empty.storedExercises().size).isEqualTo(DEFAULT_COUNTS.getValue("exercise"))
            empty.close()
        }
}
