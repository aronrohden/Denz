package dk.rohden.denz.portable.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.portable.InvalidCategory
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.portable.data.ImportWriter
import dk.rohden.denz.portable.data.ItemCount
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.StalledStream
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.cachedImports
import dk.rohden.denz.testing.importCache
import dk.rohden.denz.testing.insertSplit
import dk.rohden.denz.testing.openedFile
import dk.rohden.denz.testing.ownExerciseFile
import dk.rohden.denz.testing.portableReader
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.job
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val URI = "content://files/shared.denz.json"

@RunWith(RobolectricTestRunner::class)
class ImportViewModelTest {
    private val exercise = ownExerciseFile()
    private val data = MasterDataFixture().apply { seed() }
    private lateinit var harness: ViewModelHarness
    private var viewModels = 0

    @Before
    fun open() {
        harness = ViewModelHarness(data)
        openedFile(URI, exercise)
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun viewModel(
        savedState: SavedStateHandle = SavedStateHandle(mapOf("source" to URI)),
        writer: ImportWriter = data.importing.writer,
    ) = harness.register(
        "import${viewModels++}",
        ImportViewModel(portableReader(), importCache(), data.importing.planner, writer, savedState),
    )

    private val ImportViewModel.stage get() = uiState.value.stage

    private inline fun <reified T : ImportStage> ImportViewModel.await(): T {
        harness.awaitTrue { stage is T }
        return stage as T
    }

    private fun SavedStateHandle.copy() = SavedStateHandle(keys().associateWith { get<Any>(it) })

    private fun importedExercises() =
        data.storedExercises().filter {
            it.movement == "Chest Press" &&
                it.defaultKey == null
        }

    private fun serratus() = data.stored().filter { it.name == "Serratus" }

    @Test
    fun aQuickFileShowsItsPreviewWithoutProgressAndSavesNothing() {
        val stages = mutableListOf<ImportStage>()
        val viewModel = viewModel()
        stages += viewModel.stage

        val preview = viewModel.await<ImportStage.Preview>()
        stages += preview
        harness.settle()
        stages += viewModel.stage

        assertThat(stages).containsExactly(ImportStage.Reading(), preview, preview)
        assertThat(preview.preview.name).isEqualTo("Incline Chest Press")
        assertThat(preview.preview.icon).isEqualTo(ExerciseIcon.KETTLEBELL)
        assertThat(preview.preview.typeLabel).isEqualTo(R.string.import_type_exercise)
        assertThat(preview.preview.credit).isNull()
        assertThat(preview.preview.adds)
            .containsExactly(
                ItemCount(R.plurals.import_count_muscle_group, 1),
                ItemCount(R.plurals.import_count_exercise, 1),
            )
        assertThat(preview.preview.uses)
            .containsExactly(
                ItemCount(R.plurals.import_count_muscle_group, 1),
                ItemCount(R.plurals.import_count_equipment, 1),
                ItemCount(R.plurals.import_count_variation, 1),
            )
        assertThat(importedExercises()).isEmpty()
        assertThat(serratus()).isEmpty()
    }

    @Test
    fun aGymWithInvalidContentIsRefusedWithAReasonAndNothingIsSaved() {
        val valid = portableResource("v2/gym-custom-equipment.denz.json").decodeToString()
        val twentyOnePlates = (1..21).joinToString { """{"weightKg": $it.0, "pairs": 1}""" }
        val hostile =
            mapOf(
                """"rangeFromKg": 40.0, "rangeToKg": 20.0, "rangeStepKg": 2.0""" to
                    PortableError.Invalid(InvalidCategory.RANGE),
                """"rangeFromKg": 2.0, "rangeToKg": 40.0, "rangeStepKg": 0.0""" to
                    PortableError.Invalid(InvalidCategory.RANGE),
            ).map { (range, error) -> valid.replace(""""barWeightKg": 29.5""", range) to error } +
                (
                    valid.replace(
                        """"barWeightKg": 29.5
        }
      ]""",
                        """"barWeightKg": 29.5
        }
      ],
      "plates": [$twentyOnePlates]""",
                    ) to PortableError.TooLarge
                )
        val equipment = data.storedEquipment()

        for ((index, case) in hostile.withIndex()) {
            val (text, error) = case
            assertThat(text).isNotEqualTo(valid)
            openedFile("$URI$index", text.encodeToByteArray())

            val refused = viewModel(SavedStateHandle(mapOf("source" to "$URI$index"))).await<ImportStage.Refused>()

            assertThat(refused.error).isEqualTo(error)
        }
        assertThat(data.storedGyms().map { it.name }).containsExactly("My gym")
        assertThat(data.storedEquipment()).isEqualTo(equipment)
    }

    @Test
    fun importSavesAndOffersUndoWhichTakesItBack() {
        val viewModel = viewModel()
        viewModel.await<ImportStage.Preview>()

        viewModel.import()
        val done = viewModel.await<ImportStage.Done>()

        val imported = importedExercises().single()
        assertThat(done).isEqualTo(ImportStage.Done("Incline Chest Press", imported.id))
        assertThat(serratus().size).isEqualTo(1)
        val prompt = checkNotNull(viewModel.uiState.value.undoPrompt)
        assertThat(prompt).isEqualTo(UndoPrompt(prompt.id, R.string.import_done, "Incline Chest Press"))

        viewModel.undo(prompt.id)
        harness.awaitTrue { (viewModel.stage as ImportStage.Done).undone }

        assertThat(viewModel.uiState.value.undoPrompt).isNull()
        assertThat(importedExercises()).isEmpty()
        assertThat(serratus()).isEmpty()
        assertThat(data.exerciseRow(imported.id)?.deletedAt).isNotNull()
    }

    @Test
    fun aRejectedUndoSaysSoAndKeepsWhatWasImported() {
        val viewModel = viewModel()
        viewModel.await<ImportStage.Preview>()
        viewModel.import()
        viewModel.await<ImportStage.Done>()
        val imported = importedExercises().single()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE UPDATE ON exercise BEGIN SELECT RAISE(ABORT, 'refused'); END",
        )

        viewModel.undo(checkNotNull(viewModel.uiState.value.undoPrompt).id)
        harness.awaitTrue { (viewModel.stage as ImportStage.Done).undoFailed }

        assertThat(viewModel.stage)
            .isEqualTo(ImportStage.Done("Incline Chest Press", imported.id, undoFailed = true))
        assertThat(viewModel.uiState.value.undoPrompt).isNull()
        assertThat(importedExercises()).containsExactly(imported)
        assertThat(serratus().single().deletedAt).isNull()
    }

