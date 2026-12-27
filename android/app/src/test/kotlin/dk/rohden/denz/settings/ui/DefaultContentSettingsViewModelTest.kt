package dk.rohden.denz.settings.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DefaultContentSettingsViewModelTest {
    private val data = MasterDataFixture().apply { seed() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var harness: ViewModelHarness
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun open() {
        harness = ViewModelHarness(data)
        viewModel =
            harness.register(
                "settings",
                SettingsViewModel(
                    preferences = data.settingsPreferences,
                    themePreferences =
                        object : SettingsThemePreferences {
                            override fun observeTheme() = flowOf(ThemePreference.SYSTEM)

                            override suspend fun setTheme(theme: ThemePreference) = Unit

                            override suspend fun applyTheme(theme: ThemePreference) = Unit
                        },
                    applicationScope = scope,
                    defaultContent = data.defaultContent,
                ),
            )
    }

    @After
    fun close() {
        harness.close()
        scope.cancel()
        data.close()
    }

    private val state get() = viewModel.uiState.value

    private fun rowingArchived() = data.exerciseRow(exerciseId("rowing"))?.archived

    @Test
    fun theSectionStartsShowingDefaultsAndOffersNoProgramSwitch() {
        harness.runCurrent()

        assertThat(state.showDefaultExercises).isTrue()
        assertThat(state.showDefaultPrograms).isTrue()
        assertThat(state.offersDefaultPrograms).isFalse()
        assertThat(state.undoPrompt).isNull()
    }

    // The catalogue of a later change reads the stored choice.
    @Test
    fun theSwitchesAreStored() {
        viewModel.defaultContent.showExercises(false)
        harness.awaitTrue { !state.showDefaultExercises }
        viewModel.defaultContent.showPrograms(false)
        harness.awaitTrue { !state.showDefaultPrograms }

        data.awaitWrites()
        assertThat(data.preferencesRow()?.showDefaultExercises).isEqualTo(false)
        assertThat(data.preferencesRow()?.showDefaultPrograms).isEqualTo(false)
    }

    @Test
    fun restoreOffersUndoWhichHidesAgain() {
        data.exerciseRepository.setArchived(exerciseId("rowing"), true)
        viewModel.defaultContent.showExercises(false)
        harness.awaitTrue { !state.showDefaultExercises }

        viewModel.defaultContent.restore()
        harness.awaitTrue { state.undoPrompt != null && state.showDefaultExercises }

        val prompt = checkNotNull(state.undoPrompt)
        assertThat(prompt).isEqualTo(UndoPrompt(prompt.id, R.string.settings_defaults_restored, ""))
        assertThat(rowingArchived()).isEqualTo(false)

        viewModel.defaultContent.undoRestore(prompt.id)
        harness.awaitTrue { !state.showDefaultExercises }

        data.awaitWrites()
        assertThat(state.undoPrompt).isNull()
        assertThat(rowingArchived()).isEqualTo(true)
        assertThat(data.preferencesRow()?.showDefaultExercises).isEqualTo(false)
    }

    @Test
    fun aRestoreThatStorageRefusesIsSaidToHaveFailed() {
        data.exerciseRepository.setArchived(exerciseId("rowing"), true)
        data.awaitWrites()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE UPDATE ON exercise BEGIN SELECT RAISE(ABORT, 'no'); END",
        )

        viewModel.defaultContent.restore()
        harness.awaitTrue { state.messagePrompt != null }

        val message = checkNotNull(state.messagePrompt)
        assertThat(message.message).isEqualTo(R.string.settings_restore_failed)
        assertThat(state.undoPrompt).isNull()
        assertThat(rowingArchived()).isEqualTo(true)
        viewModel.defaultContent.failureHandled(message.id)
        assertThat(state.messagePrompt).isNull()
    }

    @Test
    fun aDismissedRestorePromptKeepsTheRestore() {
        data.exerciseRepository.setArchived(exerciseId("rowing"), true)
        viewModel.defaultContent.restore()
        harness.awaitTrue { state.undoPrompt != null }
        val id = checkNotNull(state.undoPrompt).id

        viewModel.defaultContent.restorePromptHandled(id)
        viewModel.defaultContent.undoRestore(id)

        data.awaitWrites()
        assertThat(state.undoPrompt).isNull()
        assertThat(rowingArchived()).isEqualTo(false)
        assertThat(data.exerciseRow(exerciseId("rowing"))).isNotNull()
    }
}
