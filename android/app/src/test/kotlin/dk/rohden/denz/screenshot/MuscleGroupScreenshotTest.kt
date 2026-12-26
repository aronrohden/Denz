package dk.rohden.denz.screenshot

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.exercises.ui.MuscleGroupEditorScreen
import dk.rohden.denz.exercises.ui.MuscleGroupEditorUiState
import dk.rohden.denz.exercises.ui.MuscleGroupsScreen
import dk.rohden.denz.exercises.ui.MuscleGroupsUiState
import dk.rohden.denz.testing.string
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class MuscleGroupScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun listMatchesItsGoldenAndIsAccessible() {
        val groups =
            listOf("Abs" to 0, "Biceps" to 20, "Chest" to 48, "Lower back" to 54, "Quads" to 72).map { (name, hours) ->
                MuscleGroup(id = name, name = name, recoveryHours = hours, archived = false)
            }
        rule.setContent {
            MatrixHost { MuscleGroupsScreen(MuscleGroupsUiState(groups), onNavigateUp = {}, onAdd = {}, onOpen = {}) }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("MuscleGroups", case)
    }

    @Test
    fun editorMatchesItsGoldenAndIsAccessible() {
        showEditor(
            MuscleGroupEditorUiState(isNew = false, loaded = true, name = "Chest", recoveryHours = 72),
        )

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Name", "Chest"))
        rule.captureMatrixScreenshot("MuscleGroupEditor", case)
    }

    @Test
    fun editorWithAUsedNameMatchesItsGoldenAndIsAccessible() {
        showEditor(
            MuscleGroupEditorUiState(isNew = false, loaded = true, name = "Biceps", nameError = NameError.DUPLICATE),
        )

        rule.checkAccessibility(
            exemptingTheSmallFieldTextsFromContrast("Name", string(R.string.muscle_group_error_duplicate)),
        )
        rule.captureMatrixScreenshot("MuscleGroupEditorError", case)
    }

    private fun showEditor(uiState: MuscleGroupEditorUiState) {
        rule.setContent {
            MatrixHost {
                MuscleGroupEditorScreen(uiState, onNameChange = {}, onRecoveryChange = {}, onNavigateUp = {})
            }
        }
    }

    // At 85% and mdpi the thin glyphs of the field's small texts are only anti-aliased pixels, so ATF estimates a
    // lighter colour than the one drawn. ColourContrastTest proves the theme's pairs.
    @OptIn(ExperimentalRoborazziApi::class)
    private fun exemptingTheSmallFieldTextsFromContrast(vararg texts: String) =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(
                    preset = AccessibilityCheckPreset.LATEST,
                    suppressions =
                        allOf(
                            matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                            matchesElements(anyOf(texts.map { withText(it) })),
                        ),
                ),
            failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
        )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
