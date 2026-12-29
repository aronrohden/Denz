package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.exercises.ui.ExercisesTab
import dk.rohden.denz.exercises.ui.ExercisesUiState
import dk.rohden.denz.settings.ui.SETTINGS_CONTENT_TAG
import dk.rohden.denz.settings.ui.SettingsScreen
import dk.rohden.denz.settings.ui.SettingsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class DefaultContentScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theSettingsSectionMatchesItsGoldensAndIsAccessible() {
        // Exercise the optional programs switch, shown only for default-content bundles that include programs.
        var uiState by mutableStateOf(SettingsUiState(offersDefaultPrograms = true))
        rule.setContent {
            MatrixHost {
                SettingsScreen(
                    uiState = uiState,
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                    onOpenLicences = {},
                    onPbMinRepsSelect = {},
                )
            }
        }
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasText("Privacy policy"))
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("SettingsDefaultContent", case)

        uiState =
            SettingsUiState(
                offersDefaultPrograms = true,
                undoPrompt = UndoPrompt(1, R.string.settings_defaults_restored, ""),
            )
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("SettingsDefaultsRestored", case)
    }

    @Test
    fun theNoteAboutHiddenDefaultsMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                Surface(Modifier.fillMaxSize()) {
                    ExercisesTab(
                        uiState = ExercisesUiState(loaded = true, defaultsHidden = true),
                        onQueryChange = {},
                        onFiltersChange = {},
                        contentPadding = PaddingValues(),
                    )
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ExercisesDefaultsHidden", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
