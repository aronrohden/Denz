package dk.rohden.denz.home.ui

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

class HomeViewModelTest {
    private val scope = newTestScope()
    private val viewModel = newHomeViewModel(scope = scope)

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun removingASampleRowDropsItAndPublishesAnUndoPromptNamingIt() =
        runTest {
            val original = viewModel.uiState.value.rows
            val removed = original[2]

            viewModel.uiState.test {
                awaitItem()

                viewModel.removeRow(removed.id)

                val state = awaitItem()
                assertThat(state.rows).isEqualTo(original - removed)
                assertThat(state.undoPrompt).isNotNull()
                assertThat(state.undoPrompt!!.message).isEqualTo(R.string.home_row_removed)
                assertThat(state.undoPrompt!!.subject).isEqualTo(removed.id.toString())
            }
        }

    @Test
    fun undoPutsTheRemovedRowBackInItsExactPositionAndClearsThePrompt() =
        runTest {
            val original = viewModel.uiState.value.rows
            viewModel.removeRow(original[2].id)
            val promptId =
                viewModel.uiState.value.undoPrompt!!
                    .id

            viewModel.uiState.test {
                awaitItem()

                viewModel.undoRemoval(promptId)

                val state = awaitItem()
                assertThat(state.rows).isEqualTo(original)
                assertThat(state.undoPrompt).isNull()
            }
        }

    @Test
    fun aHandledPromptIsClearedAndTheRemovalStaysDone() =
        runTest {
            val original = viewModel.uiState.value.rows
            viewModel.removeRow(original[2].id)
            val promptId =
                viewModel.uiState.value.undoPrompt!!
                    .id

            viewModel.uiState.test {
                awaitItem()

                viewModel.undoPromptHandled(promptId)

                val state = awaitItem()
                assertThat(state.rows).isEqualTo(original - original[2])
                assertThat(state.undoPrompt).isNull()
            }
        }

    @Test
    fun aSecondRemovalReplacesThePromptAndKeepsTheFirstRemovalDone() =
        runTest {
            val original = viewModel.uiState.value.rows
            val (first, second) = original[2] to original[5]
            viewModel.removeRow(first.id)
            val firstPromptId =
                viewModel.uiState.value.undoPrompt!!
                    .id

            viewModel.removeRow(second.id)

            val state = viewModel.uiState.value
            assertThat(state.undoPrompt!!.subject).isEqualTo(second.id.toString())
            assertThat(state.undoPrompt!!.id).isNotEqualTo(firstPromptId)
            assertThat(state.rows).isEqualTo(original - first - second)

            viewModel.undoRemoval(firstPromptId)

            assertThat(viewModel.uiState.value).isEqualTo(state)
        }

    @Test
    fun aRestartedProcessShowsTheOriginalSampleRowsAgain() {
        val original = viewModel.uiState.value.rows
        viewModel.removeRow(original[0].id)

        val afterRestart = newHomeViewModel(scope = scope)

        assertThat(afterRestart.uiState.value.rows).isEqualTo(original)
        assertThat(afterRestart.uiState.value.undoPrompt).isNull()
    }

    @Test
    fun restoringSampleRowsBringsBackEveryRowAndClearsThePrompt() {
        val original = viewModel.uiState.value.rows
        viewModel.removeRow(original[1].id)
        viewModel.removeRow(original[4].id)
        val promptId =
            viewModel.uiState.value.undoPrompt!!
                .id

        viewModel.restoreRows()
        viewModel.undoRemoval(promptId)

        assertThat(viewModel.uiState.value).isEqualTo(HomeUiState())
    }

    @Test
    fun removingAnUnknownRowOrTheSameRowTwiceLeavesTheStateUnchangedAndDoesNotThrow() {
        val original = viewModel.uiState.value.rows

        viewModel.removeRow(UNKNOWN_ROW_ID)
        assertThat(viewModel.uiState.value).isEqualTo(HomeUiState())

        viewModel.removeRow(original[2].id)
        val afterFirstRemoval = viewModel.uiState.value
        viewModel.removeRow(original[2].id)

        assertThat(viewModel.uiState.value).isEqualTo(afterFirstRemoval)
    }

    private companion object {
        const val UNKNOWN_ROW_ID = 9_999
    }
}