    @Test
    fun aDismissedUndoPromptStaysAway() {
        val viewModel = viewModel()
        viewModel.await<ImportStage.Preview>()
        viewModel.import()
        viewModel.await<ImportStage.Done>()

        viewModel.undoPromptHandled(checkNotNull(viewModel.uiState.value.undoPrompt).id)

        assertThat(viewModel.uiState.value.undoPrompt).isNull()
        assertThat(importedExercises().size).isEqualTo(1)
    }

    @Test
    fun aRestoredDoneScreenStillOffersUndoAndDoesNotImportAgain() {
        val savedState = SavedStateHandle(mapOf("source" to URI))
        val first = viewModel(savedState)
        first.await<ImportStage.Preview>()
        first.import()
        val done = first.await<ImportStage.Done>()

        val restored = viewModel(savedState.copy())

        assertThat(restored.stage).isEqualTo(done)
        assertThat(restored.uiState.value.undoPrompt).isNotNull()
        restored.undo(checkNotNull(restored.uiState.value.undoPrompt).id)
        harness.awaitTrue { (restored.stage as ImportStage.Done).undone }
        assertThat(importedExercises()).isEmpty()
    }

    @Test
    fun anItemThatWentAwaySinceThePreviewGivesANewPreviewToImportAgain() {
        val viewModel = viewModel()
        viewModel.await<ImportStage.Preview>()
        data.delete("Chest")

        viewModel.import()
        harness.awaitTrue { (viewModel.stage as? ImportStage.Preview)?.contentChanged == true }

        val preview = (viewModel.stage as ImportStage.Preview).preview
        assertThat(preview.adds.first()).isEqualTo(ItemCount(R.plurals.import_count_muscle_group, 2))
        assertThat(importedExercises()).isEmpty()

        viewModel.import()
        viewModel.await<ImportStage.Done>()

        assertThat(importedExercises().size).isEqualTo(1)
        assertThat(data.row(defaultId("chest"))?.deletedAt).isNotNull()
    }

    @Test
    fun aFailedSaveSaysThatTheImportFailed() {
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE INSERT ON exercise BEGIN SELECT RAISE(ABORT, 'refused'); END",
        )
        val viewModel = viewModel()
        viewModel.await<ImportStage.Preview>()

        viewModel.import()

