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
import dk.rohden.denz.data.masterdata.Variation
import dk.rohden.denz.exercises.ui.VariationEditorScreen
import dk.rohden.denz.exercises.ui.VariationEditorUiState
import dk.rohden.denz.exercises.ui.VariationsScreen
import dk.rohden.denz.exercises.ui.VariationsUiState
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class VariationScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun listMatchesItsGoldenAndIsAccessible() {
        val variations =
            listOf("Close-Grip", "Decline", "Incline", "Single-Arm").map { Variation(it, it, archived = false) }
        rule.setContent {
            MatrixHost { VariationsScreen(VariationsUiState(variations), onNavigateUp = {}, onAdd = {}, onOpen = {}) }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Variations", case)
    }

    @Test
    fun editorMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                VariationEditorScreen(
                    VariationEditorUiState(isNew = false, loaded = true, name = "Incline"),
                    onNameChange = {},
                    onNavigateUp = {},
                )
            }
        }

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Name", "Incline"))
        rule.captureMatrixScreenshot("VariationEditor", case)
    }

    // At 85% and mdpi the thin glyphs of the field's small texts are only anti-aliased pixels, so ATF estimates a
    // lighter colour than the one drawn. ColourContrastTest proves the theme's pairs.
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
