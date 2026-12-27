package dk.rohden.denz.exercises.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.endsWith
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.portable.data.ExerciseShare
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.ShadowShareProvider
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowShareProvider::class], instrumentedPackages = ["androidx.core.content"])
class ShareExerciseViewModelTest {
    private val data = MasterDataFixture().apply { seed() }
    private val harness = ViewModelHarness(data)
    private val collectors = CoroutineScope(Dispatchers.Unconfined)
    private val lists = mutableListOf<ExercisesViewModel>()

    @After
    fun close() {
        collectors.cancel()
        val jobs = lists.map { it.viewModelScope.coroutineContext.job }
        harness.store.clear()
        harness.awaitTrue { jobs.all { it.isCompleted } }
        harness.close()
        data.close()
    }

    private fun list(sharing: ExerciseShare = data.sharing): ExercisesViewModel {
        val viewModel =
            harness.register(
                "list",
                ExercisesViewModel(
                    data.exerciseRepository,
                    data.exerciseRepository,
                    SavedStateHandle(),
                    sharing,
                    data.defaultContent,
                ),
            )
        lists += viewModel
        collectors.launch { viewModel.uiState.collect {} }
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun editor(id: String?): ExerciseEditorViewModel {
        val viewModel =
            harness.register(
                "editor $id",
                ExerciseEditorViewModel(
                    data.exerciseRepository,
                    data.variationRepository,
                    data.repository,
                    data.equipmentRepository,
                    data.optionRepository,
                    SavedStateHandle(listOfNotNull(id?.let { "exerciseId" to it }).toMap()),
                    data.ids,
                    Dispatchers.Default,
                    data.sharing,
                ),
            )
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun movementOf(uri: String) =
        PortableJson
            .decode(ShadowShareProvider.bytes(ApplicationProvider.getApplicationContext<Context>(), uri))
            .exercises
            .single()
            .movement

    @Test
    fun theListHandsOverTheFinishedFileOnce() {
        val viewModel = list()

        checkNotNull(viewModel.callbacks.onShare)(exerciseId("chest_press"))
        harness.awaitTrue { viewModel.uiState.value.sharedFile != null }

        assertThat(checkNotNull(viewModel.uiState.value.sharedFile)).endsWith("Chest%20Press.denz.json")
        viewModel.onShared()
        harness.awaitTrue { viewModel.uiState.value.sharedFile == null }
    }

    @Test
    fun anExerciseThatCannotBeSharedIsSaidAndNothingOpens() {
        val viewModel = list(sharing = { null })

        checkNotNull(viewModel.callbacks.onShare)(exerciseId("chest_press"))
        harness.awaitTrue { viewModel.uiState.value.prompts.refused != null }

        val prompt = checkNotNull(viewModel.uiState.value.prompts.refused)
        assertThat(prompt.message).isEqualTo(R.string.exercise_share_failed)
        assertThat(prompt.action).isNull()
        assertThat(viewModel.uiState.value.sharedFile).isNull()
        viewModel.callbacks.onRefusalDismiss(prompt.id)
        harness.awaitTrue { viewModel.uiState.value.prompts.refused == null }
    }

    @Test
    fun theEditorSharesWhatWasJustTyped() {
        val viewModel = editor(exerciseId("chest_press"))
        assertThat(viewModel.uiState.value.shareable).isTrue()

        viewModel.changeMovement("Floor Press")
        viewModel.share()
        harness.awaitTrue { viewModel.uiState.value.sharedFile != null }

        val file = checkNotNull(viewModel.uiState.value.sharedFile)
        assertThat(movementOf(file)).isEqualTo("Floor Press")
        viewModel.onShared()
        assertThat(viewModel.uiState.value.sharedFile).isNull()
    }

    @Test
    fun theEditorOffersShareOnlyForAStoredLiveSupportedExercise() {
        data.update(checkNotNull(data.exerciseRow(exerciseId("back_squat"))).copy(archived = true))
        data.update(checkNotNull(data.exerciseRow(exerciseId("crunch"))).copy(trackingType = "telepathy"))

        assertThat(editor(null).uiState.value.shareable).isFalse()
        assertThat(editor(exerciseId("back_squat")).uiState.value.shareable).isFalse()
        assertThat(editor(exerciseId("crunch")).uiState.value.shareable).isFalse()
        assertThat(editor(exerciseId("plank")).uiState.value.shareable).isTrue()
    }
}