        assertThat(viewModel.await<ImportStage.Refused>().error).isEqualTo(PortableError.SaveFailed)
        assertThat(importedExercises()).isEmpty()
        assertThat(serratus()).isEmpty()
    }

    @Test
    fun leavingWhileSavingStillSavesEverything() {
        val viewModel = viewModel()
        viewModel.await<ImportStage.Preview>()

        viewModel.import()
        harness.runCurrent()
        harness.store.clear()
        data.awaitWrites()

        assertThat(importedExercises().size).isEqualTo(1)
        assertThat(serratus().size).isEqualTo(1)
    }

    @Test
    fun leavingThePreviewSavesNothing() {
        val viewModel = viewModel()
        viewModel.await<ImportStage.Preview>()

        harness.store.clear()
        data.awaitWrites()

        assertThat(importedExercises()).isEmpty()
        assertThat(serratus()).isEmpty()
    }

    @Test
    fun aRefusedFileSaysWhy() {
        openedFile(URI, portableResource("hostile/not-denz.json"))

        assertThat(viewModel().await<ImportStage.Refused>().error).isEqualTo(PortableError.NotDenz)
    }

    @Test
    fun aFileOverTheLimitIsNotKept() {
        openedFile(URI, ByteArray(2 * 1_048_576))

        assertThat(viewModel().await<ImportStage.Refused>().error).isEqualTo(PortableError.TooLarge)
        assertThat(cachedImports()).isEmpty()
    }

    @Test
    fun theReadBytesAreKeptWhileTheScreenIsThereAndThenDeleted() {
        viewModel().await<ImportStage.Preview>()

        assertThat(cachedImports().map { it.readBytes().decodeToString() })
            .containsExactly(exercise.decodeToString())
        harness.store.clear()
        harness.awaitTrue { cachedImports().isEmpty() }
    }

    @Test
    fun aRestoredScreenShowsTheSamePreviewFromItsOwnCopy() {
        val savedState = SavedStateHandle(mapOf("source" to URI))
        val preview = viewModel(savedState).await<ImportStage.Preview>()
        // After the process has died, the permission to read the source may be gone.
        openedFile(URI) { throw SecurityException("no grant") }

        assertThat(viewModel(savedState.copy()).await<ImportStage.Preview>()).isEqualTo(preview)
    }

    @Test
    fun progressShowsAfterAMomentAndLeavingStopsTheReading() {
        val stalled = StalledStream()
        openedFile(URI) { stalled }
        val viewModel = viewModel()

        assertThat(viewModel.stage).isEqualTo(ImportStage.Reading())
        harness.settle()
        assertThat(viewModel.stage).isEqualTo(ImportStage.Reading(showsProgress = true))

        val reading = viewModel.viewModelScope.coroutineContext.job
        harness.store.clear()
        harness.awaitTrue { reading.isCompleted }

        // The provider has still not answered.
        assertThat(cachedImports()).isEmpty()
        stalled.release()
    }

    @Test
    fun thePreviewOfAProgramFileSaysWhatItAddsAndWhoItIsBy() {
        openedFile(URI, portableResource("v3/program.denz.json"))

        val preview = viewModel().await<ImportStage.Preview>().preview

        assertThat(preview.name).isEqualTo("My split")
        assertThat(preview.typeLabel).isEqualTo(R.string.import_type_program)
        assertThat(preview.credit).isEqualTo("Aron")
        assertThat(preview.adds)
            .containsExactly(
                ItemCount(R.plurals.import_count_exercise, 1),
                ItemCount(R.plurals.import_count_phase, 1),
                ItemCount(R.plurals.import_count_day, 2),
                ItemCount(R.plurals.import_count_session, 1),
                ItemCount(R.plurals.import_count_exercise_block, 3),
            )
        assertThat(data.storedPrograms()).isEmpty()
    }

    @Test
    fun aFileForAPlaceThatIsGoneSaysThatTheContentChanged() {
        openedFile(URI, portableResource("v3/exercise-block.denz.json"))
        val savedState = SavedStateHandle(mapOf("source" to URI, "targetKind" to "SESSION", "targetId" to "gone"))

        val refused = viewModel(savedState).await<ImportStage.Refused>()

        assertThat(refused.error).isEqualTo(PortableError.ContentChanged)
        assertThat(data.storedPrograms()).isEmpty()
    }

    @Test
    fun aFileOfAnotherKindThanThePlaceTakesCannotBeAddedThere() {
        data.insertSplit()
        openedFile(URI, portableResource("v3/session.denz.json"))
        val savedState = SavedStateHandle(mapOf("source" to URI, "targetKind" to "SESSION", "targetId" to "push"))

        val refused = viewModel(savedState).await<ImportStage.Refused>()

        assertThat(refused.error)
            .isEqualTo(PortableError.UnsupportedUnit(UnitType.SESSION, atTarget = true))
        assertThat(data.storedPrograms().map { it.id }).containsExactly("split")
    }
}
