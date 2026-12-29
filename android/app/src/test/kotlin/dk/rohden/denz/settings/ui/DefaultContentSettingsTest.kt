package dk.rohden.denz.settings.ui

import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.openPlanExercises
import dk.rohden.denz.testing.FIRST_DEFAULT_EXERCISE
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 10_000L

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class DefaultContentSettingsTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @Before
    fun resetFontScale() = RuntimeEnvironment.setFontScale(1f)

    private var uiState by mutableStateOf(SettingsUiState())

    private fun showScreen() {
        rule.setContent {
            DenzTheme {
                SettingsScreen(
                    uiState = uiState,
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                    onOpenLicences = {},
                    onPbMinRepsSelect = {},
                    defaultContent =
                        DefaultContentActions(
                            onShowExercisesChange = { uiState = uiState.copy(showDefaultExercises = it) },
                            onShowProgramsChange = { uiState = uiState.copy(showDefaultPrograms = it) },
                        ),
                )
            }
        }
    }

    private fun scrollTo(text: String) {
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasText(text))
    }

    private fun top(text: String): Float {
        scrollTo(text)
        return rule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .positionInRoot.y
    }

    @Test
    fun theSectionSitsBetweenPlanningAndAboutWithoutAProgramSwitch() {
        showScreen()

        scrollTo("Default content")
        rule.onNodeWithText("Default content").assertIsDisplayed()
        rule.onNodeWithText("Show default exercises").performScrollTo().assertIsOn()
        scrollTo("Restore defaults")
        rule.onNodeWithText("Restore defaults").assertIsDisplayed()
        rule.onNodeWithText("Show default programs").assertDoesNotExist()
        assertThat(top("Restore defaults") > top("Default content")).isTrue()
        scrollTo("Restore defaults")
        val restore =
            rule
                .onNodeWithText("Restore defaults")
                .fetchSemanticsNode()
                .positionInRoot.y
        val content =
            rule
                .onNodeWithText("Default content")
                .fetchSemanticsNode()
                .positionInRoot.y
        assertThat(restore > content).isTrue()
        rule.onNodeWithText("About").performScrollTo()
        assertThat(
            rule
                .onNodeWithText("About")
                .fetchSemanticsNode()
                .positionInRoot.y >
                rule
                    .onNodeWithText("Restore defaults")
                    .fetchSemanticsNode()
                    .positionInRoot.y,
        ).isTrue()
    }

    @Test
    fun aBundleWithProgramsOffersToHideThem() {
        uiState = SettingsUiState(offersDefaultPrograms = true)
        showScreen()

        scrollTo("Show default programs")
        rule
            .onNodeWithText("Show default programs")
            .assertIsOn()
            .performClick()
            .assertIsOff()

        assertThat(uiState.showDefaultPrograms).isEqualTo(false)
    }

    @Test
    fun atTwoHundredPercentEveryRowIsReachableAndSaysItsNameAndState() {
        RuntimeEnvironment.setFontScale(2f)
        uiState = SettingsUiState(offersDefaultPrograms = true)
        showScreen()

        listOf("Show default exercises", "Show default programs").forEach {
            scrollTo(it)
            rule.onNodeWithText(it).assertIsDisplayed().assertIsOn()
        }
        scrollTo("Restore defaults")
        rule.onNodeWithText("Restore defaults").assertIsDisplayed()
        rule.onNodeWithText("Shows hidden defaults again").assertIsDisplayed()
    }

    @Test
    fun aFailedRestoreIsSaidOnTheScreen() {
        uiState = SettingsUiState(messagePrompt = MessagePrompt(-1, R.string.settings_restore_failed))
        showScreen()

        rule.onNodeWithText(string(R.string.settings_restore_failed)).assertIsDisplayed()
    }

    private fun openSettings() {
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription("Settings").performClick()
        scrollTo("Restore defaults")
    }

    private fun openExercises() {
        rule.openPlanExercises()
    }

    private fun awaitExercise(name: String) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitText(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun hidingTheDefaultExercisesLeavesTheUsersOwnWithANoteThatShowsThemAgain() {
        data.seed()
        data.exerciseRepository.saveMovement("landmine", "Landmine Press", NewExercise())
        rule.showApp(masterData = data, settingsPreferences = data.settingsPreferences)
        openSettings()

        rule.onNodeWithText("Show default exercises").performScrollTo().performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { data.preferencesRow()?.showDefaultExercises == false }
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        openExercises()

        awaitExercise("Landmine Press")
        rule.onNodeWithText(string(R.string.exercise_defaults_hidden)).assertIsDisplayed()
        rule.onNodeWithContentDescription(FIRST_DEFAULT_EXERCISE).assertDoesNotExist()

        rule.onNodeWithText(string(R.string.exercise_defaults_show)).performClick()

        awaitExercise(FIRST_DEFAULT_EXERCISE)
        rule.onNodeWithText(string(R.string.exercise_defaults_hidden)).assertDoesNotExist()
        assertThat(data.preferencesRow()?.showDefaultExercises).isEqualTo(true)
    }

    @Test
    fun restoreOfflineNeedsNoNetworkMessageAndCanBeUndone() {
        val connectivity = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity).setDefaultNetworkActive(false)
        shadowOf(connectivity).setActiveNetworkInfo(null)
        data.seed()
        data.exerciseRepository.setArchived(exerciseId("rowing"), true)
        data.awaitWrites()
        rule.showApp(masterData = data, settingsPreferences = data.settingsPreferences)
        openSettings()

        rule.onNodeWithText("Restore defaults").performScrollTo().performClick()

        awaitText("Defaults restored")
        data.awaitWrites()
        assertThat(data.exerciseRow(exerciseId("rowing"))?.archived).isEqualTo(false)

        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { data.exerciseRow(exerciseId("rowing"))?.archived == true }

        assertThat(
            data
                .storedExercises()
                .filter { it.archived }
                .map { it.id },
        ).containsExactly(exerciseId("rowing"))
    }
}
