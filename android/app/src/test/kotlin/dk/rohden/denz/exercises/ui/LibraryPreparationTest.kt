package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.doesNotContain
import assertk.assertions.isFalse
import assertk.assertions.isNotEmpty
import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.masterdata.ExerciseReferences
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

/** The work that grows with the library stays off the main dispatcher, which here runs on the test's own thread. */
@RunWith(RobolectricTestRunner::class)
class LibraryPreparationTest {
    private val data = MasterDataFixture().apply { seed() }
    private val harness = ViewModelHarness(data)
    private val executor = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val readers: MutableSet<Thread> = ConcurrentHashMap.newKeySet()
    private val held = HeldDispatcher()

    @After
    fun close() {
        // A cancelled view model finishes on the dispatcher it was on, which the harness waits for.
        held.release()
        harness.close()
        executor.close()
        data.close()
    }

    /** Notes the threads that read it. */
    private inner class Watched<T>(
        private val items: List<T>,
    ) : AbstractList<T>() {
        override val size: Int get() = items.size

        override fun get(index: Int): T {
            readers += Thread.currentThread()
            return items[index]
        }
    }

    private fun watched(library: ExerciseLibrary) =
        library.copy(
            exercises = Watched(library.exercises),
            muscleGroups = Watched(library.muscleGroups),
            variations = Watched(library.variations),
        )

    @Test
    fun theEditorSortsAndGathersTheHintsOnTheGivenDispatcher() {
        val content =
            editorContent(
                exerciseId = "new",
                library = flowOf(watched(data.library())),
                equipment = flowOf(emptyList()),
                references = flowOf(ExerciseReferences()),
                dispatcher = executor,
            )

        runBlocking { content.first() }

        assertThat(readers).isNotEmpty()
        assertThat(readers).doesNotContain(Thread.currentThread())
    }

    @Test
    fun theEditorWaitsForThatDispatcherRatherThanPreparingOnTheMainOne() {
        val viewModel =
            harness.register(
                "editor",
                ExerciseEditorViewModel(
                    data.exerciseRepository,
                    data.variationRepository,
                    data.repository,
                    data.equipmentRepository,
                    data.optionRepository,
                    SavedStateHandle(),
                    data.ids,
                    held,
                    data.sharing,
                ),
            )

        harness.awaitTrue { held.tasks.isNotEmpty() }
        assertThat(viewModel.uiState.value.loaded).isFalse()

        harness.awaitTrue {
            held.run()
            viewModel.uiState.value.loaded
        }
    }

    @Test
    fun thePickerLooksForTheCreatedExerciseOffTheMainDispatcher() {
        val library = data.library()
        val created = library.exercises.single { it.id == exerciseId("crunch") }
        val source =
            object : ExerciseLibrarySource {
                override fun observe() = flowOf(library.copy(exercises = Watched(listOf(created))))
            }
        val viewModel =
            harness.register(
                "picker",
                ExercisePickerViewModel(source, data.queue, SavedStateHandle(), executor, data.defaultContent),
            )

        viewModel.onCreated(created.id)
        harness.awaitTrue { viewModel.choice.value != null }

        assertThat(readers).isNotEmpty()
        assertThat(readers).doesNotContain(Thread.currentThread())
    }

    private class HeldDispatcher : CoroutineDispatcher() {
        val tasks = ConcurrentLinkedQueue<Runnable>()
        private var released = false

        @Synchronized
        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            if (released) Dispatchers.Default.dispatch(context, block) else tasks += block
        }

        fun run() {
            while (true) tasks.poll()?.run() ?: return
        }

        /** Holds nothing back from now on. */
        @Synchronized
        fun release() {
            released = true
            run()
        }
    }
}
